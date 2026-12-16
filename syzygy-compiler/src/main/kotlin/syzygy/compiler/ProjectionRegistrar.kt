package syzygy.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageLocation
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.messageCollector
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.backend.FirMetadataSource
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrEnumEntry
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrClassReference
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrFail
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.util.classId
import org.jetbrains.kotlin.ir.util.file
import org.jetbrains.kotlin.ir.util.getAnnotation
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.isNullable
import org.jetbrains.kotlin.name.FqName

class ProjectionRegistrar : CompilerPluginRegistrar() {
    override val pluginId = "syzygy.compiler"
    override val supportsK2 = true

    @OptIn(org.jetbrains.kotlin.config.MessageCollectorAccess::class)
    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        FirExtensionRegistrarAdapter.registerExtension(ProjectionChecks)
        IrGenerationExtension.registerExtension(ProjectionGenerator(configuration.messageCollector))
    }
}

private class ProjectionGenerator(private val messages: MessageCollector) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val containers = moduleFragment.files.asSequence().flatMap { it.declarations }.filterIsInstance<IrClass>()
            .mapNotNull { declaration ->
                val origin = declaration.origin as? IrDeclarationOrigin.GeneratedByPlugin
                val key = origin?.pluginKey as? ProjectionKey ?: return@mapNotNull null
                key.function to declaration
            }.toMap()
        val keys = mutableMapOf<Pair<IrClass, IrClass>, IrSimpleFunction>()
        // FIR diagnoses nested declarations. Only visit top-level signatures here, never bodies.
        val annotationName = annotationId.asSingleFqName()
        for (file in moduleFragment.files) {
            function@ for (declaration in file.declarations.filterIsInstance<IrSimpleFunction>()) {
                val annotation = declaration.getAnnotation(annotationName) ?: continue
                val error = declaration.invalidSignature()
                if (error != null) {
                    report(declaration, error)
                    continue
                }

                val symbol = (declaration.metadata as? FirMetadataSource.Function)?.fir?.symbol
                val container = containers[symbol]
                if (container == null) {
                    report(
                        declaration, "Metro could not register the projection. Enable Metro and contribution hints.",
                    )
                    continue
                }
                val scope = (annotation.arguments.first() as IrClassReference).classType.classOrFail.owner
                val state = declaration.parameters.first { it.kind == IrParameterKind.Regular }.type.classOrFail.owner
                val classes = state.projectionKeys()
                if (classes == null) {
                    report(declaration, "Use a concrete state or a sealed hierarchy with concrete leaves.")
                    continue
                }
                for (type in classes) {
                    if (type.kind == ClassKind.ENUM_CLASS) warnAboutEnumEntries(declaration, type)
                    val previous = keys.put(scope to type, declaration)
                    if (previous != null) {
                        report(
                            declaration,
                            "Duplicate projection for ${type.name} in ${scope.name}, also provided by ${previous.name}.",
                        )
                        continue@function
                    }
                }
                // FIR generates a separate file for the container. Keep calls to private
                // functions in their source file without widening the function's visibility.
                if (DescriptorVisibilities.isPrivate(declaration.visibility) && container.file !== file) {
                    container.file.declarations.remove(container)
                    container.parent = file
                    file.declarations += container
                }
                ProjectionBinding(pluginContext, declaration, container).generate(scope, classes)
            }
        }
    }

    private fun warnAboutEnumEntries(function: IrSimpleFunction, type: IrClass) {
        val specialized = type.declarations.filterIsInstance<IrEnumEntry>().filter { it.correspondingClass != null }
        if (specialized.isEmpty()) return
        val entries = specialized.joinToString { "${type.name}.${it.name}" }
        report(
            function,
            "$entries can have a different runtime class from ${type.name}. " +
                "Projection keys are exact. Move entry-specific overrides to the enum " +
                "or wrap the enum in a state class.",
            CompilerMessageSeverity.WARNING,
        )
    }

    private fun report(
        function: IrSimpleFunction,
        message: String,
        severity: CompilerMessageSeverity = CompilerMessageSeverity.ERROR,
    ) {
        val file = function.file.fileEntry
        val offset = function.startOffset
        messages.report(
            severity, "@ContributesProjection: $message",
            CompilerMessageLocation.create(file.name, file.getLineNumber(offset) + 1, file.getColumnNumber(offset) + 1, null),
        )
    }
}

private fun IrSimpleFunction.invalidSignature(): String? {
    val args = parameters.filter { it.kind == IrParameterKind.Regular }
    val state = args.firstOrNull()?.type as? IrSimpleType
    return when {
        parent !is IrFile || parameters.any { it.kind == IrParameterKind.ExtensionReceiver } ->
            "Only top-level functions without a receiver can contribute projections."
        !hasAnnotation(FqName("androidx.compose.runtime.Composable")) -> "The function must be @Composable."
        !returnType.isUnit() || isSuspend || typeParameters.isNotEmpty() ->
            "Use a non-generic, non-suspending function returning Unit."
        state == null || state.isNullable() || state.arguments.isNotEmpty() || state.classOrNull == null ||
            state.classFqName == modifierName || args.any { it.varargElementType != null } ->
            "The first parameter must be a non-null, non-generic state class."
        args.size > 2 || args.size == 2 && (args[1].type.classFqName != modifierName || args[1].type.isNullable()) ->
            "Only an optional Modifier may follow the state. Use context parameters for dependencies."
        else -> null
    }
}

private val modifierName = FqName("androidx.compose.ui.Modifier")

// Never generate a partial map for a hierarchy that includes an open-ended branch.
private fun IrClass.projectionKeys(): List<IrClass>? {
    if (modality != Modality.SEALED) {
        return if (modality == Modality.ABSTRACT || kind == ClassKind.INTERFACE) null else listOf(this)
    }
    val leaves = linkedSetOf<IrClass>()
    for (subclass in sealedSubclasses) {
        if (subclass.owner.modality == Modality.OPEN) return null
        leaves += subclass.owner.projectionKeys() ?: return null
    }
    return leaves.sortedBy { it.classId.toString() }.ifEmpty { null }
}

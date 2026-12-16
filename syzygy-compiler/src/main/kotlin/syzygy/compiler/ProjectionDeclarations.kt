package syzygy.compiler

import dev.zacsweers.metro.compiler.MetroOptions
import dev.zacsweers.metro.compiler.api.fir.MetroContributionHintExtension
import dev.zacsweers.metro.compiler.api.fir.MetroContributionHintExtension.ContributionHint
import dev.zacsweers.metro.compiler.api.fir.MetroFirDeclarationGenerationExtension
import dev.zacsweers.metro.compiler.compat.CompatContext
import dev.zacsweers.metro.compiler.fir.MetroFirTypeResolver
import java.security.MessageDigest
import org.jetbrains.kotlin.GeneratedDeclarationKey
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.findArgumentByName
import org.jetbrains.kotlin.fir.declarations.getAnnotationByClassId
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.extensions.ExperimentalTopLevelDeclarationsGenerationApi
import org.jetbrains.kotlin.fir.extensions.FirDeclarationPredicateRegistrar
import org.jetbrains.kotlin.fir.extensions.MemberGenerationContext
import org.jetbrains.kotlin.fir.extensions.QualifierPartBuilder
import org.jetbrains.kotlin.fir.extensions.predicate.LookupPredicate
import org.jetbrains.kotlin.fir.extensions.predicateBasedProvider
import org.jetbrains.kotlin.fir.plugin.createConstructor
import org.jetbrains.kotlin.fir.plugin.createTopLevelClass
import org.jetbrains.kotlin.fir.resolve.providers.firProvider
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.types.builder.buildUserTypeRef
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames
import org.jetbrains.kotlin.text

internal val annotationId = ClassId.topLevel(FqName("syzygy.projection.ContributesProjection"))
internal class ProjectionKey(val function: FirNamedFunctionSymbol) : GeneratedDeclarationKey()

/**
 * A binding container must be visible to Metro during FIR so it can publish a scope
 * hint to downstream modules. Its providers are filled in before Metro merges graphs.
 */
@OptIn(ExperimentalTopLevelDeclarationsGenerationApi::class)
internal class ProjectionDeclarations(
    session: FirSession,
    private val compat: CompatContext,
) : MetroFirDeclarationGenerationExtension(session), MetroContributionHintExtension {
    private val predicate = LookupPredicate.create { annotated(annotationId.asSingleFqName()) }

    override fun FirDeclarationPredicateRegistrar.registerPredicates() {
        register(predicate)
    }

    // Metro exports both the container and its hint. A per-compilation ordinal collides
    // across feature modules and can change when an unrelated overload is recompiled.
    private fun bindingId(function: FirNamedFunctionSymbol): ClassId {
        val signature = buildString {
            appendLine(function.moduleData.name)
            appendLine(function.callableId)
            appendLine(session.firProvider.getFirCallableContainerFile(function)?.name)
            // FIR asks for names before type resolution. Use the declared parameter sources.
            for (parameter in function.contextParameterSymbols) appendLine(parameter.source?.text)
            for (parameter in function.valueParameterSymbols) appendLine(parameter.source?.text)
        }
        val suffix = MessageDigest.getInstance("SHA-256").digest(signature.encodeToByteArray()).toHexString(0, 12)
        val name = Name.identifier("Syzygy${function.name.asString()}Bindings_$suffix")
        return ClassId(function.callableId.packageName, name)
    }

    private val targets by lazy {
        session.predicateBasedProvider.getSymbolsByPredicate(predicate)
            .filterIsInstance<FirNamedFunctionSymbol>()
            .filter { it.callableId.classId == null }
            .associateBy(::bindingId)
    }

    override fun getTopLevelClassIds(): Set<ClassId> = targets.keys

    override fun generateTopLevelClassLikeDeclaration(classId: ClassId): FirClassLikeSymbol<*>? {
        val function = targets[classId] ?: return null
        return createTopLevelClass(classId, ProjectionKey(function), ClassKind.OBJECT) {}.symbol
    }

    override fun getCallableNamesForClass(
        classSymbol: FirClassSymbol<*>,
        context: MemberGenerationContext,
    ): Set<Name> = if (classSymbol.classId in targets) setOf(SpecialNames.INIT) else emptySet()

    override fun generateConstructors(context: MemberGenerationContext): List<FirConstructorSymbol> {
        val function = targets[context.owner.classId] ?: return emptyList()
        return listOf(createConstructor(
            context.owner, ProjectionKey(function), isPrimary = true, generateDelegatedNoArgConstructorCall = true,
        ) {}.symbol)
    }

    override fun getContributionHints(): List<ContributionHint> {
        val factory = MetroFirTypeResolver.Factory(session)
        return targets.mapNotNull { (id, function) ->
            val annotation = function.getAnnotationByClassId(annotationId, session) ?: return@mapNotNull null
            val literal = annotation.findArgumentByName(Name.identifier("scope")) as? FirGetClassCall
                ?: return@mapNotNull null
            val argument = literal.argumentList.arguments.singleOrNull() ?: return@mapNotNull null
            // Hints are requested before regular annotation arguments have been resolved.
            val scope = if (argument is FirResolvedQualifier) {
                argument.qualifierSymbol?.classId
            } else {
                val names = generateSequence(argument as? FirPropertyAccessExpression) {
                    it.explicitReceiver as? FirPropertyAccessExpression
                }.map { it.calleeReference.name }.toList().asReversed()
                if (names.isEmpty()) return@mapNotNull null
                val ref = buildUserTypeRef {
                    source = literal.source ?: return@mapNotNull null
                    isMarkedNullable = false
                    val parts = QualifierPartBuilder(qualifier)
                    names.forEach { parts.part(it) }
                }
                context(compat) { factory.create(function) }?.resolveType(ref)?.classId
            } ?: return@mapNotNull null
            ContributionHint(id, scope)
        }
    }

    class Factory : MetroFirDeclarationGenerationExtension.Factory {
        override fun create(session: FirSession, options: MetroOptions, compatContext: CompatContext) =
            ProjectionDeclarations(session, compatContext)
    }
}

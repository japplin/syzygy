package syzygy.compiler

import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.DeclarationCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.analysis.diagnostics.FirErrors
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.getAnnotationByClassId
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.symbols.impl.FirFileSymbol

internal object ProjectionChecks : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        +::ProjectionCheckers
    }
}

private class ProjectionCheckers(session: FirSession) : FirAdditionalCheckersExtension(session) {
    override val declarationCheckers = object : DeclarationCheckers() {
        override val namedFunctionCheckers = setOf(ProjectionPlacement)
    }
}

// Diagnose local and member functions during Kotlin's normal check of each declaration.
private object ProjectionPlacement : FirDeclarationChecker<FirNamedFunction>(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirNamedFunction) {
        if (declaration.annotations.isEmpty() || context.containingDeclarations.lastOrNull() is FirFileSymbol) return
        val annotation = declaration.getAnnotationByClassId(annotationId, context.session) ?: return
        reporter.reportOn(
            annotation.source, FirErrors.UNSUPPORTED,
            "@ContributesProjection accepts only top-level functions. Move ${declaration.name} to file scope.",
            context,
        )
    }
}

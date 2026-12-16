package syzygy.projection

import kotlin.reflect.KClass

/**
 * Contributes a top-level composable to the Metro graph for [scope].
 * The function takes a state and optionally a Modifier. Metro supplies its context parameters.
 * A sealed state contributes a map entry for each concrete subtype.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class ContributesProjection(val scope: KClass<*>)

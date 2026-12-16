package syzygy.projection

internal actual fun outputIdentityHash(value: Any): Int = System.identityHashCode(value)

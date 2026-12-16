@file:OptIn(ExperimentalWasmJsInterop::class)

package syzygy.projection

private external class WeakMap {
    fun get(key: JsReference<Any>): Int?
    fun set(key: JsReference<Any>, value: Int)
}

// Weak keys keep the hash stable without keeping retired outputs alive.
private val identities = WeakMap()
private var nextIdentity = 1

internal actual fun outputIdentityHash(value: Any): Int {
    val key = value.toJsReference()
    identities.get(key)?.let { return it }
    val identity = nextIdentity++
    identities.set(key, identity)
    return identity
}

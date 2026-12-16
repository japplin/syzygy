package syzygy.projection

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.identityHashCode

@OptIn(ExperimentalNativeApi::class)
internal actual fun outputIdentityHash(value: Any): Int = value.identityHashCode()

package feature

sealed interface ExternalState
internal data object InternalLeaf : ExternalState

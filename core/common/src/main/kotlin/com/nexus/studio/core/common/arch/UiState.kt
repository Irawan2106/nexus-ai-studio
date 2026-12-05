package com.nexus.studio.core.common.arch

/**
 * Screen state for a single feature.
 *
 * Keep it immutable and exhaustive — UI renders [Loading]/[Error]/[Success]
 * explicitly instead of inferring state from nullable fields.
 */
sealed interface UiState<out T> {
    /** Nothing requested yet (empty screen / idle form). */
    data object Idle : UiState<Nothing>

    data object Loading : UiState<Nothing>

    data class Success<T>(val data: T) : UiState<T>

    data class Error(
        val message: String,
        val cause: Throwable? = null,
    ) : UiState<Nothing>
}

val <T> UiState<T>.dataOrNull: T?
    get() = (this as? UiState.Success)?.data

val UiState<*>.isLoading: Boolean
    get() = this is UiState.Loading

package com.nexus.studio.core.common.arch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-shot side effect (navigation, snackbar, share sheet) — never kept in state. */
interface UiEffect

/**
 * Minimal unidirectional-data-flow ViewModel.
 *
 * ```
 * class FooViewModel(repo: FooRepository) :
 *     BaseViewModel<FooUiState, FooIntent>(FooUiState()) {
 *     override fun onIntent(intent: FooIntent) = when (intent) { ... }
 * }
 * ```
 *
 * - intents in via [onIntent]
 * - immutable state out via [state] (survives configuration change)
 * - transient events out via [effects] (consumed exactly once)
 */
abstract class BaseViewModel<S : Any, I : Any>(initialState: S) : ViewModel() {

    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<S> = _state.asStateFlow()

    private val _effects = Channel<UiEffect>(Channel.BUFFERED)
    val effects: Flow<UiEffect> = _effects.receiveAsFlow()

    protected val currentState: S get() = _state.value

    abstract fun onIntent(intent: I)

    /** Reduces the current state into a new one; callers never mutate state directly. */
    protected fun setState(reduce: (S) -> S) {
        _state.update(reduce)
    }

    protected fun emitEffect(effect: UiEffect) {
        _effects.trySend(effect)
    }

    /**
     * Launches work in [viewModelScope] with a single error path.
     * Cancellation is rethrown so it is never reported as a feature error.
     */
    protected fun launchCatching(
        onError: (Throwable) -> Unit = {},
        block: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                onError(error)
            }
        }
    }
}

package com.nexus.studio.core.common.result

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Result of a single data operation. Unlike [kotlin.Result], failures carry the
 * original [Throwable] and the type is explicit at call sites.
 */
sealed interface DataResult<out T> {
    data class Success<T>(val data: T) : DataResult<T>
    data class Failure(val error: Throwable) : DataResult<Nothing>
}

val DataResult<*>.isSuccess: Boolean
    get() = this is DataResult.Success

inline fun <T, R> DataResult<T>.map(transform: (T) -> R): DataResult<R> = when (this) {
    is DataResult.Success -> DataResult.Success(transform(data))
    is DataResult.Failure -> this
}

inline fun <T> DataResult<T>.onSuccess(action: (T) -> Unit): DataResult<T> {
    if (this is DataResult.Success) action(data)
    return this
}

inline fun <T> DataResult<T>.onFailure(action: (Throwable) -> Unit): DataResult<T> {
    if (this is DataResult.Failure) action(error)
    return this
}

fun <T> DataResult<T>.getOrNull(): T? = (this as? DataResult.Success)?.data

suspend fun <T> runCatchingDataResult(block: suspend () -> T): DataResult<T> =
    try {
        DataResult.Success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        DataResult.Failure(error)
    }

/** Maps values to [DataResult.Success] and upstream failures to [DataResult.Failure]. */
fun <T> Flow<T>.asDataResult(): Flow<DataResult<T>> =
    map<T, DataResult<T>> { DataResult.Success(it) }
        .catch { error ->
            if (error is CancellationException) throw error
            emit(DataResult.Failure(error))
        }

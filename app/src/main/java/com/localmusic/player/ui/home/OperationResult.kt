package com.localmusic.player.ui.home

import kotlinx.coroutines.CancellationException

/** Recover from ordinary operation failures without swallowing coroutine cancellation. */
internal inline fun <T> operationResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

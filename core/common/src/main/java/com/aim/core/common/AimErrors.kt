package com.aim.core.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Stable application error type shared by data and feature layers. */
class AimError(
    val code: Int,
    override val message: String,
    val kind: String = "error",
    val retryable: Boolean = false,
    val source: String = "unknown",
    val occurredAt: Long = System.currentTimeMillis(),
    val userId: String = "",
    val correlationId: String? = null,
    override val cause: Throwable? = null,
) : Exception(message, cause) {
    companion object {
        const val NETWORK = 9001
        const val AUTH = 9002
        const val CAPABILITY = 9003
        const val CANCELLED = 9004
    }
}

class DispatchersProvider(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val default: CoroutineDispatcher = Dispatchers.Default,
    val main: CoroutineDispatcher = Dispatchers.Main,
)
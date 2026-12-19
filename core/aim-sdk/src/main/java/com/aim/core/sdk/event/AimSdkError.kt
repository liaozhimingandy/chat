package com.aim.core.sdk.event

import com.aim.core.common.AimError

/**
 * 统一错误来源。HTTP 请求失败、WebSocket/连接失败、Token 失效、账号被踢、
 * 网络断开、服务端关闭、业务错误与本地存储错误都通过同一模型表达。
 */
enum class AimErrorSource {
    INITIALIZATION,
    AUTH,
    TOKEN,
    NETWORK,
    HTTP,
    WEBSOCKET,
    SERVER,
    CONNECTION,
    MESSAGE,
    CONVERSATION,
    FRIENDSHIP,
    GROUP,
    USER,
    RTC,
    MEDIA,
    STORAGE,
    PROTOCOL,
    UNKNOWN,
}

data class AimSdkError(
    val source: AimErrorSource,
    val code: Int,
    val message: String,
    val occurredAt: Long = System.currentTimeMillis(),
    val userId: String = "",
    val correlationId: String? = null,
    val cause: Throwable? = null,
) {
    fun toAimError(): AimError = AimError(
        code = code,
        message = message,
        kind = source.name.lowercase(),
        retryable = source in setOf(
            AimErrorSource.NETWORK, AimErrorSource.HTTP, AimErrorSource.WEBSOCKET,
            AimErrorSource.CONNECTION, AimErrorSource.SERVER,
        ),
        source = source.name.lowercase(),
        occurredAt = occurredAt,
        userId = userId,
        correlationId = correlationId,
        cause = cause,
    )

    companion object {
        fun from(error: AimError, source: AimErrorSource? = null, correlationId: String? = null): AimSdkError =
            AimSdkError(
                source = source ?: runCatching { AimErrorSource.valueOf(error.source.uppercase()) }
                    .getOrDefault(AimErrorSource.UNKNOWN),
                code = error.code,
                message = error.message,
                occurredAt = error.occurredAt,
                userId = error.userId,
                correlationId = correlationId ?: error.correlationId,
                cause = error.cause ?: error,
            )
    }
}
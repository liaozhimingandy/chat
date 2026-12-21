package com.aim.core.common

/**
 * 全 App 统一的「轻提示」时长配置。
 *
 * 复制成功、操作完成、权限被拒这类一次性提示不应该停在那里等用户点关闭，
 * 默认 2 秒后自动消失；时长在编译期由 `core:common` 的 BuildConfig 决定，
 * 改 `gradle.properties` 里的 `aimHintDurationMs`（或构建时 `-PaimHintDurationMs=2500`）即可整体调整。
 */
object AimHints {

    /** 轻提示自动消失时间（毫秒）。 */
    val durationMs: Int = BuildConfig.HINT_DURATION_MS

    /** Compose / 协程里用的毫秒数。 */
    val duration: Long get() = durationMs.toLong()
}

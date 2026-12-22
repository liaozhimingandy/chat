package com.aim.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AimFormat {
    private fun ms(ts: Long): Long = if (ts in 1..9_999_999_999L) ts * 1000 else ts

    fun time(ts: Long, now: Long = System.currentTimeMillis()): String {
        val t = ms(ts)
        if (t <= 0) return ""
        val d = Date(t)
        val n = Date(now)
        val sameYear = SimpleDateFormat("yyyy", Locale.CHINA).format(d) == SimpleDateFormat("yyyy", Locale.CHINA).format(n)
        val dayDiff = ((now - t) / 86_400_000L)
        return when {
            dayDiff == 0L && SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(d) == SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(n) -> SimpleDateFormat("HH:mm", Locale.CHINA).format(d)
            dayDiff in 0..1 -> SimpleDateFormat("HH:mm", Locale.CHINA).format(d)
            sameYear -> SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(d)
            else -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(d)
        }
    }

    fun parseIsoMillis(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        // 服务端用 time.RFC3339 输出，可能带小数秒或 +08:00 时区。API 24 没有 java.time，用 SimpleDateFormat 兼容。
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        )
        for (p in patterns) {
            val parsed = runCatching {
                val sdf = SimpleDateFormat(p, Locale.US)
                sdf.isLenient = false
                sdf.parse(text)?.time ?: 0L
            }.getOrDefault(0L)
            if (parsed > 0L) return parsed
        }
        return 0L
    }

    fun fullTime(ts: Long): String {
        val t = ms(ts)
        if (t <= 0) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(t))
    }

    fun duration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    fun size(bytes: Long): String {
        if (bytes < 0) return "0 B"
        if (bytes < 1024) return "$bytes B"
        if (bytes < 1024 * 1024) return "%.1f KB".format(bytes / 1024.0)
        if (bytes < 1024L * 1024 * 1024) return "%.1f MB".format(bytes / 1024.0 / 1024.0)
        return "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
    }
}
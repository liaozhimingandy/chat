package com.aim.core.navigation

/**
 * 链接打开方式的判定结果。
 *
 * 所有业务模块都只能通过 [LinkRouter.open] 打开链接，判定逻辑集中在这里，
 * 避免每个页面各写一套 `startsWith("http")` 判断。
 */
sealed interface LinkTarget {

    /** 交给 App 内置浏览器（AgentWeb）打开。 */
    data class Browser(val url: String) : LinkTarget

    /** 交给系统处理的协议（tel/mailto/sms/geo/market，以及严格校验通过的 intent://）。 */
    data class External(val url: String, val scheme: String) : LinkTarget

    /** 拒绝打开。 */
    data class Blocked(val url: String, val reason: BlockReason) : LinkTarget
}

/** 被拒绝的原因，用于给用户提示，绝不静默失败。 */
enum class BlockReason {
    EMPTY,
    TOO_LONG,
    INVALID_URL,
    FORBIDDEN_SCHEME,
    UNSAFE_INTENT,
}

/**
 * 协议判定策略（纯 Kotlin，可单测）。
 *
 * 默认规则：
 * | 协议 | 处理 |
 * |---|---|
 * | http / https | 内置浏览器 |
 * | tel / mailto / sms / geo / market | 系统应用 |
 * | intent:// | 仅放行指向 http(s) 且带 package 的 intent，其余拒绝 |
 * | javascript / file / content / data / blob / about 等 | 拒绝 |
 */
object LinkOpenStrategy {

    const val MAX_URL_LENGTH = 4096

    /** 允许交给系统应用的协议。 */
    val EXTERNAL_SCHEMES: Set<String> = setOf("tel", "mailto", "sms", "smsto", "geo", "market")

    /** 明确禁止的协议（脚本、本地文件、任意内容提供者等）。 */
    val FORBIDDEN_SCHEMES: Set<String> = setOf(
        "javascript", "file", "content", "data", "blob", "about", "chrome", "vbscript", "ftp",
    )

    private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.\\-]*):")

    /**
     * @param forceExternal 用户主动选择「用系统浏览器打开」时为 true，
     *        此时 http(s) 链接也交给系统浏览器，但仍然走同样的安全校验。
     */
    fun resolve(rawUrl: String, forceExternal: Boolean = false): LinkTarget {
        val cleaned = sanitize(rawUrl)
        if (cleaned.isEmpty()) return LinkTarget.Blocked(rawUrl, BlockReason.EMPTY)
        if (cleaned.length > MAX_URL_LENGTH) return LinkTarget.Blocked(cleaned, BlockReason.TOO_LONG)

        val candidate = when {
            SCHEME_REGEX.containsMatchIn(cleaned) -> cleaned
            cleaned.startsWith("www.", ignoreCase = true) -> "https://$cleaned"
            else -> return LinkTarget.Blocked(cleaned, BlockReason.INVALID_URL)
        }
        val scheme = schemeOf(candidate).lowercase()

        return when {
            scheme == "http" || scheme == "https" -> {
                if (!hasHost(candidate)) {
                    LinkTarget.Blocked(candidate, BlockReason.INVALID_URL)
                } else if (forceExternal) {
                    LinkTarget.External(candidate, scheme)
                } else {
                    LinkTarget.Browser(candidate)
                }
            }

            scheme in EXTERNAL_SCHEMES -> {
                if (payloadOf(candidate).isBlank()) {
                    LinkTarget.Blocked(candidate, BlockReason.INVALID_URL)
                } else {
                    LinkTarget.External(candidate, scheme)
                }
            }

            scheme == "intent" -> validateIntent(candidate)

            scheme in FORBIDDEN_SCHEMES -> LinkTarget.Blocked(candidate, BlockReason.FORBIDDEN_SCHEME)

            else -> LinkTarget.Blocked(candidate, BlockReason.FORBIDDEN_SCHEME)
        }
    }

    /**
     * intent:// 严格校验：只放行「目标是 http(s) 页面且指定了唯一 package」的跳转，
     * 避免第三方网页借 intent 协议拉起任意组件。
     */
    fun validateIntent(url: String): LinkTarget {
        val body = payloadOf(url)
        if (body.isBlank()) return LinkTarget.Blocked(url, BlockReason.UNSAFE_INTENT)
        val lower = body.lowercase()
        val hasHttpScheme = lower.contains("scheme=http;") || lower.contains("scheme=https;")
        val packageName = Regex("package=([A-Za-z0-9_.]+)").find(body)?.groupValues?.getOrNull(1).orEmpty()
        if (!hasHttpScheme || packageName.isBlank()) return LinkTarget.Blocked(url, BlockReason.UNSAFE_INTENT)
        return LinkTarget.External(url, "intent")
    }

    fun schemeOf(url: String): String =
        SCHEME_REGEX.find(url)?.groupValues?.getOrNull(1).orEmpty()

    /** 协议之后的内容（用于判空）。 */
    fun payloadOf(url: String): String {
        val scheme = schemeOf(url)
        if (scheme.isEmpty()) return ""
        return url.substringAfter(':').trim()
    }

    /** http(s) 链接必须带主机名，且主机名不能只是路径分隔符。 */
    fun hasHost(url: String): Boolean {
        val rest = url.substringAfter("://", "")
        if (rest.isBlank()) return false
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotBlank() && host != "@" && !host.startsWith(".", ignoreCase = false)
    }

    /** 去掉首尾空白、换行与不可见控制字符，防止用 `\n` 拼接绕过协议检查。 */
    fun sanitize(raw: String): String = buildString {
        raw.forEach { ch ->
            if (ch.code > 0x1F && ch.code != 0x7F) append(ch)
        }
    }.trim()
}

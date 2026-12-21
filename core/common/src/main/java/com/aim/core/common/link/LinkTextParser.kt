package com.aim.core.common.link

/**
 * 文本里识别出来的一个链接片段。
 *
 * [start]/[end] 是相对原文的字符下标（end 不含），[url] 是可直接打开的地址
 * （`www.` 开头会自动补齐 `https://`）。
 */
data class LinkSpan(
    val start: Int,
    val end: Int,
    val url: String,
)

/**
 * 聊天消息 / 群公告 / 个人签名里的链接识别。
 *
 * 只做纯文本解析，不依赖 Android，方便单测。规则：
 * - 只认 `http://`、`https://`、`www.` 三种开头，其余协议（tel、mailto、javascript 等）一律不识别；
 * - 链接必须以空白或字符串边界结束，结尾常见的中英文标点会被剔除；
 * - 查询参数（`?a=b`）与锚点（`#frag`）原样保留；
 * - 中文、括号、引号不会吞进链接，避免把整句话识别成链接。
 */
object LinkTextParser {

    /** 链接候选：非空白、非尖括号/引号/中文标点。 */
    private val CANDIDATE = Regex("""(?i)(?:https?://|www\.)[^\s<>"'`\u3000-\u303f\uff00-\uffef]+""")

    /**
     * 结尾允许被剔除的字符（句读、引号、中文右括号）。
     * 英文括号不在这里处理：URL 里合法成对的 `()`/`[]` 必须保留，
     * 只有「多出来的右括号」才属于句子，交给 [stripUnbalancedBrackets] 判断。
     */
    private const val TRAILING = ".,;:!? '\"。，；：！？、…》」』】"

    /** 需要做配对判断的括号对。 */
    private val BRACKETS = listOf('(' to ')', '[' to ']', '{' to '}')

    /** 单个链接的最大长度，超过视为异常内容不识别。 */
    private const val MAX_URL_LENGTH = 2048

    fun findLinks(text: String): List<LinkSpan> {
        if (text.isBlank()) return emptyList()
        val result = ArrayList<LinkSpan>()
        CANDIDATE.findAll(text).forEach { match ->
            var raw = match.value
            var end = match.range.last + 1
            // 递归剔除结尾标点，同时修正 end 下标
            while (raw.isNotEmpty() && TRAILING.indexOf(raw.last()) >= 0) {
                raw = raw.dropLast(1)
                end -= 1
            }
            // 括号配对：右括号多于左括号时，末尾多出来的括号属于句子而不是链接
            var stripped = true
            while (stripped && raw.isNotEmpty()) {
                stripped = false
                for ((open, close) in BRACKETS) {
                    if (raw.endsWith(close) && raw.count { it == close } > raw.count { it == open }) {
                        raw = raw.dropLast(1)
                        end -= 1
                        stripped = true
                        break
                    }
                }
            }
            if (raw.length < 8 || raw.length > MAX_URL_LENGTH) return@forEach
            val normalized = normalize(raw) ?: return@forEach
            result += LinkSpan(start = match.range.first, end = end, url = normalized)
        }
        return result
    }

    /** `www.` 补 `https://`；其余保持原样并校验协议。 */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("www.", ignoreCase = true)) "https://$trimmed" else trimmed
        val lower = withScheme.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        // 去掉协议后必须还有主机名
        val rest = withScheme.substringAfter("://")
        if (rest.isBlank() || rest.startsWith("/")) return null
        return withScheme
    }
}

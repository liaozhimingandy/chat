package com.aim.core.common

import java.nio.charset.Charset
import java.text.Collator
import java.util.Locale

/**
 * 通讯录排序工具（微信风格）：
 * - 中文按拼音首字母归入 A-Z 分组，生僻字、数字、符号统一归入「#」；
 * - 英文按字母分组；
 * - 同一分组内中文按拼音顺序、英文按字典序排列。
 */
object PinyinSort {

    private val gbk: Charset? = runCatching { Charset.forName("GBK") }.getOrNull()

    // GB2312 一级汉字按拼音排序，下面每个值是各声母汉字的起始区位码（0xD7FA 为结束）
    private val boundaries = intArrayOf(
        0xB0A1, 0xB0C5, 0xB2C1, 0xB4EE, 0xB6EA, 0xB7A2, 0xB8C1,
        0xB9FE, 0xBBF7, 0xBFA6, 0xC0AC, 0xC2E8, 0xC4C3, 0xC5B6,
        0xC5BE, 0xC6DA, 0xC8BB, 0xC8F6, 0xCBFA, 0xCDDA, 0xCEF4,
        0xD1B9, 0xD4D1, 0xD7FA,
    )
    private val letters = "ABCDEFGHJKLMNOPQRSTWXYZ".toCharArray()

    private val collator: Collator? = runCatching {
        Collator.getInstance(Locale.CHINA).apply { strength = Collator.PRIMARY }
    }.getOrNull()

    /** 取用于分组的字母：A-Z，其它一律为 '#'。 */
    fun initialOf(name: String): Char {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return '#'
        val first = trimmed.first()
        return when {
            (first in 'a'..'z') || (first in 'A'..'Z') -> first.uppercaseChar()
            first.code in 0x4E00..0x9FFF -> hanInitial(first)
            else -> '#'
        }
    }

    private fun hanInitial(ch: Char): Char {
        val charset = gbk ?: return '#'
        val bytes = ch.toString().toByteArray(charset)
        if (bytes.size != 2) return '#'
        val code = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        if (code < boundaries.first() || code >= boundaries.last()) return '#'
        for (i in letters.indices) {
            if (code >= boundaries[i] && code < boundaries[i + 1]) return letters[i]
        }
        return '#'
    }

    private fun rank(letter: Char): Int = if (letter == '#') 26 else letter - 'A'

    /** 先比首字母（# 排最后），同字母内中文按拼音、英文按字典序。 */
    fun compare(a: String, b: String): Int {
        val left = initialOf(a)
        val right = initialOf(b)
        if (left != right) return rank(left) - rank(right)
        val result = collator?.compare(a, b) ?: a.compareTo(b)
        return if (result != 0) result else a.compareTo(b)
    }

    val comparator: Comparator<String> = Comparator { left, right -> compare(left, right) }
}

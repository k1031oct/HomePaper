package app.homepaper.prototype.domain.parser

/**
 * Pure Kotlin Japanese OCR text normalizer.
 * Handles:
 * - Full-width to half-width ASCII alphanumerics and common punctuation
 * - Kanji numerals (一〜三十一, 万/千/百/十 in amounts & dates)
 * - Japanese eras (令和 / R, 平成 / H) to Western calendar years
 * - OCR-split words (e.g. "燃 え る ご み", "月 曜 日", "第 1 ・ 3 金")
 * - Common numeric OCR misreads (O/〇 -> 0, l/I/| -> 1 in numeric spans)
 * - Middle dot / wave dash / hyphen / parenthesis normalization
 */
object JapaneseTextNormalizer {

    private val FULLWIDTH_MAP: Map<Char, Char> = mapOf(
        '　' to ' ',
        '：' to ':',
        '；' to ';',
        '／' to '/',
        '－' to '-',
        '―' to '-',
        '‐' to '-',
        '−' to '-',
        '–' to '-',
        '—' to '-',
        'ー' to 'ー', // preserve katakana prolonged sound mark outside numeric contexts
        '～' to '〜',
        '~' to '〜',
        '･' to '・',
        '（' to '(',
        '）' to ')',
        '［' to '[',
        '］' to ']',
        '，' to ',',
        '．' to '.',
        '￥' to '¥',
        '＠' to '@',
    )

    private val KANJI_DIGITS = mapOf(
        '〇' to 0, '零' to 0,
        '一' to 1, '壱' to 1,
        '二' to 2, '弐' to 2, 'ニ' to 2, // katakana ニ frequently OCR'd for kanji 二 in 第ニ
        '三' to 3, '参' to 3,
        '四' to 4,
        '五' to 5,
        '六' to 6,
        '七' to 7,
        '八' to 8,
        '九' to 9,
    )

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch in '０'..'９' -> sb.append((ch.code - '０'.code + '0'.code).toChar())
                ch in 'Ａ'..'Ｚ' -> sb.append((ch.code - 'Ａ'.code + 'A'.code).toChar())
                ch in 'ａ'..'ｚ' -> sb.append((ch.code - 'ａ'.code + 'a'.code).toChar())
                FULLWIDTH_MAP.containsKey(ch) -> sb.append(FULLWIDTH_MAP.getValue(ch))
                else -> sb.append(ch)
            }
        }
        var text = sb.toString()

        // Collapse spurious OCR spaces between Japanese characters or around Japanese punctuation
        text = collapseJapaneseOcrSpaces(text)

        // Normalize common OCR numeric misreads inside date / ordinal / phone / currency contexts
        text = normalizeNumericMisreads(text)

        // Convert Kanji numerals in dates / ordinals / amounts (e.g. 第ニ -> 第2, 十二月三十一日 -> 12月31日)
        text = normalizeKanjiDateAndOrdinals(text)

        // Convert Japanese era years (令和/平成) to Western years while keeping structure readable
        text = normalizeEraYears(text)

        // Collapse repeated whitespace
        text = text.replace(Regex("[ \\t]+"), " ").trim()
        return text
    }

    private fun collapseJapaneseOcrSpaces(input: String): String {
        var s = input
        // Remove spaces between two CJK / Kana / Japanese punctuation chars (repeatedly for 3+ char splits like "燃 え る ご み")
        val cjkGap = Regex("""([\p{IsHan}\p{IsHiragana}\p{IsKatakana}・、。〜]) +([\p{IsHan}\p{IsHiragana}\p{IsKatakana}・、。〜])""")
        repeat(3) {
            s = cjkGap.replace(s, "$1$2")
        }
        // Remove spaces around Japanese date/ordinal units and numbers (e.g. "第 1 ・ 3 金", "2026 年 4 月 1 日")
        s = s.replace(Regex("""(第)\s+([0-9一二三四五ニ])"""), "$1$2")
        s = s.replace(Regex("""([0-9])\s+(年|月|日|時|分|回|円|万|千|丁目|番地|号|か月|ヶ月|カ月|ヵ月)"""), "$1$2")
        s = s.replace(Regex("""(毎週|毎月|毎年|最終|午前|午後)\s+"""), "$1")
        s = s.replace(Regex("""\s*・\s*"""), "・")
        return s
    }

    private fun normalizeNumericMisreads(input: String): String {
        var s = input
        // In phone-like runs (e.g. "03ー1234ー5678" or "O3-1234-5678"), fix O/〇 -> 0, l/I -> 1, ー -> -
        s = Regex("""(?<=^|[^A-Za-z])[0O〇][0-9O〇lI|]{1,3}[ー-][0-9O〇lI|]{1,4}[ー-][0-9O〇lI|]{3,4}""").replace(s) { m ->
            m.value
                .replace('O', '0')
                .replace('〇', '0')
                .replace('l', '1')
                .replace('I', '1')
                .replace('|', '1')
                .replace('ー', '-')
        }
        // Fix O/〇 or l/I right before 年/月/日/時/分/円
        s = Regex("""([0-9O〇lI]{1,4})(年|月|日|時|分|円)""").replace(s) { m ->
            val fixedDigits = m.groupValues[1]
                .replace('O', '0')
                .replace('〇', '0')
                .replace('l', '1')
                .replace('I', '1')
            fixedDigits + m.groupValues[2]
        }
        // Fix 第l / 第I / 第ニ / 第二
        s = s.replace(Regex("""第([lI|])"""), "第1")
        return s
    }

    private fun normalizeKanjiDateAndOrdinals(input: String): String {
        var s = input
        // Ordinals: 第ニ / 第二 / 第一 .. 第五
        s = Regex("""第([一二三四五ニ])""").replace(s) { m ->
            val n = KANJI_DIGITS[m.groupValues[1][0]] ?: return@replace m.value
            "第$n"
        }
        // Kanji numbers before 年/月/日/時/回/か月/ヶ月/カ月
        s = Regex("""([一二三四五六七八九十〇零]{1,4})(年|月|日|時|回|か月|ヶ月|カ月|ヵ月)""").replace(s) { m ->
            val parsed = parseSmallKanjiNumber(m.groupValues[1]) ?: return@replace m.value
            "$parsed${m.groupValues[2]}"
        }
        // Kanji money like "七万五千円" or "八万円" (never split decimals like "8.5万円")
        s = Regex("""(?<![0-9.])([一二三四五六七八九十百千万0-9]+)(円)""").replace(s) { m ->
            val rawNum = m.groupValues[1]
            if (rawNum.all { it.isDigit() }) return@replace m.value
            val parsed = parseKanjiMoneyNumber(rawNum) ?: return@replace m.value
            "${parsed}円"
        }
        return s
    }

    private fun normalizeEraYears(input: String): String {
        var s = input
        // 令和元年 -> 2019年
        s = s.replace("令和元年", "2019年")
        s = s.replace("平成元年", "1989年")

        // 令和N年 -> (2018 + N)年
        s = Regex("""令和\s*([0-9]{1,2})\s*年""").replace(s) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            "${2018 + n}年"
        }
        // R8.4.1 or R8/4/1 or R8年4月1日 -> 2026/4/1 or 2026年4月1日
        s = Regex("""(?<![A-Za-z])R\s*([0-9]{1,2})([./年])""").replace(s) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            "${2018 + n}${m.groupValues[2]}"
        }
        // 平成N年 -> (1988 + N)年
        s = Regex("""平成\s*([0-9]{1,2})\s*年""").replace(s) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            "${1988 + n}年"
        }
        // H30.4.1 -> 2018.4.1
        s = Regex("""(?<![A-Za-z])H\s*([0-9]{1,2})([./年])""").replace(s) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            "${1988 + n}${m.groupValues[2]}"
        }
        return s
    }

    fun parseSmallKanjiNumber(token: String): Int? {
        if (token.isEmpty()) return null
        if (token.all { it.isDigit() }) return token.toIntOrNull()
        if (token == "十") return 10
        if (!token.contains('十')) {
            // Positional digits like "二〇" or single digit "五"
            var acc = 0
            for (ch in token) {
                val d = KANJI_DIGITS[ch] ?: return null
                acc = acc * 10 + d
            }
            return acc
        }
        val parts = token.split('十')
        if (parts.size != 2) return null
        val tens = if (parts[0].isEmpty()) 1 else (KANJI_DIGITS[parts[0][0]] ?: return null)
        val ones = if (parts[1].isEmpty()) 0 else (KANJI_DIGITS[parts[1][0]] ?: return null)
        return tens * 10 + ones
    }

    fun parseKanjiMoneyNumber(token: String): Long? {
        if (token.isEmpty()) return null
        var total = 0L
        var section = 0L
        var currentDigit = 0L
        var hasAnyDigit = false

        var i = 0
        while (i < token.length) {
            val ch = token[i]
            when {
                ch.isDigit() -> {
                    val start = i
                    while (i < token.length && token[i].isDigit()) i++
                    currentDigit = token.substring(start, i).toLongOrNull() ?: return null
                    hasAnyDigit = true
                    continue
                }
                KANJI_DIGITS.containsKey(ch) -> {
                    currentDigit = KANJI_DIGITS.getValue(ch).toLong()
                    hasAnyDigit = true
                }
                ch == '十' -> {
                    section += (if (hasAnyDigit) currentDigit else 1L) * 10L
                    currentDigit = 0L
                    hasAnyDigit = false
                }
                ch == '百' -> {
                    section += (if (hasAnyDigit) currentDigit else 1L) * 100L
                    currentDigit = 0L
                    hasAnyDigit = false
                }
                ch == '千' -> {
                    section += (if (hasAnyDigit) currentDigit else 1L) * 1000L
                    currentDigit = 0L
                    hasAnyDigit = false
                }
                ch == '万' -> {
                    val unitVal = section + if (hasAnyDigit) currentDigit else 0L
                    total += (if (unitVal == 0L) 1L else unitVal) * 10_000L
                    section = 0L
                    currentDigit = 0L
                    hasAnyDigit = false
                }
                else -> return null
            }
            i++
        }
        val result = total + section + currentDigit
        return result.takeIf { it > 0L }
    }
}

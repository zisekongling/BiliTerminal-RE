package com.RobinNotBad.BiliClient.util

/**
 * org.json 的 Android/JVM 实现对重复名称、单引号、注释等的容忍程度不同。
 * 在交给 JSONObject 前只检查 JSON 语法/键唯一/有限深度；不复制值、不接受任何扩展语法。
 */
internal object SettingsJsonStructure {
    fun valid(text: String): Boolean = try {
        Scanner(text).check()
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    private class Scanner(private val text: String) {
        private var i = 0
        private fun whitespace() {
            while (i < text.length && text[i] in " \r\n\t") i++
        }
        private fun peek(): Char? = text.getOrNull(i)
        private fun take(ch: Char) {
            require(peek() == ch)
            i++
        }
        private fun consume(ch: Char): Boolean {
            if (peek() != ch) return false
            i++
            return true
        }

        fun check() {
            whitespace()
            require(peek() == '{')
            value(1)
            whitespace()
            require(i == text.length)
        }

        private fun value(depth: Int) {
            require(depth <= 5)
            whitespace()
            when (peek()) {
                '{' -> {
                    require(depth <= 4)
                    take('{')
                    val keys = HashSet<String>()
                    whitespace()
                    if (consume('}')) return
                    do {
                        whitespace()
                        val key = string(true)
                        require(keys.add(key))
                        whitespace()
                        take(':')
                        value(depth + 1)
                        whitespace()
                    } while (consume(','))
                    take('}')
                }
                '[' -> {
                    require(depth <= 4)
                    take('[')
                    whitespace()
                    if (consume(']')) return
                    do {
                        value(depth + 1)
                        whitespace()
                    } while (consume(','))
                    take(']')
                }
                '"' -> string(false)
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                else -> number()
            }
        }

        private fun literal(value: String) {
            require(text.startsWith(value, i))
            i += value.length
        }

        /** 只保留对象键以检查转义后也不重复，字符串值直接跳过。 */
        private fun string(key: Boolean): String {
            take('"')
            val result = if (key) StringBuilder() else null
            while (i < text.length) {
                val ch = text[i++]
                if (ch == '"') return result?.toString().orEmpty()
                require(ch.code >= 0x20)
                if (ch != '\\') {
                    result?.append(ch)
                    continue
                }
                require(i < text.length)
                val escaped = when (val escape = text[i++]) {
                    '"', '\\', '/' -> escape
                    'b' -> '\b'
                    'f' -> '\u000c'
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    'u' -> {
                        require(i + 4 <= text.length)
                        var code = 0
                        repeat(4) {
                            val digit = text[i++]
                            require(digit in '0'..'9' || digit in 'a'..'f' || digit in 'A'..'F')
                            code = code * 16 + digit.digitToInt(16)
                        }
                        code.toChar()
                    }
                    else -> throw IllegalArgumentException()
                }
                result?.append(escaped)
            }
            throw IllegalArgumentException()
        }

        private fun digits(): Int {
            val start = i
            while (peek()?.let { it in '0'..'9' } == true) i++
            return i - start
        }

        private fun number() {
            consume('-')
            if (!consume('0')) {
                require(peek()?.let { it in '1'..'9' } == true)
                require(digits() > 0)
            }
            if (consume('.')) require(digits() > 0)
            if (consume('e') || consume('E')) {
                if (!consume('+')) consume('-')
                require(digits() > 0)
            }
        }
    }
}

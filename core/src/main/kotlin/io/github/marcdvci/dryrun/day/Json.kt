package io.github.marcdvci.dryrun.day

/**
 * A small JSON reader and writer, enough for the day planner's messages, so the engine needs no library.
 * Objects become maps, arrays lists, numbers doubles. Anything malformed is an [IllegalArgumentException].
 */
object Json {
    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value()
        reader.space()
        require(reader.done()) { "Text after the JSON value at ${reader.at}" }
        return value
    }

    fun write(value: Any?): String = StringBuilder().also { write(value, it) }.toString()

    private fun write(value: Any?, out: StringBuilder) {
        when (value) {
            null -> out.append("null")
            is String -> quote(value, out)
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Number -> out.append(value.toDouble())
            is Map<*, *> -> {
                out.append('{')
                value.entries.forEachIndexed { i, (k, v) ->
                    if (i > 0) out.append(',')
                    quote(k.toString(), out)
                    out.append(':')
                    write(v, out)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    write(v, out)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Cannot write ${value::class.simpleName}")
        }
    }

    private fun quote(s: String, out: StringBuilder) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    private class Reader(private val s: String) {
        var at = 0

        fun done() = at >= s.length

        fun space() {
            while (at < s.length && s[at].isWhitespace()) at++
        }

        fun value(): Any? {
            space()
            require(at < s.length) { "JSON ends too early" }
            return when (val c = s[at]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw IllegalArgumentException("Unexpected '$c' at $at")
            }
        }

        private fun obj(): Map<String, Any?> {
            at++
            val map = LinkedHashMap<String, Any?>()
            space()
            if (peek('}')) return map.also { at++ }
            while (true) {
                space()
                require(peek('"')) { "Expected a key at $at" }
                val key = string()
                space()
                expect(':')
                map[key] = value()
                space()
                if (peek(',')) at++ else return map.also { expect('}') }
            }
        }

        private fun array(): List<Any?> {
            at++
            val list = ArrayList<Any?>()
            space()
            if (peek(']')) return list.also { at++ }
            while (true) {
                list.add(value())
                space()
                if (peek(',')) at++ else return list.also { expect(']') }
            }
        }

        private fun string(): String {
            at++
            val out = StringBuilder()
            while (true) {
                require(at < s.length) { "Unterminated string" }
                val c = s[at++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(at < s.length) { "Unterminated escape" }
                        when (val e = s[at++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(at + 4 <= s.length) { "Short \\u escape" }
                                out.append(s.substring(at, at + 4).toInt(16).toChar())
                                at += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape \\$e")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Double {
            val start = at
            if (peek('-')) at++
            while (at < s.length && (s[at].isDigit() || s[at] in ".eE+-")) at++
            return s.substring(start, at).toDoubleOrNull() ?: throw IllegalArgumentException("Bad number at $start")
        }

        private fun word(w: String, v: Any?): Any? {
            require(s.startsWith(w, at)) { "Unexpected text at $at" }
            at += w.length
            return v
        }

        private fun peek(c: Char) = at < s.length && s[at] == c

        private fun expect(c: Char) {
            space()
            require(peek(c)) { "Expected '$c' at $at" }
            at++
        }
    }
}

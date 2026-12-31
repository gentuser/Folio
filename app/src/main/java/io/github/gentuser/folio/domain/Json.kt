package io.github.gentuser.folio.domain

/**
 * JSON minimo puro (solo `kotlin`/`java.util`): parser e writer usati
 * dal backup `.folio` (manifest + righe Room). Nessuna dipendenza
 * Android (`org.json` non e' disponibile nei test JVM), cosi' il
 * formato e' testabile end-to-end senza device.
 */
object Json {

    sealed interface Value {
        data class Obj(val entries: LinkedHashMap<String, Value>) : Value {
            operator fun get(key: String): Value? = entries[key]
        }

        data class Arr(val items: List<Value>) : Value
        data class Str(val text: String) : Value
        data class Num(val raw: String) : Value {
            fun asLong(): Long = raw.toLongOrNull() ?: raw.toDoubleOrNull()?.toLong() ?: 0L
            fun asInt(): Int = asLong().toInt()
            fun asDouble(): Double = raw.toDoubleOrNull() ?: 0.0
            fun asFloat(): Float = asDouble().toFloat()
        }

        data class Bool(val value: Boolean) : Value
        data object Null : Value
    }

    fun str(value: String?): Value = if (value == null) Value.Null else Value.Str(value)
    fun num(value: Long): Value = Value.Num(value.toString())
    fun num(value: Int): Value = Value.Num(value.toString())
    fun num(value: Float): Value = Value.Num(value.toString())
    fun num(value: Double): Value = Value.Num(value.toString())
    fun bool(value: Boolean): Value = Value.Bool(value)
    fun arr(items: List<Value>): Value = Value.Arr(items)
    fun obj(vararg entries: Pair<String, Value>): Value =
        Value.Obj(linkedMapOf(*entries))

    /** Scrive [value] come JSON compatto, con escaping standard. */
    fun write(value: Value): String = when (value) {
        is Value.Obj -> value.entries.entries.joinToString(",", "{", "}") {
            "\"${escape(it.key)}\":${write(it.value)}"
        }
        is Value.Arr -> value.items.joinToString(",", "[", "]") { write(it) }
        is Value.Str -> "\"${escape(value.text)}\""
        is Value.Num -> value.raw
        is Value.Bool -> value.value.toString()
        Value.Null -> "null"
    }

    private fun escape(text: String): String = buildString {
        for (c in text) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '' -> append("\\f")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }

    /** Parser: solleva [IllegalArgumentException] su JSON malformato. */
    fun parse(text: String): Value {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWs()
        require(parser.atEnd()) { "JSON: contenuto extra dopo il valore" }
        return value
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWs() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < text.length) text[pos] else error("JSON: input terminato")

        fun parseValue(): Value {
            skipWs()
            return when (peek()) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> Value.Str(parseString())
                't' -> parseLiteral("true", Value.Bool(true))
                'f' -> parseLiteral("false", Value.Bool(false))
                'n' -> parseLiteral("null", Value.Null)
                else -> parseNumber()
            }
        }

        private fun parseLiteral(word: String, value: Value): Value {
            require(text.startsWith(word, pos)) { "JSON: atteso $word alla posizione $pos" }
            pos += word.length
            return value
        }

        private fun parseObject(): Value.Obj {
            pos++ // {
            val entries = LinkedHashMap<String, Value>()
            skipWs()
            if (peek() == '}') {
                pos++
                return Value.Obj(entries)
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                require(peek() == ':') { "JSON: atteso ':' alla posizione $pos" }
                pos++
                entries[key] = parseValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return Value.Obj(entries)
                    }
                    else -> error("JSON: atteso ',' o '}' alla posizione $pos")
                }
            }
        }

        private fun parseArray(): Value.Arr {
            pos++ // [
            val items = mutableListOf<Value>()
            skipWs()
            if (peek() == ']') {
                pos++
                return Value.Arr(items)
            }
            while (true) {
                items += parseValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return Value.Arr(items)
                    }
                    else -> error("JSON: atteso ',' o ']' alla posizione $pos")
                }
            }
        }

        private fun parseString(): String {
            require(peek() == '"') { "JSON: atteso stringa alla posizione $pos" }
            pos++
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < text.length) { "JSON: escape incompleto" }
                        when (val e = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('')
                            'u' -> {
                                require(pos + 4 <= text.length) { "JSON: \\u incompleto" }
                                sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> error("JSON: escape non valido \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("JSON: stringa non terminata")
        }

        private fun parseNumber(): Value.Num {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            require(pos > start) { "JSON: valore non valido alla posizione $start" }
            return Value.Num(text.substring(start, pos))
        }
    }
}

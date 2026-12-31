package team.bjtuss.bjtuselfservice.shared.data.homework

/**
 * 智慧教学平台没有稳定的 schema。这里仅解析标准 JSON 值，不把响应正文或游标附近内容
 * 放入异常，避免登录后页面数据进入日志。调用者负责把缺字段转换为枚举错误。
 */
internal sealed interface StrictJsonValue {
    data class ObjectValue(val fields: Map<String, StrictJsonValue>) : StrictJsonValue
    data class ArrayValue(val items: List<StrictJsonValue>) : StrictJsonValue
    data class StringValue(val value: String) : StrictJsonValue
    data class NumberValue(val raw: String) : StrictJsonValue
    data class BooleanValue(val value: Boolean) : StrictJsonValue
    data object NullValue : StrictJsonValue
}

internal fun parseStrictJsonObject(text: String): Map<String, StrictJsonValue>? = try {
    val parser = StrictJsonParser(text)
    val value = parser.parse()
    (value as? StrictJsonValue.ObjectValue)?.fields
} catch (_: IllegalArgumentException) {
    null
}

/** 解析 JSON 数组根值（如校历页 hidJson）；根不是数组或解析失败返回 null。 */
internal fun parseStrictJsonArray(text: String): List<StrictJsonValue>? = try {
    val parser = StrictJsonParser(text)
    val value = parser.parse()
    (value as? StrictJsonValue.ArrayValue)?.items
} catch (_: IllegalArgumentException) {
    null
}

internal fun Map<String, StrictJsonValue>.hasSuccessStatus(): Boolean = when (val status = string("STATUS")) {
    null, "", "0" -> true
    else -> false
}

internal fun Map<String, StrictJsonValue>.string(name: String): String? = when (val value = get(name)) {
    is StrictJsonValue.StringValue -> value.value
    is StrictJsonValue.NumberValue -> value.raw
    is StrictJsonValue.BooleanValue -> value.value.toString()
    else -> null
}

internal fun Map<String, StrictJsonValue>.int(name: String): Int? = string(name)?.toIntOrNull()

internal fun Map<String, StrictJsonValue>.long(name: String): Long? = string(name)?.toLongOrNull()

internal fun Map<String, StrictJsonValue>.boolean(name: String): Boolean? = when (val value = get(name)) {
    is StrictJsonValue.BooleanValue -> value.value
    is StrictJsonValue.StringValue -> value.value.toBooleanStrictOrNull()
    else -> null
}

internal fun Map<String, StrictJsonValue>.array(name: String): List<StrictJsonValue>? =
    (get(name) as? StrictJsonValue.ArrayValue)?.items

/** 智慧教学平台在空结果时既可能返回 []，也可能返回空字符串。 */
internal fun Map<String, StrictJsonValue>.arrayOrBlank(name: String): List<StrictJsonValue>? = when (val value = get(name)) {
    is StrictJsonValue.ArrayValue -> value.items
    is StrictJsonValue.StringValue -> if (value.value.isBlank()) emptyList() else null
    else -> null
}

internal fun StrictJsonValue?.asObject(): Map<String, StrictJsonValue>? =
    (this as? StrictJsonValue.ObjectValue)?.fields

private class StrictJsonParser(private val source: String) {
    private var index = 0
    private var remainingValues = 250_000

    fun parse(): StrictJsonValue {
        // 限制原文、节点数和嵌套层次，超限沿用调用方既有的解析失败路径。
        require(source.length <= 8 * 1024 * 1024)
        skipWhitespace()
        val value = parseValue(depth = 0)
        skipWhitespace()
        require(index == source.length)
        return value
    }

    private fun parseValue(depth: Int): StrictJsonValue {
        require(remainingValues-- > 0)
        skipWhitespace()
        require(index < source.length)
        return when (source[index]) {
            '{' -> parseObject(depth + 1)
            '[' -> parseArray(depth + 1)
            '"' -> StrictJsonValue.StringValue(parseString())
            't' -> parseLiteral("true", StrictJsonValue.BooleanValue(true))
            'f' -> parseLiteral("false", StrictJsonValue.BooleanValue(false))
            'n' -> parseLiteral("null", StrictJsonValue.NullValue)
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("invalid json")
        }
    }

    private fun parseObject(depth: Int): StrictJsonValue.ObjectValue {
        require(depth <= 64)
        expect('{')
        skipWhitespace()
        if (consume('}')) return StrictJsonValue.ObjectValue(emptyMap())
        val fields = linkedMapOf<String, StrictJsonValue>()
        while (true) {
            skipWhitespace()
            require(peek() == '"')
            val key = parseString()
            skipWhitespace()
            expect(':')
            fields[key] = parseValue(depth)
            skipWhitespace()
            if (consume('}')) break
            expect(',')
        }
        return StrictJsonValue.ObjectValue(fields)
    }

    private fun parseArray(depth: Int): StrictJsonValue.ArrayValue {
        require(depth <= 64)
        expect('[')
        skipWhitespace()
        if (consume(']')) return StrictJsonValue.ArrayValue(emptyList())
        val items = mutableListOf<StrictJsonValue>()
        while (true) {
            items += parseValue(depth)
            skipWhitespace()
            if (consume(']')) break
            expect(',')
        }
        return StrictJsonValue.ArrayValue(items)
    }

    private fun parseString(): String {
        expect('"')
        val value = StringBuilder()
        while (index < source.length) {
            val character = source[index++]
            when {
                character == '"' -> return value.toString()
                character == '\\' -> value.append(parseEscape())
                character.code < 0x20 -> throw IllegalArgumentException("invalid json")
                else -> value.append(character)
            }
        }
        throw IllegalArgumentException("invalid json")
    }

    private fun parseEscape(): Char {
        require(index < source.length)
        return when (val escaped = source[index++]) {
            '"', '\\', '/' -> escaped
            'b' -> '\b'
            'f' -> '\u000c'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> parseUnicodeEscape()
            else -> throw IllegalArgumentException("invalid json")
        }
    }

    private fun parseUnicodeEscape(): Char {
        require(index + 4 <= source.length)
        var value = 0
        repeat(4) {
            value = value * 16 + source[index++].hexValue()
        }
        return value.toChar()
    }

    private fun parseNumber(): StrictJsonValue.NumberValue {
        val start = index
        consume('-')
        if (consume('0')) {
            require(peek()?.isDigit() != true)
        } else {
            require(consumeDigits())
        }
        if (consume('.')) require(consumeDigits())
        if (peek() == 'e' || peek() == 'E') {
            index++
            if (peek() == '+' || peek() == '-') index++
            require(consumeDigits())
        }
        return StrictJsonValue.NumberValue(source.substring(start, index))
    }

    private fun <T : StrictJsonValue> parseLiteral(
        literal: String,
        value: T,
    ): T {
        require(source.regionMatches(index, literal, 0, literal.length))
        index += literal.length
        return value
    }

    private fun consumeDigits(): Boolean {
        val start = index
        while (peek()?.isDigit() == true) index++
        return index > start
    }

    private fun skipWhitespace() {
        while (peek() == ' ' || peek() == '\n' || peek() == '\r' || peek() == '\t') index++
    }

    private fun expect(character: Char) {
        require(consume(character))
    }

    private fun consume(character: Char): Boolean {
        if (peek() != character) return false
        index++
        return true
    }

    private fun peek(): Char? = source.getOrNull(index)
}

private fun Char.hexValue(): Int = when (this) {
    in '0'..'9' -> code - '0'.code
    in 'a'..'f' -> code - 'a'.code + 10
    in 'A'..'F' -> code - 'A'.code + 10
    else -> throw IllegalArgumentException("invalid json")
}

package co.uzzu.kondor.template

import co.uzzu.kondor.template.parse.Strings

class TemplateException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Thrown by functions to stop the current template, e.g. a partial's `return`; never wrapped as an error. */
open class TemplateSignal(message: String) : RuntimeException(message)

/** A callable member of a [TemplateObject] or a template function. Arguments are already evaluated. */
fun interface TemplateFunction {
    fun call(args: List<Any?>): Any?
}

/** A value whose fields and methods templates can access, like a Go struct with methods. */
interface TemplateObject {
    /** Name of the type used in error messages. */
    val typeName: String get() = this::class.simpleName ?: "object"

    /** Returns the member called [name], or null when there is none. */
    fun member(name: String): TemplateFunction?
}

/** A value that can be zero, such as a time; zero values are falsy in templates. */
interface Zeroable {
    val isZero: Boolean
}

/** A map whose keys are looked up case-insensitively, like site and page params. */
class Params(entries: Map<String, Any?>) : AbstractMap<String, Any?>() {
    private val map: Map<String, Any?> = entries.entries.associate { (k, v) -> k.lowercase() to wrap(v) }

    override val entries: Set<Map.Entry<String, Any?>> get() = map.entries

    override fun get(key: String): Any? = map[key.lowercase()]

    override fun containsKey(key: String): Boolean = map.containsKey(key.lowercase())

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun wrap(v: Any?): Any? = when (v) {
            is Params -> {
                v
            }
            is Map<*, *> -> {
                Params(v as Map<String, Any?>)
            }
            is List<*> -> {
                v.map { wrap(it) }
            }
            else -> {
                v
            }
        }
    }
}

/** Content that is known to be safe in a particular context, like Go's html/template content types. */
sealed class SafeContent(val value: String) {
    override fun toString(): String = value

    override fun equals(other: Any?): Boolean = other is SafeContent && other::class == this::class && other.value == value

    override fun hashCode(): Int = value.hashCode()
}

class SafeHTML(value: String) : SafeContent(value)

class SafeHTMLAttr(value: String) : SafeContent(value)

class SafeCSS(value: String) : SafeContent(value)

class SafeJS(value: String) : SafeContent(value)

class SafeJSStr(value: String) : SafeContent(value)

class SafeURL(value: String) : SafeContent(value)

class SafeSrcset(value: String) : SafeContent(value)

object Values {
    private const val ByteMask = 0xff
    private const val MinPlainExponent = -4
    private const val MaxPlainExponent = 6

    /** Go template truthiness, extended for values that can be zero. */
    fun isTrue(v: Any?): Boolean = when (v) {
        null -> {
            false
        }
        is Boolean -> {
            v
        }
        is String -> {
            v.isNotEmpty()
        }
        is SafeContent -> {
            v.value.isNotEmpty()
        }
        is Number -> {
            isNonZero(v)
        }
        is Collection<*> -> {
            v.isNotEmpty()
        }
        is Map<*, *> -> {
            v.isNotEmpty()
        }
        is Array<*> -> {
            v.isNotEmpty()
        }
        is Zeroable -> {
            !v.isZero
        }
        else -> {
            true
        }
    }

    private fun isNonZero(n: Number): Boolean = when (n) {
        is Double -> {
            n != 0.0
        }
        is Float -> {
            n != 0f
        }
        else -> {
            n.toLong() != 0L
        }
    }

    fun isInteger(v: Any?): Boolean = v is Long || v is Int || v is Short || v is Byte

    fun isFloat(v: Any?): Boolean = v is Double || v is Float

    /** Formats a value the way Go's `fmt.Sprint` formats a single operand. */
    fun print(v: Any?): String = when (v) {
        null -> {
            "<nil>"
        }
        is String -> {
            v
        }
        is Double -> {
            formatFloat(v)
        }
        is Float -> {
            formatFloat(v.toDouble())
        }
        is Number, is Boolean -> {
            v.toString()
        }
        is Char -> {
            v.code.toString()
        }
        is Map<*, *> -> {
            printMap(v)
        }
        is Collection<*> -> {
            v.joinToString(" ", "[", "]") { print(it) }
        }
        is Array<*> -> {
            v.joinToString(" ", "[", "]") { print(it) }
        }
        else -> {
            v.toString()
        }
    }

    private fun printMap(m: Map<*, *>): String {
        val keys = sortKeys(m.keys.toList())
        return keys.joinToString(" ", "map[", "]") { "${print(it)}:${print(m[it])}" }
    }

    /** Sorts map keys the way Go's fmt and text/template do: numbers numerically, strings lexically. */
    fun sortKeys(keys: List<Any?>): List<Any?> = keys.sortedWith { a, b ->
        when {
            a is Number && b is Number -> {
                a.toDouble().compareTo(b.toDouble())
            }
            else -> {
                compareStrings(print(a), print(b))
            }
        }
    }

    /** Compares strings by UTF-8 bytes, like Go. */
    fun compareStrings(a: String, b: String): Int {
        val x = a.encodeToByteArray()
        val y = b.encodeToByteArray()
        for (i in 0 until minOf(x.size, y.size)) {
            val c = (x[i].toInt() and ByteMask) - (y[i].toInt() and ByteMask)
            if (c != 0) {
                return c
            }
        }
        return x.size - y.size
    }

    /** Formats a float like Go's `%v` (shortest representation, exponent outside [-4, 6)). */
    fun formatFloat(d: Double): String {
        if (d.isNaN()) {
            return "NaN"
        }
        if (d.isInfinite()) {
            return if (d > 0) { "+Inf" } else { "-Inf" }
        }
        if (d == 0.0) {
            return if (1.0 / d < 0) { "-0" } else { "0" }
        }
        val (digits, exp) = shortestDigits(d)
        val negative = d < 0
        val e = exp - 1
        val body = if (e < MinPlainExponent || e >= MaxPlainExponent) {
            val mantissa = if (digits.length > 1) { digits[0] + "." + digits.substring(1) } else { digits }
            val sign = if (e < 0) { "-" } else { "+" }
            val abs = kotlin.math.abs(e)
            "${mantissa}e$sign${abs.toString().padStart(2, '0')}"
        } else if (exp <= 0) {
            "0." + "0".repeat(-exp) + digits
        } else if (exp >= digits.length) {
            digits + "0".repeat(exp - digits.length)
        } else {
            digits.substring(0, exp) + "." + digits.substring(exp)
        }
        return if (negative) { "-$body" } else { body }
    }

    /** Returns the shortest decimal digits of [d] and the decimal exponent (value = 0.digits × 10^exp). */
    private fun shortestDigits(d: Double): Pair<String, Int> {
        // Kotlin's toString gives the shortest representation that round-trips.
        val s = kotlin.math.abs(d).toString().lowercase()
        val mantissa = s.substringBefore('e')
        val exponent = if (s.contains('e')) { s.substringAfter('e').toInt() } else { 0 }
        val intPart = mantissa.substringBefore('.')
        val fracPart = mantissa.substringAfter('.', "")
        var digits = (intPart + fracPart).trimStart('0')
        val leadingZeros = (intPart + fracPart).length - (intPart + fracPart).trimStart('0').length
        var exp = intPart.length + exponent - leadingZeros
        digits = digits.trimEnd('0')
        if (digits.isEmpty()) {
            digits = "0"
            exp = 1
        }
        return digits to exp
    }

    fun quote(s: String): String = Strings.quote(s)
}

package co.uzzu.kondor.template

import co.uzzu.kondor.template.parse.Strings
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/** A subset of Go's fmt package: `Sprint`, `Sprintln` and `Sprintf`. */
object Fmt {
    private const val DefaultPrecision = 6
    private const val HexRadix = 16
    private const val ByteMask = 0xff
    private const val TEN = 10.0
    private const val HALF = 0.5

    @Suppress("ComplexCondition")
    fun sprint(args: List<Any?>): String {
        val sb = StringBuilder()
        args.forEachIndexed { i, a ->
            if (i > 0 && a !is String && args[i - 1] !is String) {
                sb.append(' ')
            }
            sb.append(Values.print(a))
        }
        return sb.toString()
    }

    fun sprintln(args: List<Any?>): String = args.joinToString(" ") { Values.print(it) } + "\n"

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    fun sprintf(format: String, args: List<Any?>): String {
        val sb = StringBuilder()
        var argIndex = 0
        var i = 0
        while (i < format.length) {
            val c = format[i]
            if (c != '%') {
                sb.append(c)
                i++
                continue
            }
            i++
            if (i >= format.length) {
                sb.append("%!(NOVERB)")
                break
            }
            val spec = Spec()
            while (i < format.length && format[i] in "-+# 0") {
                when (format[i]) {
                    '-' -> {
                        spec.minus = true
                    }
                    '+' -> {
                        spec.plus = true
                    }
                    '#' -> {
                        spec.sharp = true
                    }
                    ' ' -> {
                        spec.space = true
                    }
                    '0' -> {
                        spec.zero = true
                    }
                }
                i++
            }
            val (width, afterWidth) = readNumber(format, i)
            spec.width = width
            i = afterWidth
            if (i < format.length && format[i] == '.') {
                val (precision, afterPrecision) = readNumber(format, i + 1)
                spec.precision = precision ?: 0
                i = afterPrecision
            }
            if (i >= format.length) {
                sb.append("%!(NOVERB)")
                break
            }
            val verb = format[i++]
            if (verb == '%') {
                sb.append('%')
                continue
            }
            if (argIndex >= args.size) {
                sb.append("%!").append(verb).append("(MISSING)")
                continue
            }
            sb.append(pad(formatOne(verb, args[argIndex++], spec), spec))
        }
        if (argIndex < args.size) {
            sb.append("%!(EXTRA ")
            sb.append(args.drop(argIndex).joinToString(", ") { "${goTypeName(it)}=${Values.print(it)}" })
            sb.append(")")
        }
        return sb.toString()
    }

    private fun readNumber(s: String, from: Int): Pair<Int?, Int> {
        var i = from
        while (i < s.length && s[i].isDigit()) {
            i++
        }
        return (if (i > from) { s.substring(from, i).toInt() } else { null }) to i
    }

    private fun pad(s: String, spec: Spec): String {
        val width = spec.width ?: return s
        if (s.length >= width) {
            return s
        }
        return when {
            spec.minus -> {
                s.padEnd(width)
            }
            spec.zero && (s.startsWith("-") || s.startsWith("+")) -> {
                s[0] + s.substring(1).padStart(width - 1, '0')
            }
            spec.zero -> {
                s.padStart(width, '0')
            }
            else -> {
                s.padStart(width)
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun formatOne(verb: Char, arg: Any?, spec: Spec): String = when (verb) {
        'v' -> {
            if (spec.sharp && arg is String) { Strings.quote(arg) } else Values.print(arg)
        }
        's' -> {
            val s = stringOf(arg)
            spec.precision?.let { s.take(it) } ?: s
        }
        'q' -> {
            Strings.quote(stringOf(arg))
        }
        'd' -> {
            integerOf(arg)?.let { signed(it.toString(), it >= 0, spec) } ?: bad(verb, arg)
        }
        'f', 'F' -> {
            doubleOf(arg)?.let { signed(fixed(abs(it), spec.precision ?: DefaultPrecision), it >= 0, spec) } ?: bad(verb, arg)
        }
        'x', 'X' -> {
            hex(arg, verb == 'X') ?: bad(verb, arg)
        }
        't' -> {
            if (arg is Boolean) { arg.toString() } else { bad(verb, arg) }
        }
        'c' -> {
            integerOf(arg)?.let { cp -> StringBuilder().also { Strings.appendCodePoint(it, cp.toInt()) }.toString() }
                ?: bad(verb, arg)
        }
        'T' -> {
            goTypeName(arg)
        }
        else -> {
            bad(verb, arg)
        }
    }

    private fun signed(digits: String, positive: Boolean, spec: Spec): String = when {
        !positive -> {
            digits
        }
        spec.plus -> {
            "+$digits"
        }
        spec.space -> {
            " $digits"
        }
        else -> {
            digits
        }
    }

    private fun bad(verb: Char, arg: Any?): String = "%!$verb(${goTypeName(arg)}=${Values.print(arg)})"

    private fun stringOf(arg: Any?): String = Values.print(arg)

    private fun integerOf(arg: Any?): Long? = if (Values.isInteger(arg)) { (arg as Number).toLong() } else { null }

    private fun doubleOf(arg: Any?): Double? = if (arg is Number) { arg.toDouble() } else { null }

    private fun hex(arg: Any?, upper: Boolean): String? {
        val s = when {
            Values.isInteger(arg) -> {
                (arg as Number).toLong().toString(HexRadix)
            }
            arg is String -> {
                arg.encodeToByteArray().joinToString("") { (it.toInt() and ByteMask).toString(HexRadix).padStart(2, '0') }
            }
            else -> {
                return null
            }
        }
        return if (upper) { s.uppercase() } else { s }
    }

    /** Formats [d] with exactly [precision] digits after the decimal point, rounding half to even like Go. */
    fun fixed(d: Double, precision: Int): String {
        val factor = TEN.pow(precision)
        val scaled = d * factor
        var r = round(scaled)
        if (abs(scaled - r) == HALF) {
            r = if (r % 2 == 0.0) { r } else r - 1
        }
        val digits = r.toLong().toString().padStart(precision + 1, '0')
        if (precision == 0) {
            return digits
        }
        return digits.substring(0, digits.length - precision) + "." + digits.substring(digits.length - precision)
    }

    fun goTypeName(arg: Any?): String = when (arg) {
        null -> {
            "<nil>"
        }
        is String -> {
            "string"
        }
        is Long -> {
            "int"
        }
        is Int -> {
            "int"
        }
        is Double -> {
            "float64"
        }
        is Boolean -> {
            "bool"
        }
        is List<*> -> {
            "[]interface {}"
        }
        is Map<*, *> -> {
            "map[string]interface {}"
        }
        is SafeHTML -> {
            "template.HTML"
        }
        else -> {
            (arg as? TemplateObject)?.typeName ?: arg::class.simpleName.orEmpty()
        }
    }

    @Suppress("UseDataClass") // Mutable parse state.
    private class Spec(
        var minus: Boolean = false,
        var plus: Boolean = false,
        var sharp: Boolean = false,
        var space: Boolean = false,
        var zero: Boolean = false,
        var width: Int? = null,
        var precision: Int? = null,
    )
}

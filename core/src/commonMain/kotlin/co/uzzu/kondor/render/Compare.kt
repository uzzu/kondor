package co.uzzu.kondor.render

import co.uzzu.kondor.template.SafeContent
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.Values
import co.uzzu.kondor.time.GoTime

/** Comparison as done by layout templates: numbers compare by value, typed strings as strings, times by instant. */
object Comparison {
    private const val NanosPerSecond = 1e9

    private val Ordering: Map<String, (Int) -> Boolean> = mapOf(
        "<" to { c -> c < 0 },
        "lt" to { c -> c < 0 },
        "<=" to { c -> c <= 0 },
        "le" to { c -> c <= 0 },
        ">" to { c -> c > 0 },
        "gt" to { c -> c > 0 },
        ">=" to { c -> c >= 0 },
        "ge" to { c -> c >= 0 },
    )

    private fun normalize(v: Any?): Any? = when (v) {
        is SafeContent -> {
            v.value
        }
        is Number -> {
            v.toDouble()
        }
        is Char -> {
            v.toString()
        }
        is GoTime -> {
            v.epochSeconds.toDouble() * NanosPerSecond + v.nanos
        }
        else -> {
            v
        }
    }

    fun eq(a: Any?, b: Any?): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        if (x is List<*> && y is List<*>) {
            return x.size == y.size && x.indices.all { eq(x[it], y[it]) }
        }
        return x == y
    }

    fun compare(a: Any?, b: Any?): Int {
        val x = normalize(a) ?: zeroLike(normalize(b))
        val y = normalize(b) ?: zeroLike(x)
        return when {
            x is Double && y is Double -> {
                x.compareTo(y)
            }
            x is String && y is String -> {
                Values.compareStrings(x, y)
            }
            x is Boolean && y is Boolean -> {
                x.compareTo(y)
            }
            else -> {
                throw TemplateException("unable to compare ${typeOf(a)} and ${typeOf(b)}")
            }
        }
    }

    private fun typeOf(v: Any?): String? = v?.let { it::class.simpleName }

    private fun zeroLike(v: Any?): Any? = when (v) {
        is Double -> {
            0.0
        }
        is String -> {
            ""
        }
        is Boolean -> {
            false
        }
        else -> {
            null
        }
    }

    /** Matches an element value against `where`'s operator and value. */
    fun matches(value: Any?, op: String, match: Any?): Boolean {
        val operator = op.lowercase()
        Ordering[operator]?.let { test -> return value != null && match != null && test(compare(value, match)) }
        return when (operator) {
            "", "=", "==", "eq" -> {
                eq(value, match)
            }
            "!=", "<>", "ne" -> {
                !eq(value, match)
            }
            "in" -> {
                contains(match, value)
            }
            "not in" -> {
                !contains(match, value)
            }
            "intersect" -> {
                value is Collection<*> && match is Collection<*> && value.any { v -> match.any { eq(v, it) } }
            }
            else -> {
                throw TemplateException("where: unknown operator $op")
            }
        }
    }

    private fun contains(collection: Any?, value: Any?): Boolean {
        if (collection is Collection<*>) {
            return collection.any { eq(value, it) }
        }
        return collection?.toString()?.contains(value.toString()) == true
    }
}

/** Arithmetic for `add`, `sub`, `mul` and `div`: integers stay integers, anything else becomes a float. */
object Arith {
    fun apply(op: Char, a: Any?, b: Any?): Any? {
        val anyString = a is String || b is String
        if (op == '+' && anyString) {
            return Functions.str(a) + Functions.str(b)
        }
        if (a !is Number || b !is Number) {
            throw TemplateException("can't apply the operator to the values")
        }
        val integers = Values.isInteger(a) && Values.isInteger(b)
        return if (integers) { longs(op, a.toLong(), b.toLong()) } else { doubles(op, a.toDouble(), b.toDouble()) }
    }

    private fun longs(op: Char, x: Long, y: Long): Long = when (op) {
        '+' -> {
            x + y
        }
        '-' -> {
            x - y
        }
        '*' -> {
            x * y
        }
        else -> {
            if (y == 0L) {
                throw TemplateException("can't divide the value by 0")
            }
            x / y
        }
    }

    private fun doubles(op: Char, x: Double, y: Double): Double = when (op) {
        '+' -> {
            x + y
        }
        '-' -> {
            x - y
        }
        '*' -> {
            x * y
        }
        else -> {
            x / y
        }
    }
}

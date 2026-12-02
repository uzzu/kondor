package co.uzzu.kondor.render

import co.uzzu.kondor.render.KotlinEvaluator.LambdaValue
import co.uzzu.kondor.template.SafeContent
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.time.DatePattern
import co.uzzu.kondor.time.GoTime

/** Kotlin standard library members and operators for the values that layouts in the Kotlin-style syntax see. */
@Suppress("TooManyFunctions")
internal object KotlinMembers {
    /** Returned when a member is not one of these, so the evaluator looks further. */
    val Unknown = Any()

    fun call(target: Any?, name: String, args: List<Any?>, lambda: LambdaValue?): Any? {
        val any = anyMember(target, name, args, lambda)
        if (any !== Unknown || target == null) {
            return any
        }
        val result = when (target) {
            is String, is SafeContent -> {
                string(Functions.str(target), name, args, lambda)
            }
            is Map<*, *> -> {
                map(target, name, args, lambda)
            }
            is Map.Entry<*, *>, is Pair<*, *>, is IndexedValue<*> -> {
                component(target, name)
            }
            is Number -> {
                number(target, name, args)
            }
            is GoTime -> {
                if (name == "format" && args.size == 1) { DatePattern.format(target, args[0].toString()) } else { Unknown }
            }
            else -> {
                other(target, name, args, lambda)
            }
        }
        return rewrap(target, result)
    }

    private fun other(target: Any, name: String, args: List<Any?>, lambda: LambdaValue?): Any? = when (target) {
        is ShortcodeArgs -> {
            target.member(name, args)
        }
        else -> {
            // A member can return null (`find`), so a missing collection is checked apart from the result.
            val items = iterable(target)
            if (items == null) { Unknown } else { list(items, name, args, lambda) }
        }
    }

    /** Lists of pages stay page lists, so that their own members (`byTitle`, `groupByDate`, ...) keep working. */
    private fun rewrap(target: Any?, result: Any?): Any? {
        val list = (result as? List<*>)?.takeIf { it !is PageList }
        if (target !is PageList || list == null) {
            return result
        }
        val pages = list.filterIsInstance<PageObject>()
        return if (pages.size == list.size) { PageList(pages) } else { result }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun anyMember(target: Any?, name: String, args: List<Any?>, lambda: LambdaValue?): Any? = when (name) {
        "let" -> {
            need(lambda, name).call(listOf(target))
        }
        "takeIf" -> {
            if (KotlinEvaluator.truth(need(lambda, name).call(listOf(target)))) { target } else { null }
        }
        "takeUnless" -> {
            if (KotlinEvaluator.truth(need(lambda, name).call(listOf(target)))) { null } else { target }
        }
        "toString" -> {
            if (target == null) { "null" } else { Functions.str(target) }
        }
        "orEmpty" -> {
            target ?: ""
        }
        "isNullOrEmpty" -> {
            target == null || Functions.str(target).isEmpty() || (target as? Collection<*>)?.isEmpty() == true
        }
        "isNullOrBlank" -> {
            target == null || Functions.str(target).isBlank()
        }
        "equals" -> {
            Comparison.eq(target, args.firstOrNull())
        }
        else -> {
            Unknown
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private fun string(s: String, name: String, args: List<Any?>, lambda: LambdaValue?): Any? = when (name) {
        "length" -> {
            s.length.toLong()
        }
        "isEmpty" -> {
            s.isEmpty()
        }
        "isNotEmpty" -> {
            s.isNotEmpty()
        }
        "isBlank" -> {
            s.isBlank()
        }
        "isNotBlank" -> {
            s.isNotBlank()
        }
        "uppercase" -> {
            s.uppercase()
        }
        "lowercase" -> {
            s.lowercase()
        }
        "trim" -> {
            s.trim()
        }
        "trimStart" -> {
            s.trimStart()
        }
        "trimEnd" -> {
            s.trimEnd()
        }
        "replace" -> {
            s.replace(str(args, 0), str(args, 1))
        }
        "startsWith" -> {
            s.startsWith(str(args, 0))
        }
        "endsWith" -> {
            s.endsWith(str(args, 0))
        }
        "contains" -> {
            s.contains(str(args, 0))
        }
        "indexOf" -> {
            s.indexOf(str(args, 0)).toLong()
        }
        "take" -> {
            s.take(int(args, 0))
        }
        "drop" -> {
            s.drop(int(args, 0))
        }
        "takeLast" -> {
            s.takeLast(int(args, 0))
        }
        "dropLast" -> {
            s.dropLast(int(args, 0))
        }
        "substring" -> {
            if (args.size > 1) { s.substring(int(args, 0), int(args, 1)) } else { s.substring(int(args, 0)) }
        }
        "removePrefix" -> {
            s.removePrefix(str(args, 0))
        }
        "removeSuffix" -> {
            s.removeSuffix(str(args, 0))
        }
        "split" -> {
            s.split(str(args, 0))
        }
        "lines" -> {
            s.lines()
        }
        "padStart" -> {
            s.padStart(int(args, 0), args.getOrNull(1)?.toString()?.firstOrNull() ?: ' ')
        }
        "padEnd" -> {
            s.padEnd(int(args, 0), args.getOrNull(1)?.toString()?.firstOrNull() ?: ' ')
        }
        "repeat" -> {
            s.repeat(int(args, 0))
        }
        "ifEmpty" -> {
            s.ifEmpty { need(lambda, name).call(emptyList()) }
        }
        "ifBlank" -> {
            if (s.isBlank()) { need(lambda, name).call(emptyList()) } else { s }
        }
        "toInt", "toLong" -> {
            s.trim().toLong()
        }
        "toIntOrNull", "toLongOrNull" -> {
            s.trim().toLongOrNull()
        }
        "toDouble" -> {
            s.trim().toDouble()
        }
        else -> {
            Unknown
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private fun list(xs: List<Any?>, name: String, args: List<Any?>, lambda: LambdaValue?): Any? = when (name) {
        "size" -> {
            xs.size.toLong()
        }
        "count" -> {
            (lambda?.let { f -> xs.count { test(f, it) } } ?: xs.size).toLong()
        }
        "lastIndex" -> {
            xs.lastIndex.toLong()
        }
        "isEmpty" -> {
            xs.isEmpty()
        }
        "isNotEmpty" -> {
            xs.isNotEmpty()
        }
        "first" -> {
            first(xs, lambda) ?: throw TemplateException("the list has no matching element")
        }
        "last" -> {
            first(xs.asReversed(), lambda) ?: throw TemplateException("the list has no matching element")
        }
        "firstOrNull", "find" -> {
            lambda?.let { f -> xs.firstOrNull { test(f, it) } } ?: if (name == "find") { null } else { xs.firstOrNull() }
        }
        "lastOrNull" -> {
            lambda?.let { f -> xs.lastOrNull { test(f, it) } } ?: xs.lastOrNull()
        }
        "get", "elementAt" -> {
            xs[int(args, 0)]
        }
        "getOrNull" -> {
            xs.getOrNull(int(args, 0))
        }
        "take" -> {
            xs.take(int(args, 0))
        }
        "drop" -> {
            xs.drop(int(args, 0))
        }
        "takeLast" -> {
            xs.takeLast(int(args, 0))
        }
        "dropLast" -> {
            xs.dropLast(int(args, 0))
        }
        "takeWhile" -> {
            need(lambda, name).let { f -> xs.takeWhile { test(f, it) } }
        }
        "dropWhile" -> {
            need(lambda, name).let { f -> xs.dropWhile { test(f, it) } }
        }
        "filter" -> {
            need(lambda, name).let { f -> xs.filter { test(f, it) } }
        }
        "filterNot" -> {
            need(lambda, name).let { f -> xs.filterNot { test(f, it) } }
        }
        "filterNotNull" -> {
            xs.filterNotNull()
        }
        "map" -> {
            need(lambda, name).let { f -> xs.map { f.call(listOf(it)) } }
        }
        "mapNotNull" -> {
            need(lambda, name).let { f -> xs.mapNotNull { f.call(listOf(it)) } }
        }
        "mapIndexed" -> {
            need(lambda, name).let { f -> xs.mapIndexed { i, x -> f.call(listOf(i.toLong(), x)) } }
        }
        "flatMap" -> {
            need(lambda, name).let { f -> xs.flatMap { iterable(f.call(listOf(it))).orEmpty() } }
        }
        "flatten" -> {
            xs.flatMap { iterable(it).orEmpty() }
        }
        "withIndex" -> {
            xs.withIndex().map { IndexedValue(it.index, it.value) }
        }
        "sorted" -> {
            xs.sortedWith(Comparison::compare)
        }
        "sortedDescending" -> {
            xs.sortedWith { a, b -> Comparison.compare(b, a) }
        }
        "sortedBy" -> {
            need(lambda, name).let { f -> xs.sortedWith { a, b -> Comparison.compare(f.call(listOf(a)), f.call(listOf(b))) } }
        }
        "sortedByDescending" -> {
            need(lambda, name).let { f -> xs.sortedWith { a, b -> Comparison.compare(f.call(listOf(b)), f.call(listOf(a))) } }
        }
        "reversed" -> {
            xs.reversed()
        }
        "distinct" -> {
            distinctBy(xs) { it }
        }
        "distinctBy" -> {
            need(lambda, name).let { f -> distinctBy(xs) { f.call(listOf(it)) } }
        }
        "groupBy" -> {
            need(lambda, name).let { f -> xs.groupBy { key(f.call(listOf(it))) } }
        }
        "associateBy" -> {
            need(lambda, name).let { f -> xs.associateBy { key(f.call(listOf(it))) } }
        }
        "chunked" -> {
            xs.chunked(int(args, 0))
        }
        "contains" -> {
            contains(xs, args.firstOrNull())
        }
        "indexOf" -> {
            xs.indexOfFirst { Comparison.eq(it, args.firstOrNull()) }.toLong()
        }
        "any" -> {
            lambda?.let { f -> xs.any { test(f, it) } } ?: xs.isNotEmpty()
        }
        "all" -> {
            need(lambda, name).let { f -> xs.all { test(f, it) } }
        }
        "none" -> {
            lambda?.let { f -> xs.none { test(f, it) } } ?: xs.isEmpty()
        }
        "sumOf" -> {
            need(lambda, name).let { f -> xs.fold<Any?, Any?>(0L) { acc, x -> operator("+", acc, f.call(listOf(x))) } }
        }
        "maxByOrNull" -> {
            need(lambda, name).let { f -> xs.sortedWith { a, b -> Comparison.compare(f.call(listOf(b)), f.call(listOf(a))) } }
                .firstOrNull()
        }
        "minByOrNull" -> {
            need(lambda, name).let { f -> xs.sortedWith { a, b -> Comparison.compare(f.call(listOf(a)), f.call(listOf(b))) } }
                .firstOrNull()
        }
        "joinToString" -> {
            val separator = args.getOrNull(0)?.let { Functions.str(it) } ?: ", "
            xs.joinToString(separator, str(args, 1), str(args, 2)) { Functions.str(lambda?.call(listOf(it)) ?: it) }
        }
        "plus" -> {
            xs + (iterable(args.firstOrNull()) ?: listOf(args.firstOrNull()))
        }
        "toList" -> {
            xs
        }
        "toSet" -> {
            distinctBy(xs) { it }
        }
        else -> {
            Unknown
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun map(m: Map<*, *>, name: String, args: List<Any?>, lambda: LambdaValue?): Any? = when (name) {
        "size" -> {
            m.size.toLong()
        }
        "isEmpty" -> {
            m.isEmpty()
        }
        "isNotEmpty" -> {
            m.isNotEmpty()
        }
        "keys" -> {
            m.keys.toList()
        }
        "values" -> {
            m.values.toList()
        }
        "entries" -> {
            m.entries.toList()
        }
        "containsKey" -> {
            m.containsKey(args.firstOrNull())
        }
        "get" -> {
            m[args.firstOrNull()]
        }
        "getOrDefault" -> {
            m[args.firstOrNull()] ?: args.getOrNull(1)
        }
        "getOrElse" -> {
            m[args.firstOrNull()] ?: need(lambda, name).call(emptyList())
        }
        else -> {
            if (m.containsKey(name)) { Unknown } else { list(m.entries.toList(), name, args, lambda) }
        }
    }

    private fun component(v: Any, name: String): Any? = when (name) {
        "key", "first", "index", "component1" -> {
            components(v)?.get(0)
        }
        "value", "second", "component2" -> {
            components(v)?.get(1)
        }
        else -> {
            Unknown
        }
    }

    /** The two parts of map entries, pairs and indexed values, for `key`/`value` and lambdas with two parameters. */
    fun components(v: Any): List<Any?>? = when (v) {
        is Map.Entry<*, *> -> {
            listOf(v.key, v.value)
        }
        is Pair<*, *> -> {
            listOf(v.first, v.second)
        }
        is IndexedValue<*> -> {
            listOf(v.index.toLong(), v.value)
        }
        else -> {
            null
        }
    }

    private fun number(n: Number, name: String, args: List<Any?>): Any? = when (name) {
        "toInt", "toLong" -> {
            n.toLong()
        }
        "toDouble" -> {
            n.toDouble()
        }
        "coerceAtLeast" -> {
            if (Comparison.compare(n, args.firstOrNull()) < 0) { args.firstOrNull() } else { n }
        }
        "coerceAtMost" -> {
            if (Comparison.compare(n, args.firstOrNull()) > 0) { args.firstOrNull() } else { n }
        }
        else -> {
            Unknown
        }
    }

    /** Kotlin functions that can be called without a receiver. */
    fun global(name: String, args: List<Any?>): Any? = when (name) {
        "listOf" -> {
            args
        }
        "mapOf" -> {
            args.associate { it as? Pair<*, *> ?: throw TemplateException("mapOf takes pairs: \"key\" to value") }
        }
        "maxOf" -> {
            args.sortedWith { a, b -> Comparison.compare(b, a) }.first()
        }
        "minOf" -> {
            args.sortedWith(Comparison::compare).first()
        }
        else -> {
            Unknown
        }
    }

    /** The elements a `for` loop goes through, or null when [v] is not a collection. */
    fun iterable(v: Any?): List<Any?>? = when (v) {
        null -> {
            emptyList()
        }
        is List<*> -> {
            v
        }
        is Iterable<*> -> {
            v.toList()
        }
        is Array<*> -> {
            v.toList()
        }
        is Map<*, *> -> {
            v.entries.toList()
        }
        else -> {
            null
        }
    }

    fun contains(collection: Any?, value: Any?): Boolean = when (collection) {
        null -> {
            false
        }
        is String, is SafeContent -> {
            Functions.str(collection).contains(Functions.str(value))
        }
        is Map<*, *> -> {
            collection.containsKey(value) || value is String && collection[value] != null
        }
        else -> {
            iterable(collection)?.any { Comparison.eq(it, value) }
                ?: throw TemplateException("cannot look for a value in ${KotlinEvaluator.typeName(collection)}")
        }
    }

    /** Arithmetic, ranges and `to`; null when the operator does not apply to the values. */
    @Suppress("CyclomaticComplexMethod")
    fun operator(op: String, a: Any?, b: Any?): Any? = when (op) {
        "+" -> {
            when {
                a is List<*> -> {
                    a + (iterable(b) ?: listOf(b))
                }
                a is String || a is SafeContent || b is String || b is SafeContent -> {
                    Functions.str(a) + Functions.str(b)
                }
                else -> {
                    numbers(a, b) { Arith.apply('+', a, b) }
                }
            }
        }
        "-", "*", "/" -> {
            numbers(a, b) { Arith.apply(op[0], a, b) }
        }
        "%" -> {
            numbers(a, b) { remainder(a as Number, b as Number) }
        }
        ".." -> {
            numbers(a, b) { ((a as Number).toLong()..(b as Number).toLong()).toList() }
        }
        "until" -> {
            numbers(a, b) { ((a as Number).toLong() until (b as Number).toLong()).toList() }
        }
        "downTo" -> {
            numbers(a, b) { ((a as Number).toLong() downTo (b as Number).toLong()).toList() }
        }
        "step" -> {
            (a as? List<*>)?.let { xs -> xs.filterIndexed { i, _ -> i % (b as Number).toInt() == 0 } }
        }
        "to" -> {
            a to b
        }
        else -> {
            null
        }
    }

    private fun remainder(a: Number, b: Number): Number {
        val integers = (a is Long || a is Int) && (b is Long || b is Int)
        if (integers && b.toLong() == 0L) {
            throw TemplateException("can't divide the value by 0")
        }
        return if (integers) { a.toLong() % b.toLong() } else { a.toDouble() % b.toDouble() }
    }

    private inline fun numbers(a: Any?, b: Any?, block: () -> Any?): Any? =
        if (a is Number && b is Number) { block() } else { null }

    private fun first(xs: List<Any?>, lambda: LambdaValue?): Any? =
        if (lambda == null) { xs.firstOrNull() } else { xs.firstOrNull { test(lambda, it) } }

    private fun test(f: LambdaValue, x: Any?): Boolean = KotlinEvaluator.truth(f.call(listOf(x)))

    private fun need(lambda: LambdaValue?, name: String): LambdaValue =
        lambda ?: throw TemplateException("$name needs a lambda, like $name { it }")

    private fun str(args: List<Any?>, i: Int): String = Functions.str(args.getOrNull(i))

    private fun int(args: List<Any?>, i: Int): Int =
        (args.getOrNull(i) as? Number)?.toInt() ?: throw TemplateException("argument ${i + 1} must be a number")

    /** Keys that compare like the values do, so that `1` and `1.0` or a string and safe HTML group together. */
    private fun key(v: Any?): Any? = when (v) {
        is SafeContent -> {
            v.value
        }
        else -> {
            v
        }
    }

    private fun distinctBy(xs: List<Any?>, selector: (Any?) -> Any?): List<Any?> {
        val seen = mutableListOf<Any?>()
        return xs.filter { x ->
            val k = selector(x)
            if (seen.any { Comparison.eq(it, k) }) {
                false
            } else {
                seen += k
                true
            }
        }
    }
}

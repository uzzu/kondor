package co.uzzu.kondor.template

/** The predefined functions of Go's text/template. */
object Builtins {
    val functions: Map<String, TemplateFunction> = mapOf(
        // and/or are evaluated by the executor so that they short-circuit.
        "and" to TemplateFunction { args -> args.firstOrNull { !Values.isTrue(it) } ?: args.lastOrNull() },
        "or" to TemplateFunction { args -> args.firstOrNull { Values.isTrue(it) } ?: args.lastOrNull() },
        "not" to TemplateFunction { args -> !Values.isTrue(single("not", args)) },
        "len" to TemplateFunction { args -> length(single("len", args)) },
        "index" to TemplateFunction { args -> index(args) },
        "slice" to TemplateFunction { args -> slice(args) },
        "print" to TemplateFunction { args -> Fmt.sprint(args) },
        "printf" to TemplateFunction { args -> Fmt.sprintf(args[0] as String, args.drop(1)) },
        "println" to TemplateFunction { args -> Fmt.sprintln(args) },
        "html" to TemplateFunction { args -> Escapes.htmlEscapeString(evalArgs(args)) },
        "js" to TemplateFunction { args -> Escapes.jsEscapeString(evalArgs(args)) },
        "urlquery" to TemplateFunction { args -> Escapes.queryEscape(evalArgs(args)) },
        "call" to TemplateFunction { args ->
            val f = args.firstOrNull() as? TemplateFunction ?: throw TemplateException("call of non-function")
            f.call(args.drop(1))
        },
        "eq" to TemplateFunction { args -> args.drop(1).any { Compare.basicEquals(args[0], it) } },
        "ne" to TemplateFunction { args -> !Compare.basicEquals(args[0], args[1]) },
        "lt" to TemplateFunction { args -> Compare.basicCompare(args[0], args[1]) < 0 },
        "le" to TemplateFunction { args -> Compare.basicCompare(args[0], args[1]) <= 0 },
        "gt" to TemplateFunction { args -> Compare.basicCompare(args[0], args[1]) > 0 },
        "ge" to TemplateFunction { args -> Compare.basicCompare(args[0], args[1]) >= 0 },
    )

    /** Like Go's `evalArgs`: a single string is used as is, anything else is formatted with Sprint. */
    fun evalArgs(args: List<Any?>): String {
        if (args.size == 1) {
            val a = args[0]
            if (a is String) {
                return a
            }
        }
        return Fmt.sprint(args)
    }

    private fun single(name: String, args: List<Any?>): Any? {
        if (args.size != 1) {
            throw TemplateException("wrong number of args for $name: want 1 got ${args.size}")
        }
        return args[0]
    }

    fun length(v: Any?): Long = when (v) {
        is String -> {
            v.encodeToByteArray().size.toLong()
        }
        is SafeContent -> {
            v.value.encodeToByteArray().size.toLong()
        }
        is Collection<*> -> {
            v.size.toLong()
        }
        is Map<*, *> -> {
            v.size.toLong()
        }
        is Array<*> -> {
            v.size.toLong()
        }
        is RangeSource -> {
            length(v.rangeItems())
        }
        else -> {
            throw TemplateException("len of type ${Fmt.goTypeName(v)}")
        }
    }

    private fun index(args: List<Any?>): Any? {
        var item = args.firstOrNull()
        for (key in args.drop(1)) {
            item = indexOne(item, key)
        }
        return item
    }

    fun indexOne(item: Any?, key: Any?): Any? = when (item) {
        null -> {
            throw TemplateException("index of untyped nil")
        }
        is List<*> -> {
            item[toIndex(key, item.size)]
        }
        is RangeSource -> {
            indexOne(item.rangeItems(), key)
        }
        is String -> {
            item.encodeToByteArray()[toIndex(key, item.length)].toLong()
        }
        is Map<*, *> -> {
            item[key]
        }
        else -> {
            throw TemplateException("can't index item of type ${Fmt.goTypeName(item)}")
        }
    }

    private fun toIndex(key: Any?, size: Int): Int {
        if (!Values.isInteger(key)) {
            throw TemplateException("cannot index slice/array with type ${Fmt.goTypeName(key)}")
        }
        val i = (key as Number).toInt()
        if (i < 0 || i >= size) {
            throw TemplateException("index out of range: $i")
        }
        return i
    }

    private fun slice(args: List<Any?>): Any? {
        val item = args.firstOrNull()
        val indexes = args.drop(1).map { (it as Number).toInt() }
        return when (item) {
            is String -> {
                val bytes = item.encodeToByteArray()
                val from = indexes.getOrElse(0) { 0 }
                val to = indexes.getOrElse(1) { bytes.size }
                bytes.copyOfRange(from, to).decodeToString()
            }
            is List<*> -> {
                val from = indexes.getOrElse(0) { 0 }
                val to = indexes.getOrElse(1) { item.size }
                item.subList(from, to)
            }
            else -> {
                throw TemplateException("can't slice item of type ${Fmt.goTypeName(item)}")
            }
        }
    }
}

/** Comparison helpers. */
object Compare {
    /** Go's builtin `eq` on basic kinds: integers and floats compare by value within their kind. */
    fun basicEquals(a: Any?, b: Any?): Boolean = when {
        a == null || b == null -> {
            a == b
        }
        Values.isInteger(a) && Values.isInteger(b) -> {
            (a as Number).toLong() == (b as Number).toLong()
        }
        a is Number && b is Number -> {
            a.toDouble() == b.toDouble()
        }
        a is SafeContent || b is SafeContent -> {
            a.toString() == b.toString()
        }
        else -> {
            a == b
        }
    }

    fun basicCompare(a: Any?, b: Any?): Int = when {
        a is Number && b is Number -> {
            a.toDouble().compareTo(b.toDouble())
        }
        a is String && b is String -> {
            Values.compareStrings(a, b)
        }
        a is Comparable<*> && b != null && a::class == b::class -> {
            @Suppress("UNCHECKED_CAST")
            (a as Comparable<Any>).compareTo(b)
        }
        else -> {
            throw TemplateException("incompatible types for comparison")
        }
    }
}

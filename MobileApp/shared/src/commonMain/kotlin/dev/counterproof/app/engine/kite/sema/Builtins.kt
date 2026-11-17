package dev.counterproof.app.engine.kite.sema

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.elementType
import dev.counterproof.app.engine.kite.ast.isAssignableTo
import dev.counterproof.app.engine.kite.ast.isListElement

/** The rows of the built-ins table in blueprint Section 3.1. */
enum class BuiltinGroup { NUMERIC, ARRAYS, ARRAY_BULK, SORTING, STRINGS, LISTS, RECORDS, GRAPH, INT_MAP, HELPERS, GUARDS }

/** How the VM charges fuel for a built-in. Fixed costs carry [base]; size-dependent models have base 0. */
enum class FuelModel(val base: Int) {
    /** 1 fuel. */
    ONE(1),

    /** 2 fuel (IntMap operations). */
    TWO(2),

    /** 3 fuel (`swap`). */
    THREE(3),

    /** n fuel, where n is the number of elements created or touched (array constructors and bulk operations). */
    LINEAR(0),

    /** n * ceil(log2(n + 1)) fuel for a stable sort of n elements. */
    SORT(0),

    /** One fuel per character touched (string concatenation, comparison, substring, reversal). */
    CHARS(0),
}

/** How a built-in is spelled at the use site. */
enum class BuiltinForm {
    /** `name(args)` with no receiver, including constructors such as `IntArray(n)`. */
    FUNCTION,

    /** `receiver.name(args)`. */
    METHOD,

    /** `receiver.name`. */
    PROPERTY,

    /** `Int.MAX_VALUE` and friends. */
    CONSTANT,

    /** An operator on a built-in type: index `get` / `set`, String `plus` / `equals`. */
    OPERATOR,
}

/** Which receiver a [Builtin] applies to. */
enum class ReceiverKind {
    NONE,
    INT,
    LONG,
    CHAR,

    /** The type name `Int` in `Int.MAX_VALUE`. */
    INT_TYPE,

    /** The type name `Long` in `Long.MAX_VALUE`. */
    LONG_TYPE,
    INT_ARRAY,
    LONG_ARRAY,
    BOOLEAN_ARRAY,
    STRING,

    /** Any `List<T>` or `MutableList<T>`. */
    LIST,

    /** Only `MutableList<T>`. */
    MUTABLE_LIST,
    INTERVAL,
    EDGE,
    GRAPH,
    INT_MAP,
    ;

    fun accepts(type: KiteType): Boolean = when (this) {
        NONE, INT_TYPE, LONG_TYPE -> false
        INT -> type == KiteType.Int
        LONG -> type == KiteType.Long
        CHAR -> type == KiteType.Char
        INT_ARRAY -> type == KiteType.IntArray
        LONG_ARRAY -> type == KiteType.LongArray
        BOOLEAN_ARRAY -> type == KiteType.BooleanArray
        STRING -> type == KiteType.String
        LIST -> type is KiteType.ListOf
        MUTABLE_LIST -> type is KiteType.ListOf && type.mutable
        INTERVAL -> type == KiteType.Interval
        EDGE -> type == KiteType.Edge
        GRAPH -> type == KiteType.Graph
        INT_MAP -> type == KiteType.IntMap
    }
}

/** A parameter or result type of a [Builtin], possibly depending on the receiver or on the list type argument. */
sealed interface TypePattern {
    data class Exact(val type: KiteType) : TypePattern

    /** The element type of the receiver (array element, `Char` for String, `T` for lists). */
    data object Element : TypePattern

    /** The receiver's own type (`copyOf()`). */
    data object Receiver : TypePattern

    /** The `T` of `listOf<T>(...)`: explicit, inferred from the first argument, or from the expected type. */
    data object TypeVar : TypePattern

    /** `List<T>`. */
    data object ListOfTypeVar : TypePattern

    /** `MutableList<T>`. */
    data object MutableListOfTypeVar : TypePattern

    /** `.indices`: only valid as a `for` iterable; each iteration yields an `Int`. */
    data object IndexRange : TypePattern
}

/**
 * One built-in signature. Overloads (`maxOf(Int, Int)` and `maxOf(Long, Long)`) are separate entries.
 * [mutatesReceiver] / [mutatedArgument] drive the contract purity check; [terminal] marks `error(...)`, which
 * never returns.
 */
data class Builtin(
    val name: String,
    val form: BuiltinForm,
    val receiver: ReceiverKind,
    val params: List<TypePattern>,
    val result: TypePattern,
    val group: BuiltinGroup,
    val fuel: FuelModel,
    val vararg: Boolean = false,
    val mutatesReceiver: Boolean = false,
    val mutatedArgument: Int? = null,
    val terminal: Boolean = false,
)

sealed interface BuiltinMatch {
    data class Ok(val builtin: Builtin, val type: KiteType) : BuiltinMatch

    data class Error(val message: String) : BuiltinMatch
}

/** The complete registry of Kite built-ins and their typing rules. */
object Builtins {
    private val INT = TypePattern.Exact(KiteType.Int)
    private val LONG = TypePattern.Exact(KiteType.Long)
    private val BOOL = TypePattern.Exact(KiteType.Boolean)
    private val STR = TypePattern.Exact(KiteType.String)
    private val UNIT = TypePattern.Exact(KiteType.Unit)
    private val INTERVALS = TypePattern.Exact(KiteType.ListOf(KiteType.Interval))
    private val ARRAY_RECEIVERS = listOf(ReceiverKind.INT_ARRAY, ReceiverKind.LONG_ARRAY, ReceiverKind.BOOLEAN_ARRAY)
    private val TYPE_RECEIVERS = mapOf("Int" to ReceiverKind.INT_TYPE, "Long" to ReceiverKind.LONG_TYPE)

    val all: List<Builtin> = buildList {
        fun fn(
            name: String,
            params: List<TypePattern>,
            result: TypePattern,
            group: BuiltinGroup,
            fuel: FuelModel,
            vararg: Boolean = false,
            mutatedArgument: Int? = null,
            terminal: Boolean = false,
        ) = add(Builtin(name, BuiltinForm.FUNCTION, ReceiverKind.NONE, params, result, group, fuel, vararg, false, mutatedArgument, terminal))

        fun member(
            form: BuiltinForm,
            name: String,
            receiver: ReceiverKind,
            params: List<TypePattern>,
            result: TypePattern,
            group: BuiltinGroup,
            fuel: FuelModel,
            mutates: Boolean = false,
        ) = add(Builtin(name, form, receiver, params, result, group, fuel, mutatesReceiver = mutates))

        fun method(name: String, receiver: ReceiverKind, params: List<TypePattern>, result: TypePattern, group: BuiltinGroup, fuel: FuelModel, mutates: Boolean = false) = member(BuiltinForm.METHOD, name, receiver, params, result, group, fuel, mutates)

        fun property(name: String, receiver: ReceiverKind, result: TypePattern, group: BuiltinGroup, fuel: FuelModel) = member(BuiltinForm.PROPERTY, name, receiver, emptyList(), result, group, fuel)

        fun operator(name: String, receiver: ReceiverKind, params: List<TypePattern>, result: TypePattern, group: BuiltinGroup, fuel: FuelModel, mutates: Boolean = false) = member(BuiltinForm.OPERATOR, name, receiver, params, result, group, fuel, mutates)

        // Numeric
        for (name in listOf("maxOf", "minOf")) {
            fn(name, listOf(INT, INT), INT, BuiltinGroup.NUMERIC, FuelModel.ONE)
            fn(name, listOf(LONG, LONG), LONG, BuiltinGroup.NUMERIC, FuelModel.ONE)
        }
        fn("abs", listOf(INT), INT, BuiltinGroup.NUMERIC, FuelModel.ONE)
        fn("abs", listOf(LONG), LONG, BuiltinGroup.NUMERIC, FuelModel.ONE)
        for (name in listOf("MAX_VALUE", "MIN_VALUE")) {
            member(BuiltinForm.CONSTANT, name, ReceiverKind.INT_TYPE, emptyList(), INT, BuiltinGroup.NUMERIC, FuelModel.ONE)
            member(BuiltinForm.CONSTANT, name, ReceiverKind.LONG_TYPE, emptyList(), LONG, BuiltinGroup.NUMERIC, FuelModel.ONE)
        }
        method("toLong", ReceiverKind.INT, emptyList(), LONG, BuiltinGroup.NUMERIC, FuelModel.ONE)
        method("toLong", ReceiverKind.LONG, emptyList(), LONG, BuiltinGroup.NUMERIC, FuelModel.ONE)
        method("toInt", ReceiverKind.INT, emptyList(), INT, BuiltinGroup.NUMERIC, FuelModel.ONE)
        method("toInt", ReceiverKind.LONG, emptyList(), INT, BuiltinGroup.NUMERIC, FuelModel.ONE)
        property("code", ReceiverKind.CHAR, INT, BuiltinGroup.NUMERIC, FuelModel.ONE)

        // Arrays
        fn("IntArray", listOf(INT), TypePattern.Exact(KiteType.IntArray), BuiltinGroup.ARRAYS, FuelModel.LINEAR)
        fn("LongArray", listOf(INT), TypePattern.Exact(KiteType.LongArray), BuiltinGroup.ARRAYS, FuelModel.LINEAR)
        fn("BooleanArray", listOf(INT), TypePattern.Exact(KiteType.BooleanArray), BuiltinGroup.ARRAYS, FuelModel.LINEAR)
        fn("intArrayOf", listOf(INT), TypePattern.Exact(KiteType.IntArray), BuiltinGroup.ARRAYS, FuelModel.LINEAR, vararg = true)
        fn("longArrayOf", listOf(LONG), TypePattern.Exact(KiteType.LongArray), BuiltinGroup.ARRAYS, FuelModel.LINEAR, vararg = true)
        fn("booleanArrayOf", listOf(BOOL), TypePattern.Exact(KiteType.BooleanArray), BuiltinGroup.ARRAYS, FuelModel.LINEAR, vararg = true)
        for (array in ARRAY_RECEIVERS) {
            property("size", array, INT, BuiltinGroup.ARRAYS, FuelModel.ONE)
            property("indices", array, TypePattern.IndexRange, BuiltinGroup.ARRAYS, FuelModel.ONE)
            property("lastIndex", array, INT, BuiltinGroup.ARRAYS, FuelModel.ONE)
            operator("get", array, listOf(INT), TypePattern.Element, BuiltinGroup.ARRAYS, FuelModel.ONE)
            operator("set", array, listOf(INT, TypePattern.Element), UNIT, BuiltinGroup.ARRAYS, FuelModel.ONE, mutates = true)
        }

        // Array bulk
        for (array in ARRAY_RECEIVERS) {
            method("copyOf", array, emptyList(), TypePattern.Receiver, BuiltinGroup.ARRAY_BULK, FuelModel.LINEAR)
            method("fill", array, listOf(TypePattern.Element), UNIT, BuiltinGroup.ARRAY_BULK, FuelModel.LINEAR, mutates = true)
            method("reverse", array, emptyList(), UNIT, BuiltinGroup.ARRAY_BULK, FuelModel.LINEAR, mutates = true)
        }
        method("sum", ReceiverKind.INT_ARRAY, emptyList(), INT, BuiltinGroup.ARRAY_BULK, FuelModel.LINEAR)
        method("sum", ReceiverKind.LONG_ARRAY, emptyList(), LONG, BuiltinGroup.ARRAY_BULK, FuelModel.LINEAR)

        // Sorting
        method("sort", ReceiverKind.INT_ARRAY, emptyList(), UNIT, BuiltinGroup.SORTING, FuelModel.SORT, mutates = true)
        method("sort", ReceiverKind.LONG_ARRAY, emptyList(), UNIT, BuiltinGroup.SORTING, FuelModel.SORT, mutates = true)
        fn("sortedByStart", listOf(INTERVALS), INTERVALS, BuiltinGroup.SORTING, FuelModel.SORT)
        fn("sortedByEnd", listOf(INTERVALS), INTERVALS, BuiltinGroup.SORTING, FuelModel.SORT)

        // Strings
        property("length", ReceiverKind.STRING, INT, BuiltinGroup.STRINGS, FuelModel.ONE)
        property("indices", ReceiverKind.STRING, TypePattern.IndexRange, BuiltinGroup.STRINGS, FuelModel.ONE)
        property("lastIndex", ReceiverKind.STRING, INT, BuiltinGroup.STRINGS, FuelModel.ONE)
        operator("get", ReceiverKind.STRING, listOf(INT), TypePattern.Element, BuiltinGroup.STRINGS, FuelModel.ONE)
        method("substring", ReceiverKind.STRING, listOf(INT, INT), STR, BuiltinGroup.STRINGS, FuelModel.CHARS)
        method("reversed", ReceiverKind.STRING, emptyList(), STR, BuiltinGroup.STRINGS, FuelModel.CHARS)
        operator("plus", ReceiverKind.STRING, listOf(STR), STR, BuiltinGroup.STRINGS, FuelModel.CHARS)
        operator("equals", ReceiverKind.STRING, listOf(STR), BOOL, BuiltinGroup.STRINGS, FuelModel.CHARS)

        // Lists
        fn("mutableListOf", emptyList(), TypePattern.MutableListOfTypeVar, BuiltinGroup.LISTS, FuelModel.ONE)
        fn("listOf", listOf(TypePattern.TypeVar), TypePattern.ListOfTypeVar, BuiltinGroup.LISTS, FuelModel.ONE, vararg = true)
        property("size", ReceiverKind.LIST, INT, BuiltinGroup.LISTS, FuelModel.ONE)
        property("indices", ReceiverKind.LIST, TypePattern.IndexRange, BuiltinGroup.LISTS, FuelModel.ONE)
        property("lastIndex", ReceiverKind.LIST, INT, BuiltinGroup.LISTS, FuelModel.ONE)
        operator("get", ReceiverKind.LIST, listOf(INT), TypePattern.Element, BuiltinGroup.LISTS, FuelModel.ONE)
        operator("set", ReceiverKind.MUTABLE_LIST, listOf(INT, TypePattern.Element), UNIT, BuiltinGroup.LISTS, FuelModel.ONE, mutates = true)
        method("add", ReceiverKind.MUTABLE_LIST, listOf(TypePattern.Element), BOOL, BuiltinGroup.LISTS, FuelModel.ONE, mutates = true)
        method("removeLast", ReceiverKind.MUTABLE_LIST, emptyList(), TypePattern.Element, BuiltinGroup.LISTS, FuelModel.ONE, mutates = true)
        method("last", ReceiverKind.LIST, emptyList(), TypePattern.Element, BuiltinGroup.LISTS, FuelModel.ONE)
        method("isEmpty", ReceiverKind.LIST, emptyList(), BOOL, BuiltinGroup.LISTS, FuelModel.ONE)
        method("isNotEmpty", ReceiverKind.LIST, emptyList(), BOOL, BuiltinGroup.LISTS, FuelModel.ONE)
        method("clear", ReceiverKind.MUTABLE_LIST, emptyList(), UNIT, BuiltinGroup.LISTS, FuelModel.ONE, mutates = true)

        // Records
        fn("Interval", listOf(INT, INT), TypePattern.Exact(KiteType.Interval), BuiltinGroup.RECORDS, FuelModel.ONE)
        property("start", ReceiverKind.INTERVAL, INT, BuiltinGroup.RECORDS, FuelModel.ONE)
        property("end", ReceiverKind.INTERVAL, INT, BuiltinGroup.RECORDS, FuelModel.ONE)
        fn("Edge", listOf(INT, INT, INT), TypePattern.Exact(KiteType.Edge), BuiltinGroup.RECORDS, FuelModel.ONE)
        for (field in listOf("u", "v", "w")) property(field, ReceiverKind.EDGE, INT, BuiltinGroup.RECORDS, FuelModel.ONE)

        // Graph
        property("n", ReceiverKind.GRAPH, INT, BuiltinGroup.GRAPH, FuelModel.ONE)
        property("m", ReceiverKind.GRAPH, INT, BuiltinGroup.GRAPH, FuelModel.ONE)
        method("degree", ReceiverKind.GRAPH, listOf(INT), INT, BuiltinGroup.GRAPH, FuelModel.ONE)
        method("neighbor", ReceiverKind.GRAPH, listOf(INT, INT), INT, BuiltinGroup.GRAPH, FuelModel.ONE)
        method("weight", ReceiverKind.GRAPH, listOf(INT, INT), INT, BuiltinGroup.GRAPH, FuelModel.ONE)
        method("edge", ReceiverKind.GRAPH, listOf(INT), TypePattern.Exact(KiteType.Edge), BuiltinGroup.GRAPH, FuelModel.ONE)

        // IntMap
        fn("IntMap", emptyList(), TypePattern.Exact(KiteType.IntMap), BuiltinGroup.INT_MAP, FuelModel.TWO)
        method("get", ReceiverKind.INT_MAP, listOf(INT, INT), INT, BuiltinGroup.INT_MAP, FuelModel.TWO)
        method("put", ReceiverKind.INT_MAP, listOf(INT, INT), UNIT, BuiltinGroup.INT_MAP, FuelModel.TWO, mutates = true)
        method("containsKey", ReceiverKind.INT_MAP, listOf(INT), BOOL, BuiltinGroup.INT_MAP, FuelModel.TWO)
        property("size", ReceiverKind.INT_MAP, INT, BuiltinGroup.INT_MAP, FuelModel.TWO)

        // Helpers
        for (array in listOf(KiteType.IntArray, KiteType.LongArray, KiteType.BooleanArray)) {
            fn("swap", listOf(TypePattern.Exact(array), INT, INT), UNIT, BuiltinGroup.HELPERS, FuelModel.THREE, mutatedArgument = 0)
        }

        // Guards (require / check are statements: see Stmt.Guard)
        fn("require", listOf(BOOL), UNIT, BuiltinGroup.GUARDS, FuelModel.ONE)
        fn("check", listOf(BOOL), UNIT, BuiltinGroup.GUARDS, FuelModel.ONE)
        fn("error", listOf(STR), UNIT, BuiltinGroup.GUARDS, FuelModel.ONE, terminal = true)
    }

    private val byName: Map<String, List<Builtin>> = all.groupBy { it.name }

    fun named(name: String): List<Builtin> = byName[name].orEmpty()

    /** True for names callable without a receiver (`maxOf`, `IntArray`, `swap`, `error`, ...). */
    fun isGlobalFunction(name: String): Boolean = named(name).any { it.form == BuiltinForm.FUNCTION }

    /** True for methods that modify their receiver (`fill`, `sort`, `add`, `put`, ...). */
    fun isMutatingMethod(name: String): Boolean = named(name).any { it.form == BuiltinForm.METHOD && it.mutatesReceiver }

    /** The receiver kind of a type name used as a static receiver (`Int` in `Int.MAX_VALUE`), or null. */
    fun staticReceiver(typeName: String): ReceiverKind? = TYPE_RECEIVERS[typeName]

    /** The first entry named [name] of [form] that applies to [receiver] (or to [staticReceiver] when [receiver] is null). */
    fun find(name: String, form: BuiltinForm, receiver: KiteType?, staticReceiver: ReceiverKind = ReceiverKind.NONE): Builtin? = candidates(name, form, receiver, staticReceiver).firstOrNull()

    /** The result type of a property or constant [builtin] read from [receiver]. */
    fun resultType(builtin: Builtin, receiver: KiteType?): KiteType? = when (val r = builtin.result) {
        is TypePattern.Exact -> r.type
        TypePattern.Element -> receiver?.elementType()
        TypePattern.Receiver -> receiver
        TypePattern.IndexRange -> KiteType.Int
        else -> null
    }

    /**
     * Resolves a call of [name] in [form] on [receiver] (null for receiver-less calls) with argument types [args].
     * Returns null when no built-in of that name and form exists at all, so the caller can report an unknown name.
     */
    fun resolve(
        name: String,
        form: BuiltinForm,
        receiver: KiteType?,
        typeArg: KiteType?,
        args: List<KiteType>,
        expected: KiteType?,
    ): BuiltinMatch? {
        val sameName = named(name).filter { it.form == form }
        if (sameName.isEmpty()) return null
        val candidates = candidates(name, form, receiver, ReceiverKind.NONE)
        if (candidates.isEmpty()) {
            if (receiver is KiteType.ListOf && !receiver.mutable && sameName.any { it.receiver == ReceiverKind.MUTABLE_LIST }) {
                return BuiltinMatch.Error("Cannot call '$name' on read-only $receiver; declare it as ${receiver.copy(mutable = true)}")
            }
            return if (receiver == null) null else BuiltinMatch.Error("'$name' is not available on $receiver")
        }
        var firstError: BuiltinMatch.Error? = null
        for (builtin in candidates) {
            when (val match = match(builtin, receiver, typeArg, args, expected)) {
                is BuiltinMatch.Ok -> return match
                is BuiltinMatch.Error -> if (firstError == null) firstError = match
                null -> Unit
            }
        }
        if (firstError != null) return firstError
        val shown = args.joinToString(", ")
        if (KiteType.Int in args && KiteType.Long in args) {
            return BuiltinMatch.Error("Cannot mix Int and Long in '$name($shown)'; convert with .toLong() or .toInt()")
        }
        val expectedShapes = candidates.joinToString(" or ") { b ->
            val params = b.params.joinToString(", ") { describe(it, receiver) }
            "$name($params${if (b.vararg) ", ..." else ""})"
        }
        return BuiltinMatch.Error("No variant of '$name' accepts ($shown); expected $expectedShapes")
    }

    private fun candidates(name: String, form: BuiltinForm, receiver: KiteType?, staticReceiver: ReceiverKind): List<Builtin> = named(name).filter { b ->
        b.form == form && if (receiver == null) b.receiver == staticReceiver else b.receiver.accepts(receiver)
    }

    private fun match(builtin: Builtin, receiver: KiteType?, typeArg: KiteType?, args: List<KiteType>, expected: KiteType?): BuiltinMatch? {
        if (builtin.vararg) {
            if (builtin.params.size != 1) return null
        } else if (args.size != builtin.params.size) {
            return null
        }
        var typeVar: KiteType? = typeArg
        for ((i, arg) in args.withIndex()) {
            val pattern = if (builtin.vararg) builtin.params[0] else builtin.params[i]
            val wanted: KiteType = when (pattern) {
                is TypePattern.Exact -> pattern.type

                TypePattern.Element -> receiver?.elementType() ?: return null

                TypePattern.Receiver -> receiver ?: return null

                TypePattern.TypeVar -> {
                    val bound = typeVar
                    if (bound == null) {
                        typeVar = arg
                        arg
                    } else {
                        bound
                    }
                }

                else -> return null
            }
            if (!arg.isAssignableTo(wanted)) return null
        }
        val generic = builtin.result == TypePattern.TypeVar ||
            builtin.result == TypePattern.ListOfTypeVar ||
            builtin.result == TypePattern.MutableListOfTypeVar
        var element: KiteType? = null
        if (generic) {
            element = typeVar ?: (expected as? KiteType.ListOf)?.element
                ?: return BuiltinMatch.Error(
                    "Cannot infer the element type of ${builtin.name}(); write ${builtin.name}<Int>(...) or declare the variable's type",
                )
            if (!element.isListElement) {
                return BuiltinMatch.Error("List element type must be one of Int, Long, Boolean, String, Interval, Edge (found $element)")
            }
        }
        val type: KiteType = when (val r = builtin.result) {
            is TypePattern.Exact -> r.type
            TypePattern.Element -> receiver?.elementType() ?: return null
            TypePattern.Receiver -> receiver ?: return null
            TypePattern.TypeVar -> element ?: return null
            TypePattern.ListOfTypeVar -> KiteType.ListOf(element ?: return null, mutable = false)
            TypePattern.MutableListOfTypeVar -> KiteType.ListOf(element ?: return null, mutable = true)
            TypePattern.IndexRange -> KiteType.Int
        }
        return BuiltinMatch.Ok(builtin, type)
    }

    private fun describe(pattern: TypePattern, receiver: KiteType?): String = when (pattern) {
        is TypePattern.Exact -> pattern.type.toString()
        TypePattern.Element -> receiver?.elementType()?.toString() ?: "T"
        TypePattern.Receiver -> receiver?.toString() ?: "T"
        else -> "T"
    }
}

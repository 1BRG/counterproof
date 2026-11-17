package dev.counterproof.app.engine.kite.compile

import kotlinx.serialization.Serializable

/**
 * Opcodes of the lowered form `Chunk.code`. Every instruction is [WIDTH] ints: `opcode, a, b`.
 * Jump targets and function entries are code offsets (instruction index * [WIDTH]).
 */
object Op {
    const val WIDTH = 3

    const val CONST = 0 // a = constant index
    const val STR = 1 // a = string index
    const val LOAD = 2 // a = slot
    const val STORE = 3 // a = slot
    const val ARITH = 4 // a = ArithOp ordinal, b = 1 when wide (Long)
    const val CONV = 5 // a = 1 for toLong, 0 for toInt
    const val CMP = 6 // a = CmpKind ordinal, b = atom id or -1
    const val BATOM = 7 // a = atom id
    const val JUMP = 8 // a = target
    const val JUMP_TRUE = 9 // a = target; pops
    const val JUMP_FALSE = 10 // a = target; pops
    const val CALL = 11 // a = function index, b = argc
    const val BUILTIN = 12 // a = BuiltinId ordinal, b = argc
    const val HEAP = 13 // a = HeapOpKind ordinal
    const val STEP = 14 // a = site id
    const val RETURN = 15 // a = 1 when a value is returned
    const val TRAP = 16 // a = TrapKind ordinal, b = message string index or -1
    const val NOT = 17
    const val POP = 18
    const val DUP = 19
    const val GHOST_ENTER = 20 // a = code offset just after the matching GHOST_EXIT
    const val GHOST_EXIT = 21
}

/** Binary (and unary [NEG]) integer operations; `Boolean` `and` / `or` / `xor` use [AND] / [OR] / [XOR] on 0 and 1. */
@Serializable
enum class ArithOp(val symbol: String) { ADD("+"), SUB("-"), MUL("*"), DIV("/"), REM("%"), NEG("neg"), SHL("shl"), SHR("shr"), USHR("ushr"), AND("and"), OR("or"), XOR("xor") }

/**
 * Comparison kinds. The numeric kinds compare `Long` slots (Int, Long, Char, Boolean); `STR_*` compare two String
 * handles character by character; `REC_*` compare two Interval or Edge handles field by field.
 */
@Serializable
enum class CmpKind(val symbol: String) { EQ("=="), NE("!="), LT("<"), LE("<="), GT(">"), GE(">="), STR_EQ("str=="), STR_NE("str!="), REC_EQ("rec=="), REC_NE("rec!=") }

/** Indexing operations, each 1 fuel on top of the instruction. */
@Serializable
enum class HeapOpKind { ARRAY_GET, ARRAY_SET, STR_GET, LIST_GET, LIST_SET }

/**
 * Built-in operations. Arguments are pushed receiver first, then left to right. Unit-valued built-ins push nothing.
 * The `RANGE_LAST_*` entries are compiler intrinsics for `for` loops (0 extra fuel; they reject a non-positive step).
 */
@Serializable
enum class BuiltinId {
    MAX_INT,
    MAX_LONG,
    MIN_INT,
    MIN_LONG,
    ABS_INT,
    ABS_LONG,
    CODE,
    NEW_INT_ARRAY,
    NEW_LONG_ARRAY,
    NEW_BOOL_ARRAY,
    INT_ARRAY_OF,
    LONG_ARRAY_OF,
    BOOL_ARRAY_OF,
    SIZE,
    LAST_INDEX,
    COPY_OF,
    FILL,
    REVERSE,
    SUM_INT,
    SUM_LONG,
    SORT,
    SORTED_BY_START,
    SORTED_BY_END,
    STR_LENGTH,
    STR_SUBSTRING,
    STR_REVERSED,
    STR_CONCAT,
    NEW_LIST,
    LIST_OF,
    LIST_ADD,
    LIST_REMOVE_LAST,
    LIST_LAST,
    LIST_IS_EMPTY,
    LIST_IS_NOT_EMPTY,
    LIST_CLEAR,
    NEW_INTERVAL,
    INTERVAL_START,
    INTERVAL_END,
    NEW_EDGE,
    EDGE_U,
    EDGE_V,
    EDGE_W,
    GRAPH_N,
    GRAPH_M,
    GRAPH_DEGREE,
    GRAPH_NEIGHBOR,
    GRAPH_WEIGHT,
    GRAPH_EDGE,
    NEW_INT_MAP,
    MAP_GET,
    MAP_PUT,
    MAP_CONTAINS,
    MAP_SIZE,
    SWAP,
    REQUIRE,
    CHECK,
    ERROR,
    RANGE_LAST_UP,
    RANGE_LAST_UNTIL,
    RANGE_LAST_DOWN,
}

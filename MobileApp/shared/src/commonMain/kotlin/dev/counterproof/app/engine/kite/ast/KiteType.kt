package dev.counterproof.app.engine.kite.ast

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The static types of Kite (blueprint Section 3.1).
 *
 * Scalars, arrays and records are objects; lists are [ListOf]. [Unit] is only a function return type
 * (a `fun` without `: Type`, such as `fun contract(...)`).
 */
@Serializable
sealed interface KiteType {
    @Serializable
    @SerialName("Int")
    data object Int : KiteType

    @Serializable
    @SerialName("Long")
    data object Long : KiteType

    @Serializable
    @SerialName("Boolean")
    data object Boolean : KiteType

    @Serializable
    @SerialName("Char")
    data object Char : KiteType

    @Serializable
    @SerialName("String")
    data object String : KiteType

    @Serializable
    @SerialName("IntArray")
    data object IntArray : KiteType

    @Serializable
    @SerialName("LongArray")
    data object LongArray : KiteType

    @Serializable
    @SerialName("BooleanArray")
    data object BooleanArray : KiteType

    @Serializable
    @SerialName("Interval")
    data object Interval : KiteType

    @Serializable
    @SerialName("Edge")
    data object Edge : KiteType

    @Serializable
    @SerialName("Graph")
    data object Graph : KiteType

    @Serializable
    @SerialName("IntMap")
    data object IntMap : KiteType

    @Serializable
    @SerialName("Unit")
    data object Unit : KiteType

    /** `List<T>` (read-only) or `MutableList<T>`; [element] is one of [listElementTypes]. */
    @Serializable
    @SerialName("List")
    data class ListOf(val element: KiteType, val mutable: kotlin.Boolean = false) : KiteType {
        override fun toString(): kotlin.String = if (mutable) "MutableList<$element>" else "List<$element>"
    }

    companion object {
        /** The only element types allowed in `List<T>` and `MutableList<T>`. */
        val listElementTypes: kotlin.collections.List<KiteType> = listOf(Int, Long, Boolean, String, Interval, Edge)

        /** The non-generic type spelled [name] in source, or null. `Unit`, `List` and `MutableList` are not included. */
        fun named(name: kotlin.String): KiteType? = when (name) {
            "Int" -> Int
            "Long" -> Long
            "Boolean" -> Boolean
            "Char" -> Char
            "String" -> String
            "IntArray" -> IntArray
            "LongArray" -> LongArray
            "BooleanArray" -> BooleanArray
            "Interval" -> Interval
            "Edge" -> Edge
            "Graph" -> Graph
            "IntMap" -> IntMap
            else -> null
        }
    }
}

/** True when this type may be the `T` of `List<T>` / `MutableList<T>`. */
val KiteType.isListElement: Boolean get() = this in KiteType.listElementTypes

/** True for `Int` and `Long`. */
val KiteType.isIntegral: Boolean get() = this == KiteType.Int || this == KiteType.Long

/** The element type produced by indexing or iterating this type, or null when it is not indexable. */
fun KiteType.elementType(): KiteType? = when (this) {
    KiteType.IntArray -> KiteType.Int
    KiteType.LongArray -> KiteType.Long
    KiteType.BooleanArray -> KiteType.Boolean
    KiteType.String -> KiteType.Char
    is KiteType.ListOf -> element
    else -> null
}

/** Exact match, plus the one subtyping rule of Kite: `MutableList<T>` may be used where `List<T>` is expected. */
fun KiteType.isAssignableTo(target: KiteType): Boolean = this == target ||
    (this is KiteType.ListOf && target is KiteType.ListOf && element == target.element && !target.mutable)

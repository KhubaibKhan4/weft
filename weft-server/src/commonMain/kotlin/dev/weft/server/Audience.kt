package dev.weft.server

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Who a version is for, by what your server knows about a person, such as their country or plan. All [rules] have to fit. Someone about
 * whom a fact is not known is never part of an audience that asks for it.
 */
@Serializable
public data class Audience(val rules: List<Rule>) {
    public constructor(vararg rules: Rule) : this(rules.toList())

    init { require(rules.isNotEmpty()) { "An audience needs a rule. Leave it out to reach everyone" } }

    public fun matches(facts: Map<String, String>): Boolean = rules.all { it.matches(facts) }
    /** For people, as in `country is PK or IN, app_version is at least 2.4`. */
    override fun toString(): String = rules.joinToString()
}

/** Compares one fact with [values]. Upper and lower case are the same. */
@Serializable
public data class Rule(val fact: String, val compare: Compare, val values: List<String>) {
    public constructor(fact: String, compare: Compare, vararg values: String) : this(fact, compare, values.toList())

    init {
        require(fact.isNotBlank() && values.isNotEmpty() && values.none { it.isBlank() }) { "A rule needs a fact and something to compare it with" }
        if (compare == Compare.AtLeast || compare == Compare.Below) require(values.size == 1 && number(values[0]) != null) { "'$fact' has to be compared with one number or version, such as 18 or 2.4.1" }
    }

    public fun matches(facts: Map<String, String>): Boolean {
        val known = facts[fact]?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return when (compare) {
            Compare.Is -> values.any { it.trim().equals(known, ignoreCase = true) }
            Compare.IsNot -> values.none { it.trim().equals(known, ignoreCase = true) }
            Compare.AtLeast -> number(known)?.let { order(it, number(values[0])!!) >= 0 } == true
            Compare.Below -> number(known)?.let { order(it, number(values[0])!!) < 0 } == true
        }
    }
    override fun toString(): String = "$fact ${compare.words} ${values.joinToString(" or ")}"

    public companion object {
        /** `2.10` is a later version than `2.9`, so the parts count one by one. `2.4.1-beta` counts as `2.4.1`. */
        private fun number(text: String): List<Long>? = text.trim().substringBefore('-').substringBefore('+').split('.').map { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: return null }
        private fun order(a: List<Long>, b: List<Long>): Int = (0 until maxOf(a.size, b.size)).firstNotNullOfOrNull { i -> (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 }).takeIf { it != 0 } } ?: 0
    }
}

@Serializable
public enum class Compare(internal val words: String) {
    /** One of the values. */
    @SerialName("is") Is("is"),
    /** None of the values. */
    @SerialName("isNot") IsNot("is not"),
    /** A number or a version, such as `2.4.1`. */
    @SerialName("atLeast") AtLeast("is at least"),
    @SerialName("below") Below("is below"),
}

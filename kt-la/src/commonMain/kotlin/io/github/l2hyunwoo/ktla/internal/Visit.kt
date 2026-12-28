package io.github.l2hyunwoo.ktla.internal

private val none = BooleanArray(0)

/** A state and the first way that the search found to it. */
internal class Visit<S>(val state: S, text: String, val parent: Visit<S>?, val action: String?) {
    /** What the state prints when it is found. Cleared after the visit, because the text of every state takes a lot of memory. */
    var text: String? = text

    val textHash: Long = textHash(text)
    val depth: Int = if (parent == null) 0 else parent.depth + 1
    var steps: List<Step> = emptyList()
    var after: BooleanArray = none
    var reached: BooleanArray = none
}

// String.hashCode is the same for "[Aa, BB]" and "[BB, Aa]".
internal fun textHash(text: String): Long = text.fold(0L) { hash, char -> hash * 1_000_003 + char.code }

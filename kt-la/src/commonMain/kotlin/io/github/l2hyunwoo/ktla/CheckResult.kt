package io.github.l2hyunwoo.ktla

public class Checked internal constructor(
    public val states: Int,
    public val transitions: Int,
    public val depth: Int,
    private val comparedEveryOrder: Boolean,
) {
    override fun toString(): String = "PASSED: all $states states, $transitions transitions, depth $depth" +
        if (comparedEveryOrder) "" else ". Equal states had too many orders to compare them all, so make sure that no condition or action reads the order of a Set or Map"
}

public class SpecError internal constructor(message: String) : AssertionError(message)

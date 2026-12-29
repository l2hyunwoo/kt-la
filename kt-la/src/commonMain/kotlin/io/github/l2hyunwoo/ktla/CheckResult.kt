// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

/** What a passing check covered. Print it: it says so if the check could not compare everything. */
public class CheckResult internal constructor(
    /** The number of different states. */
    public val states: Int,
    /** The number of possible actions, added up over all states. */
    public val transitions: Int,
    /** The number of actions on the way to the state that is hardest to reach. */
    public val depth: Int,
    private val comparedEveryOrder: Boolean,
) {
    override fun toString(): String = "PASSED: all $states states, $transitions transitions, depth $depth" +
        if (comparedEveryOrder) "" else ". Equal states had too many orders to compare them all, so make sure that no condition or action reads the order of a Set or Map"
}

/** Lists every problem that a check found. The first line of each problem is its code, such as `RULE_BROKEN`. */
public class SpecError internal constructor(message: String) : AssertionError(message)

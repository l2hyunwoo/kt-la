// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.SpecError

internal enum class Code(val nextStep: String) {
    RULE_BROKEN("Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone."),
    STUCK("Ask the user whether the flow may end here. If yes, add it to mayStop { }. If not, an action is missing."),
    NOT_REACHED("Show the user which actions should lead there. An action is missing or its `enabled` is too strict."),
    NEVER_HAPPENS("Fix `enabled`, or remove the action."),
    MAY_NEVER_END("Ask the user which actions are certain to happen and mark only those guaranteed. Otherwise add the missing action."),
    NOT_REPEATABLE("Use immutable data classes for the state. Remove time, randomness, outside variables and the order of a Set or Map from the spec."),
    THREW("Fix the action or rule so it handles this state."),
    INCOMPLETE("Nothing is proven. Bound counters and lists in the state. Do not treat this as a pass."),
    BAD_SPEC("Correct the part of the spec or of checkCode that is named above."),
    CODE_DIFFERS("Show the order to the user. Fix the code, or ask the user whether the spec is wrong. Do not change the spec alone."),
}

/** Collects problems, so that one failure shows all of them. */
internal class Report {
    private val problems = mutableListOf<String>()
    var checkedStates = 0

    fun add(code: Code, details: String) {
        problems += problem(code, details)
    }

    /** Fails at once for a problem that makes the rest of the search worthless, and puts it first. */
    fun stop(code: Code, details: String, hint: String = ""): Nothing {
        problems.add(0, problem(code, details) + hint)
        fail()
    }

    fun failIfAny() {
        if (problems.isNotEmpty()) fail()
    }

    /** Runs a condition or an action of the spec. */
    fun <T> call(at: Visit<*>, name: String, block: () -> T): T = try {
        block()
    } catch (error: Throwable) {
        stop(Code.THREW, "in: $name\nerror: $error\n${at.order()}")
    }

    private fun problem(code: Code, details: String) = "$code\n$details\ndo: ${code.nextStep}"

    private fun fail(): Nothing = throw SpecError(problems.joinToString("\n\n", postfix = "\n\nstates: $checkedStates"))
}

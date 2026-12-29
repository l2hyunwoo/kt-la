// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal fun <S : Any> problems(maxStates: Int = 1_000, initial: S, build: SpecBuilder<S>.() -> Unit): List<String> {
    val blocks = assertFailsWith<SpecError> { spec(initial, build = build).check(maxStates) }.message!!.split("\n\n")
    assertTrue(blocks.last().startsWith("states: "))
    return blocks.dropLast(1).onEach { assertTrue("\ndo: " in it, it) }
}

internal fun <S : Any> problem(maxStates: Int = 1_000, initial: S, build: SpecBuilder<S>.() -> Unit): List<String> = problems(maxStates, initial, build).single().substringBefore("\ndo: ").lines()

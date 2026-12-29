// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.plus

import io.github.l2hyunwoo.ktla.SpecError
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private data class Job(val owner: String, val pages: Int)
private data class Queue(val waiting: List<Job>, val users: Map<String, String>, val printed: Set<Job>)

private class PrintQueue(users: List<String>, private val cancelsNewest: Boolean = false, private val cancelsLate: Boolean = false) {
    private val waiting = ArrayDeque<Job>()
    private val users = users.associateWithTo(linkedMapOf()) { "idle" }
    private val printed = mutableSetOf<Job>()

    fun send(user: String, pages: Int) {
        waiting += Job(user, pages)
        users[user] = "waits"
    }

    fun print() {
        val job = waiting.removeFirst()
        printed += job
        users[job.owner] = "done"
    }

    fun cancel(user: String) {
        if (users[user] == "done" && !cancelsLate) return
        if (cancelsNewest) waiting.removeLastOrNull() else waiting.removeAll { it.owner == user }
        users[user] = "idle"
    }

    fun state() = Queue(waiting.toList(), users.toMap(), printed.toSet())
}

class PrintQueueTest {
    @Suppress("UNCHECKED_CAST")
    private val graph = Graphs("Queue").read { state ->
        fun job(value: Any) = (value as Map<String, Any>).let { Job("${it["owner"]}", it["pages"] as Int) }
        Queue(
            waiting = (state["waiting"] as List<Any>).map(::job),
            users = (state["user"] as Map<Any, String>).mapKeys { "${it.key}" },
            printed = (state["printed"] as Set<Any>).map(::job).toSet(),
        )
    }

    private suspend fun check(create: () -> PrintQueue) = graph.spec.checkCode(create = { create() }, observe = { it.state() }) {
        for (action in graph.actions) {
            on(action.label) { queue ->
                when (action.name) {
                    "Send" -> queue.send((action.arguments[0] as TlcModelValue).name, action.arguments[1] as Int)
                    "Cancel", "CancelLate" -> queue.cancel((action.arguments[0] as TlcModelValue).name)
                    "PrintOldest" -> queue.print()
                    else -> error("There is no code for $action")
                }
            }
        }
    }

    private val users = listOf("ann", "bob")

    @Test
    fun passesCodeThatFollowsTheSpec() = runTest {
        assertEquals("29 states, 88 transitions", graph.toString())
        assertEquals("PASSED: all 29 states, 88 transitions, depth 4", check { PrintQueue(users) }.toString())
    }

    @Test
    fun findsACancelledJobOfAnotherUser() = runTest {
        val message = assertFailsWith<SpecError> { check { PrintQueue(users, cancelsNewest = true) } }.message!!
        assertContains(message, "  3. Cancel(ann)")
        assertContains(message, "code: Queue(waiting=[Job(owner=ann")
    }

    @Test
    fun findsALateCancelThatChangesSomething() = runTest {
        val message = assertFailsWith<SpecError> { check { PrintQueue(users, cancelsLate = true) } }.message!!
        assertContains(message, "  3. CancelLate(")
    }
}

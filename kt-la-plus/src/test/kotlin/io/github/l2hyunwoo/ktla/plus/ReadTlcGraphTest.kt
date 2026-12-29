// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.plus

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReadTlcGraphTest {
    private fun refusal(graphs: Graphs, toState: (Map<String, Any>) -> Any = { it }) = assertFailsWith<IllegalArgumentException> { graphs.read(toState = toState) }.message!!

    @Test
    fun readsEveryKindOfValue() {
        val m = TlcModelValue("m")
        val graph = Graphs("Values").read { it }
        assertEquals(listOf<Any>(listOf(1, "a, (b)"), m), graph.actions.single().arguments)
        assertEquals("Set", graph.actions.single().name)
        var initial: Map<String, Any>? = null
        Graphs("Values").read { state -> state.also { if (it["flag"] == true) initial = it } }
        assertEquals(
            mapOf(
                "int" to -3,
                "text" to "a\nb\t\"c\" \\ ] -> [ 한글 <<",
                "record" to mapOf("x_1" to setOf(1, 2), "y" to mapOf("z" to "}")),
                "set" to setOf(listOf(1, "x"), listOf(2, "y")),
                "seq" to listOf(emptyList<Any>(), emptySet<Any>(), listOf(1)),
                "fun" to mapOf(m to 1, -1 to 2),
                "empty" to emptyList<Any>(),
                "flag" to true,
                "model" to m,
            ),
            initial,
        )
    }

    @Test
    fun readsASpecWithOneVariable() {
        val graph = Graphs("Small").read { it.getValue("at") as Int }
        assertEquals("10 states, 9 transitions", graph.toString())
        assertEquals("PASSED: all 10 states, 9 transitions, depth 9", graph.spec.check().toString())
    }

    @Test
    fun saysWhatAConstraintLeftOut() {
        val graph = Graphs("SmallNear", "Small").read { it }
        assertEquals("4 states, 3 transitions. A CONSTRAINT left out 1 more transitions, and they are not checked", graph.toString())
    }

    @Test
    fun refusesMissingTransitionsEvenWithAConstraint() {
        val cut = Files.createTempFile("cut", ".dot").toFile()
        try {
            val lines = File(recorded, "SmallNear.dot").readLines()
            cut.writeText(lines.filterNot { " -> " in it }.joinToString("\n"))
            val error = assertFailsWith<IllegalArgumentException> {
                readTlcGraph(cut, File(recorded, "SmallNear.log"), File("src/test/tlc/SmallNear.cfg")) { it }
            }
            assertContains(error.message!!, "Only 1 of 4 states are reachable")
        } finally {
            cut.delete()
        }
    }

    @Test
    fun refusesARunThatStoppedEarly() {
        assertContains(refusal(Graphs("QueueStopped", "Queue")), "TLC did not finish without an error")
    }

    @Test
    fun refusesSymmetryViewAndAlias() {
        assertContains(refusal(Graphs("QueueSymmetry", "Queue")), "Remove SYMMETRY from")
        assertContains(refusal(Graphs("QueueView", "Queue")), "Remove VIEW from")
        assertContains(refusal(Graphs("SmallAlias", "Small")), "Remove ALIAS from")
    }

    @Test
    fun refusesAnAliasThatTheConfigDoesNotShow() {
        val error = assertFailsWith<IllegalArgumentException> { Graphs("SmallAlias", "Small").read(File("src/test/tlc/Small.cfg")) { it } }
        assertContains(error.message!!, "Do not use ALIAS")
    }

    @Test
    fun refusesOldTlc() {
        assertContains(refusal(Graphs("QueueOldTlc", config = "Queue")), "TLC 2.19 does not write the arguments of actions")
    }

    @Test
    fun refusesAnActionWithSeveralResults() {
        assertContains(refusal(Graphs("SmallJump", "Small")), "'Jump' leads to several states from {at=0}")
    }

    @Test
    fun refusesSeveralInitialStates() {
        assertContains(refusal(Graphs("SmallTwo", "Small")), "has 2 initial states")
    }

    @Test
    fun refusesOtherDumpOptions() {
        assertContains(refusal(Graphs("SmallNoLabels", "Small", "Small", "dot")), "The transitions have no names")
        assertContains(refusal(Graphs("QueueStrict", "Queue", "Queue", "dot,actionlabels,strict")), "without other options")
        assertContains(refusal(Graphs("SmallNearConstrained", "Small", "SmallNear", "dot,actionlabels,constrained")), "without other options")
    }

    @Test
    fun refusesFilesOfDifferentRuns() {
        val error = assertFailsWith<IllegalArgumentException> {
            readTlcGraph(File(recorded, "Small.dot"), File(recorded, "SmallNear.log"), File("src/test/tlc/Small.cfg")) { it }
        }
        assertContains(error.message!!, "Use the files of one run")
    }

    @Test
    fun refusesAGraphThatIsCut() {
        val lines = File(recorded, "Queue.dot").readLines()
        val cut = Files.createTempFile("cut", ".dot").toFile()
        for (missing in lines.indices.filter { "->" in lines[it] && "label" in lines[it] }.take(5) + lines.indices.filter { "tooltip" in lines[it] }.take(3)) {
            cut.writeText(lines.filterIndexed { i, _ -> i != missing }.joinToString("\n"))
            assertFailsWith<IllegalArgumentException> { readTlcGraph(cut, File(recorded, "Queue.log"), File("src/test/tlc/Queue.cfg")) { it } }
        }
        cut.delete()
    }

    @Test
    fun refusesStatesThatBecomeEqual() {
        assertContains(refusal(Graphs("Queue")) { it.getValue("waiting") }, "toState gives the same state for")
    }

    private fun <T> withFile(text: String, use: (File) -> T): T {
        val file = Files.createTempFile("tlc", ".txt").toFile()
        try {
            file.writeText(text)
            return use(file)
        } finally {
            file.delete()
        }
    }

    @Test
    fun recognizesConfigKeywordsAfterPunctuation() {
        for (word in listOf("VIEW", "SYMMETRY", "ALIAS")) {
            withFile("CONSTANT Users = {ann, bob}$word Owners") { file ->
                val error = assertFailsWith<IllegalArgumentException> { Graphs("QueueView", "Queue").read(file) { it } }
                assertContains(error.message!!, "Remove $word")
            }
        }
        withFile("CONSTANT Users = {ann, bob}CONSTRAINT Near") { file ->
            assertEquals(true, TlcConfig(file).hasConstraint)
        }
        withFile("CONSTANT Users = {VIEW2, PREVIEW, MY_ALIAS, SYMMETRY_X, CONSTRAINT2}") { file ->
            assertEquals(false, TlcConfig(file).hasConstraint)
        }
    }

    @Test
    fun findsWordsOnlyOutsideOfComments() {
        for (config in listOf(
            "(* SYMMETRY\nVIEW *) SPECIFICATION Spec \\* ALIAS\n",
            "SPECIFICATION Spec (* a (* b *) SYMMETRY S *)",
            "CONSTANT C = \"VIEW SYMMETRY \\\" ALIAS\"",
        )) {
            withFile(config) { assertEquals(10, Graphs("Small").read(it) { state -> state }.spec.check().states) }
        }
        for (config in listOf(
            "\\* see (* this\nSYMMETRY S\n\\* end *)",
            "(* a (* b *) \\* *) SYMMETRY S",
            "CONSTANT C = \"(*\"\nSYMMETRY S",
            "SPECIFICATION Spec\r\nSYMMETRY\r\nS",
            "SYMMETRY(* why *)S",
            "\\* old Mac\rSYMMETRY S",
        )) {
            withFile(config) { file ->
                assertContains(assertFailsWith<IllegalArgumentException>(config) { Graphs("Small").read(file) { it } }.message!!, "Remove SYMMETRY")
            }
        }
    }

    private val recorded = File("src/test/tlc/recorded")

    private fun refusalOf(output: String = File(recorded, "Small.log").readText(), dot: String = File(recorded, "Small.dot").readText()) = withFile(output) { log -> withFile(dot) { assertFailsWith<IllegalArgumentException> { readTlcGraph(it, log, File("src/test/tlc/Small.cfg")) { state -> state } } } }.message!!

    @Test
    fun refusesARunThatWentOnAfterAnError() {
        val message = refusal(Graphs("QueueContinued", "Queue", "QueueStopped", options = listOf("-continue")))
        assertContains(message, "Error: Invariant FirstWaits is violated.")
    }

    @Test
    fun refusesTheOutputOfToolMode() {
        assertContains(refusal(Graphs("QueueTool", "Queue", "QueueStopped", options = listOf("-continue", "-tool"))), "Run TLC without -tool")
    }

    @Test
    fun hasNoArgumentsIfTheyComeFromAVariable() {
        val action = Graphs("Argument").read { it }.actions.single()
        assertEquals("Send" to emptyList<Any>(), action.name to action.arguments)
    }

    @Test
    fun refusesBuildsBeforeActionsHadArguments() {
        val log = File(recorded, "Small.log").readText()
        assertContains(refusalOf(output = log.replace(Regex("TLC2 Version \\S+"), "TLC2 Version 2025.02.20.120000")), "does not write the arguments")
        assertContains(refusalOf(output = "hello"), "is not the output of TLC")
    }

    @Test
    fun refusesStatesWithOtherVariables() {
        assertContains(refusalOf(dot = File(recorded, "Small.dot").readText().replace("at = 3", "to = 3")), "do not all have the same variables")
    }
}

// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.SpecError
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Keeps the code and the output in the readmes and in the skill the same as the real ones in this folder. */
class DocsTest {
    private val readmes = listOf("README.md", "README.ko.md").associateWith { File("../$it").readText() }
    private val skill = File("../skills/kt-la/SKILL.md").readText()

    private fun blocks(text: String, language: String) = Regex("```$language\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] }.toList()

    /** Without the indentation and the imports, which differ between a document and a source file. */
    private fun codeLines(code: String) = code.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("import ") }

    private fun assertFrom(sources: List<String>, blocks: List<String>, document: String) {
        assertEquals(sources.size, blocks.size, document)
        sources.zip(blocks).forEach { (source, block) ->
            val lines = codeLines(block)
            val file = codeLines(File("src/jvmTest/kotlin/io/github/l2hyunwoo/ktla/docs/$source.kt").readText())
            assertTrue(file.windowed(lines.size).any { it == lines }, "$document shows this, but $source.kt does not:\n$block")
        }
    }

    private fun outputOf(run: () -> Unit): String {
        val out = ByteArrayOutputStream()
        val console = System.out
        System.setOut(PrintStream(out, true, "UTF-8"))
        try {
            run()
        } catch (error: SpecError) {
            println(error.message)
        } finally {
            System.setOut(console)
        }
        return out.toString("UTF-8")
    }

    @Test
    fun readmeShowsRealCode() {
        val sources = listOf("SearchSpecBefore", "SearchSpecAfter", "SearchCodeBefore", "SearchCodeBefore", "SearchCodeAfter", "PaySpecBefore", "PaySpecAfter", "RetrySpec")
        for ((name, text) in readmes) assertFrom(sources, blocks(text, "kotlin").filterNot { "implementation(" in it }, name)
    }

    @Test
    fun readmeShowsRealOutput() {
        val outputs = listOf(
            outputOf { object : SearchSpecBefore() {}.searchRulesHold() },
            outputOf { object : SearchSpecAfter() {}.searchRulesHold() },
            outputOf { object : SearchCodeBefore() {}.codeFollowsSpec() },
            outputOf { object : SearchCodeAfter() {}.codeFollowsSpec() },
            outputOf { object : PaySpecBefore() {}.payRulesHold() },
            outputOf { object : PaySpecAfter() {}.payRulesHold() },
        )
        for ((name, text) in readmes) assertEquals(outputs, blocks(text, "text"), name)
    }

    private val guide = File("../docs/real-code.md").readText()

    /** Without the code that needs Android. */
    private fun guideBlocks() = blocks(guide, "kotlin").filterNot { block -> listOf("ActivityScenario", "targetProjectPath", "pidof").any { it in block } }

    @Test
    fun guideShowsRealCode() {
        assertFrom(List(3) { "LoginCodeExample" } + List(3) { "NoteFilesExample" } + List(2) { "TaskDatabaseExample" }, guideBlocks(), "real-code.md")
    }

    @Test
    fun guideShowsRealOutput() {
        val outputs = listOf(
            outputOf { object : LoginCodeExample() {}.codeFollowsSpec() },
            outputOf { object : NoteFilesExample() {}.codeFollowsSpec() },
            outputOf { object : TaskDatabaseExample() {}.codeFollowsSpec() },
        )
        assertEquals(outputs, blocks(guide, "text"))
    }

    @Test
    fun retryOfTheReadmeEnds() {
        assertEquals(10, RetrySpec.retrySpec.check().states)
    }

    @Test
    fun skillShowsRealCode() {
        assertFrom(listOf("OrderSpec", "OrderSpec"), blocks(skill, "kotlin"), "SKILL.md")
    }

    @Test
    fun exampleOfTheSkillFindsARefundAfterShipping() {
        val output = outputOf { object : OrderSpec() {}.orderRulesHold() }
        assertTrue(output.startsWith("RULE_BROKEN\nrule: a refunded order is not shipped\n"), output)
    }
}

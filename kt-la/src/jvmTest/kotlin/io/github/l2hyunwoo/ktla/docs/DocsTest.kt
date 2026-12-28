package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.SpecError
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Keeps the code and the output in the readme and in the skill the same as the real ones in this folder. */
class DocsTest {
    private val readme = File("../README.md").readText()
    private val skill = File("../skills/kt-la/SKILL.md").readText()
    private val sources = File("src/jvmTest/kotlin/io/github/l2hyunwoo/ktla/docs").listFiles()!!.map { codeLines(it.readText()) }

    private fun blocks(text: String, language: String) =
        Regex("```$language\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] }.toList()

    /** Without the indentation and the imports, which differ between a document and a source file. */
    private fun codeLines(code: String) = code.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("import ") }

    private fun assertInSources(blocks: List<String>) = blocks.forEach { block ->
        val lines = codeLines(block)
        assertTrue(sources.any { source -> source.windowed(lines.size).any { it == lines } }, "Not in the sources:\n$block")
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
        val code = blocks(readme, "kotlin").filterNot { "implementation(" in it }
        assertEquals(6, code.size)
        assertInSources(code)
    }

    @Test
    fun readmeShowsRealOutput() {
        val outputs = listOf(
            outputOf { object : SearchSpecBefore() {}.searchRulesHold() },
            outputOf { object : SearchSpecAfter() {}.searchRulesHold() },
            outputOf { object : SearchCodeBefore() {}.codeFollowsSpec() },
            outputOf { object : SearchCodeAfter() {}.codeFollowsSpec() },
        )
        assertEquals(outputs, blocks(readme, "text"))
    }

    @Test
    fun retryOfTheReadmeEnds() {
        assertEquals(10, RetrySpec.retrySpec.check().states)
    }

    @Test
    fun skillShowsRealCode() {
        val code = blocks(skill, "kotlin")
        assertEquals(2, code.size)
        assertInSources(code)
    }

    @Test
    fun exampleOfTheSkillFindsARefundAfterShipping() {
        val output = outputOf { object : OrderSpec() {}.orderRulesHold() }
        assertTrue(output.startsWith("RULE_BROKEN\nrule: a refunded order is not shipped\n"), output)
    }
}

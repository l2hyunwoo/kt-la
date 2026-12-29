// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.plus

import java.io.File

/** What TLC printed about a run that finished without an error. */
internal class TlcRun(output: File) {
    val states: Int
    val transitions: Int

    init {
        val text = output.readText()
        val version = Regex("""TLC2 Version (\S+)""").find(text)?.groupValues?.get(1)
        requireNotNull(version) { "$output is not the output of TLC" }
        // Builds are named after their date since 1.8.0. The arguments of actions are in the graph since the end of February 2025.
        require(version.matches(Regex("""\d{4}\..*""")) && version >= "2025.03") {
            "TLC $version does not write the arguments of actions. Use TLC 1.8.0 from March 2025 or later."
        }
        require("@!@!@STARTMSG" !in text) { "$output has the format of -tool, which hides errors from this check. Run TLC without -tool." }
        // With -continue TLC goes on after an error, and still says at the end that it found none.
        val error = text.lineSequence().firstOrNull { it.startsWith("Error: ") }
        require(error == null && "Model checking completed. No error has been found." in text) {
            "TLC did not finish without an error, so this graph cannot be used. Read $output. If the spec may stop, run TLC with -deadlock.\n${error.orEmpty()}"
        }
        val total = Regex("""(\d+) states generated, (\d+) distinct states found, 0 states left on queue\.""").findAll(text).lastOrNull()
        val initial = Regex("""Finished computing initial states: (\d+) (?:distinct )?states? generated""").find(text)
        require(total != null && initial != null) { "Cannot find the number of states in $output" }
        states = total.groupValues[2].toInt()
        transitions = total.groupValues[1].toInt() - initial.groupValues[1].toInt()
    }
}

internal class TlcConfig(file: File) {
    private val words = Regex("[A-Za-z0-9_]+").findAll(withoutComments(file.readText())).map { it.value }.toSet()
    val hasConstraint = words.any { it in setOf("CONSTRAINT", "CONSTRAINTS", "ACTION_CONSTRAINT", "ACTION_CONSTRAINTS") }

    init {
        for (word in listOf("SYMMETRY", "VIEW", "ALIAS")) {
            require(word !in words) { "Remove $word from $file and run TLC again. With it the graph has states or transitions that the spec does not have." }
        }
    }

    private companion object {
        /** Like TLC reads it: block comments nest, and neither kind of comment starts inside of the other or of a string. */
        fun withoutComments(text: String) = buildString {
            var depth = 0
            var at = 0
            while (at < text.length) {
                when {
                    text.startsWith("(*", at) -> { depth++; at += 2; append(' ') }

                    depth > 0 && text.startsWith("*)", at) -> { depth--; at += 2 }

                    depth > 0 -> at++

                    text.startsWith("\\*", at) -> while (at < text.length && text[at] !in "\r\n") at++

                    text[at] == '"' -> {
                        at++
                        while (at < text.length && text[at] != '"') at += if (text[at] == '\\') 2 else 1
                        at++
                        append(' ')
                    }

                    else -> append(text[at++])
                }
            }
        }
    }
}

internal class Edge(val from: String, val to: String, val label: String)

/** The graph that `-dump dot,actionlabels` writes: one line for each state, and one for each transition. */
internal class DotGraph(file: File) {
    val states = LinkedHashMap<String, Map<String, Any>>()
    val initial = mutableListOf<String>()
    val edges = mutableListOf<Edge>()

    init {
        file.forEachLine { line ->
            if (line.firstOrNull()?.let { it == '-' || it.isDigit() } == true) {
                requireNotNull(readState(line) ?: readEdge(line)) { "Cannot read this line of $file. Use -dump dot,actionlabels without other options.\n$line" }
            }
        }
        val names = states.values.firstOrNull()?.keys
        require(names != null) { "$file has no states" }
        require(states.values.all { it.keys == names }) { "The states in $file do not all have the same variables. Do not use -difftrace." }
    }

    private fun readState(line: String): Unit? {
        val (id, label, tooltip) = state.matchEntire(line)?.destructured ?: return null
        require(tooltip.isEmpty() || tooltip == label) { "TLC wrote something else than the variables of a state. Do not use ALIAS or -difftrace.\n$line" }
        if (tooltip.isEmpty()) initial += id
        states[id] = TlaValues(unescape(label)).state()
        return Unit
    }

    private fun readEdge(line: String): Unit? {
        val (from, to, label) = edge.matchEntire(line)?.destructured ?: return null
        require(label.isNotEmpty()) { "The transitions have no names. Use -dump dot,actionlabels." }
        edges += Edge(from, to, unescape(label))
        return Unit
    }

    private companion object {
        const val TEXT = """((?:[^"\\]|\\.)*+)"""
        val state = Regex("""(-?\d+) \[label="$TEXT"(?:,tooltip="$TEXT"];|,style = filled])""")
        val edge = Regex("""(-?\d+) -> (-?\d+) \[label="$TEXT",color="[^"]*",fontcolor="[^"]*"];""")

        fun unescape(text: String) = buildString {
            var at = 0
            while (at < text.length) {
                if (text[at] != '\\') append(text[at]) else append(if (text[++at] == 'n') '\n' else text[at])
                at++
            }
        }
    }
}

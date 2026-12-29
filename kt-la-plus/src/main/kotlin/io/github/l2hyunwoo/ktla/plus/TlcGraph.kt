// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.plus

import io.github.l2hyunwoo.ktla.Spec
import io.github.l2hyunwoo.ktla.spec
import java.io.File

/**
 * Reads the state graph that TLC wrote for a TLA+ spec, so that `graph.spec.checkCode` checks Kotlin code against that spec.
 *
 * Make the files with TLC 1.8.0 from March 2025 or later:
 * `java -Dfile.encoding=UTF-8 -cp tla2tools.jar tlc2.TLC -deadlock -dump dot,actionlabels Queue -config Queue.cfg Queue.tla > Queue.log`
 *
 * [dot] is the graph, [output] is what TLC printed, and [config] is the configuration file of that run. The graph alone does not
 * show that TLC stopped early, or that `SYMMETRY` or `VIEW` changed it. Wrong code could pass then, so such a run is refused with
 * an [IllegalArgumentException]. Give the files of the same run: a wrong [config] cannot be detected.
 *
 * [toState] makes your state from the TLA+ variables. It gets each value as:
 *
 * | TLA+ | Kotlin |
 * |---|---|
 * | number, string, boolean | `Int`, `String`, `Boolean` |
 * | set, sequence | `Set`, `List` |
 * | record | `Map<String, Any>` |
 * | function | `Map<Any, Any>`, or a `List` if its domain is `1..n` or empty, because that is the same value in TLA+ |
 * | model value | [TlcModelValue] |
 *
 * Two different TLA+ states must not give the same state.
 */
public fun <S : Any> readTlcGraph(dot: File, output: File, config: File, toState: (Map<String, Any>) -> S): TlcGraph<S> {
    val settings = TlcConfig(config)
    val run = TlcRun(output)
    val graph = DotGraph(dot)
    val left = run.transitions - graph.edges.size
    require(graph.states.size == run.states && (left == 0 || (left > 0 && settings.hasConstraint))) {
        "$dot has ${graph.states.size} states and ${graph.edges.size} transitions, but $output says ${run.states} and ${run.transitions}. " +
            "Use the files of one run, and -dump dot,actionlabels without other options."
    }
    return TlcGraph.of(graph, leftOut = left, toState)
}

/** A state graph from TLC. Print it to see its size and what a `CONSTRAINT` left out. */
public class TlcGraph<S : Any> private constructor(
    /** Has the initial state and the actions of the graph. TLC checked its rules, so it has none. */
    public val spec: Spec<S>,
    /** Every action that happens in the graph. `checkCode` needs one `on` for each [TlcAction.label]. */
    public val actions: List<TlcAction>,
    private val summary: String,
) {
    override fun toString(): String = summary

    internal companion object {
        fun <S : Any> of(graph: DotGraph, leftOut: Int, toState: (Map<String, Any>) -> S): TlcGraph<S> {
            val states = graph.states.mapValues { toState(it.value) }
            val same = states.entries.groupBy({ it.value }, { it.key }).values.firstOrNull { it.size > 1 }
            require(same == null) { "toState gives the same state for ${same!!.take(2).joinToString(" and ") { "${graph.states[it]}" }}. Keep a value that differs." }
            require(graph.initial.size == 1) { "The spec has ${graph.initial.size} initial states, but checkCode needs one. Choose one in Init." }

            val steps = HashMap<S, MutableMap<String, S>>()
            for (edge in graph.edges) {
                val from = states.getValue(edge.from)
                val to = states.getValue(edge.to)
                val before = steps.getOrPut(from) { hashMapOf() }.put(edge.label, to)
                require(before == null || before == to) {
                    "'${edge.label}' leads to several states from $from, so the code cannot know which one to take. " +
                        "In the TLA+ spec, give each choice an action or an argument of its own, such as \\E u \\in Users : Send(u)."
                }
            }
            val initial = states.getValue(graph.initial.single())
            val reached = hashSetOf(initial)
            val pending = ArrayDeque<S>()
            pending.add(initial)
            while (pending.isNotEmpty()) {
                for (next in steps[pending.removeFirst()]?.values.orEmpty()) {
                    if (reached.add(next)) pending.add(next)
                }
            }
            require(reached.size == states.size) { "Only ${reached.size} of ${states.size} states are reachable. Check the DOT file for missing transitions." }
            val actions = graph.edges.map { it.label }.distinct().map { TlcAction(it) }
            val spec = spec(initial) {
                for (action in actions) action(action.label, { steps[this]?.containsKey(action.label) == true }) { steps.getValue(this).getValue(action.label) }
                mayStop { true }
            }
            val note = if (leftOut == 0) "" else ". A CONSTRAINT left out $leftOut more transitions, and they are not checked"
            return TlcGraph(spec, actions, "${states.size} states, ${graph.edges.size} transitions$note")
        }
    }
}

/** An action of the TLA+ spec with its arguments, such as `Send(r1)`. */
public class TlcAction internal constructor(
    /** The name with the arguments, as TLC writes it. */
    public val label: String,
) {
    /** The name without the arguments. */
    public val name: String = label.substringBefore('(')

    /** The arguments, as the same types that [readTlcGraph] gives. Empty if they come from a variable, as in `Send(x)`, because TLC does not write them then. */
    public val arguments: List<Any> = if (name == label) emptyList() else TlaValues(label.substring(name.length)).arguments()

    override fun toString(): String = label
}

/** A model value of TLC, such as `r1` in `CONSTANT R = {r1, r2}`. */
@JvmInline
public value class TlcModelValue(public val name: String) {
    override fun toString(): String = name
}

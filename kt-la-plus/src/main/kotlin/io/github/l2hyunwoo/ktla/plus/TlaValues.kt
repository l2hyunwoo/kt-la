// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.plus

/** Reads values as TLC prints them. */
internal class TlaValues(private val text: String) {
    private var at = 0

    /** Reads `/\ name = value` for each variable. TLC leaves out the `/\` if there is only one. */
    fun state(): Map<String, Any> = all {
        buildMap {
            take("/\\")
            do {
                val name = word()
                expect("=")
                put(name, value())
            } while (take("/\\"))
        }
    }

    fun arguments(): List<Any> = all {
        expect("(")
        list(")")
    }

    private fun <T> all(read: () -> T): T = read().also { require(next() == null) { failure("the end") } }

    private fun value(): Any = when {
        take("<<") -> list(">>")
        take("{") -> list("}").toSet()
        take("[") -> record()
        take("(") -> function()
        take("\"") -> string()
        else -> name(word())
    }

    private fun name(word: String): Any = when (word) {
        "TRUE" -> true

        "FALSE" -> false

        else -> word.toIntOrNull()?.let { if (take("..")) (it..word().toInt()).toSet() else it }
            ?: TlcModelValue(word.also { require(it.first().isLetter() || it.first() == '_') { failure("a value") } })
    }

    private fun record(): Map<Any, Any> = buildMap {
        do {
            val key = word()
            expect("|->")
            put(key, value())
        } while (take(","))
        expect("]")
    }

    private fun function(): Map<Any, Any> = buildMap {
        do {
            val key = value()
            expect(":>")
            put(key, value())
        } while (take("@@"))
        expect(")")
    }

    private fun list(end: String): List<Any> = buildList {
        if (take(end)) return@buildList
        do add(value()) while (take(","))
        expect(end)
    }

    private fun string(): String = buildString {
        while (true) {
            val char = text.getOrNull(at++) ?: throw IllegalArgumentException(failure("\""))
            when (char) {
                '"' -> return@buildString
                '\\' -> append(escapes[text[at]] ?: text[at]).also { at++ }
                else -> append(char)
            }
        }
    }

    private fun word(): String {
        next()
        val from = at
        if (text.getOrNull(at) == '-') at++
        while (at < text.length && (text[at].isLetterOrDigit() || text[at] in "_!")) at++
        require(at > from) { failure("a value") }
        return text.substring(from, at)
    }

    private fun next(): Char? {
        while (at < text.length && text[at].isWhitespace()) at++
        return text.getOrNull(at)
    }

    private fun take(token: String): Boolean {
        next()
        return text.startsWith(token, at).also { if (it) at += token.length }
    }

    private fun expect(token: String) = require(take(token)) { failure(token) }

    private fun failure(expected: String) = "Cannot read a value of TLC: expected $expected at '${text.drop(at).take(40)}' in:\n$text"

    private companion object {
        val escapes = mapOf('n' to '\n', 't' to '\t', 'r' to '\r', 'f' to '\u000C')
    }
}

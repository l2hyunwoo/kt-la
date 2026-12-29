// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.payment

import io.github.l2hyunwoo.ktla.Spec
import io.github.l2hyunwoo.ktla.payment.Req.*
import io.github.l2hyunwoo.ktla.spec

/** Port of a TLA+ model of a payment widget by the author of this library. TLC is the oracle for state counts and counterexamples. */
internal enum class Req { New, Waiting, Done, Returned, Cancelled, Rejected }
internal enum class Page { Closed, Open, Answered }
internal enum class Kind { Success, Fail, Failed, Ready }
internal data class Msg(val kind: Kind, val order: String? = null, val named: Boolean = false)
internal data class Result(val kind: Kind, val order: String?)

internal data class Widget(
    val status: String = "READY",
    val disposed: Boolean = false,
    val pending: String? = null,
    val req: Map<String, Req>,
    val result: Map<String, Result?>,
    val page: Map<String, Page>,
    val host: Boolean = true,
    val msgs: List<Msg> = emptyList(),
    val reported: Set<String> = emptySet(),
    val published: List<String?> = emptyList(),
) {
    fun endWaiting(end: Boolean): Widget = if (!end || pending == null) {
        this
    } else {
        copy(
            req = if (req[pending] == Waiting) req + (pending to Done) else req,
            result = result + (pending to Result(Kind.Fail, pending)),
            pending = null,
        )
    }
}

internal fun paymentSpec(pageRepeats: Boolean, without: Set<String> = emptySet()): Spec<Widget> {
    fun has(behavior: String) = behavior !in without
    val orders = listOf("A", "B")
    fun <V> each(v: V) = orders.associateWith { v }
    val closed = each(Page.Closed)
    return spec(Widget(req = each(New), result = each(null), page = closed)) {
        for (o in orders) {
            action("request $o", { req[o] == New }) {
                if (status != "READY" || pending != null || (has("RejectDisposed") && disposed)) {
                    copy(req = req + (o to Rejected))
                } else {
                    copy(req = req + (o to Waiting), pending = o, page = if (disposed || !host) page else page + (o to Page.Open))
                }
            }
            action("resume $o", { req[o] == Done }) { copy(req = req + (o to Returned)) }
            action("cancel $o", { req[o] == Waiting || req[o] == Done }) {
                copy(
                    req = req + (o to Cancelled),
                    pending = if (has("ReleaseOnCancel") && pending == o) null else pending,
                    published = if (has("PublishOnCancel") && result[o]?.kind == Kind.Success) published + result[o]!!.order else published,
                )
            }
            action("page leaves for $o", { !disposed && host && page[o] == Page.Open }) {
                copy(host = false, page = closed + (o to Page.Open), status = if (has("TrackHost")) "LOADING" else status)
            }
            val answers = listOf(Msg(Kind.Success, o, true), Msg(Kind.Fail, o, true)) + if (has("FailUrlHasOrder")) emptyList() else listOf(Msg(Kind.Fail, o, false))
            for (m in answers) {
                val label = "${m.kind} for $o" + if (m.named) "" else " without its name"
                action("page answers $label", { !disposed && page[o] == Page.Open }) {
                    copy(
                        msgs = if (!host && has("TrackHost")) msgs + m + Msg(Kind.Ready) else msgs + m,
                        page = if (host) page + (o to Page.Answered) else closed,
                        host = host || has("TrackHost"),
                    )
                }
                if (pageRepeats) action("page answers again $label", { !disposed && page[o] == Page.Answered }) { copy(msgs = msgs + m, page = page + (o to Page.Closed)) }
            }
        }
        for (survives in listOf(true, false)) {
            action("page fails, old page ${if (survives) "survives" else "is gone"}", { !disposed && status != "FAILED" && msgs.none { it.kind == Kind.Failed } }) {
                copy(msgs = msgs + Msg(Kind.Failed), page = if (survives) page else closed)
            }
        }
        action("deliver failed", { msgs.firstOrNull()?.kind == Kind.Failed }) { copy(msgs = msgs.drop(1), status = "FAILED").endWaiting(has("FailWaiting")) }
        action("deliver ready", { msgs.firstOrNull()?.kind == Kind.Ready }) { copy(msgs = msgs.drop(1), status = "READY").endWaiting(has("EndOnReload")) }
        action("deliver result", { msgs.firstOrNull()?.kind in setOf(Kind.Success, Kind.Fail) }) {
            val m = msgs.first(); val rest = copy(msgs = msgs.drop(1)); val success = m.kind == Kind.Success
            val mine = pending != null && (!has("MatchOrder") || if (m.named) m.order == pending else has("AcceptUnnamed"))
            val reaches = mine && req[pending] == Waiting
            if (has("ReportOnce") && success && m.order in reported) {
                rest
            } else {
                rest.copy(
                    req = if (reaches) req + (pending to Done) else req,
                    result = if (reaches) result + (pending to Result(m.kind, m.order)) else result,
                    pending = if (mine) null else pending,
                    reported = if (success) reported + m.order!! else reported,
                    published = if (success && !reaches && has("PublishLate")) published + m.order else published,
                )
            }
        }
        action("dispose", { !disposed }) { copy(disposed = true, msgs = emptyList(), page = closed).endWaiting(true) }
        mayStop { true }

        always("ResultMatchesRequest") { orders.all { result[it] == null || result[it]!!.order == it } }
        always("CancelledDoesNotBlock") { pending == null || req[pending] != Cancelled }
        always("DisposedWidgetHasNoWaiter") { !disposed || orders.none { req[it] == Waiting } }
        always("FailedWidgetHasNoWaiter") { status != "FAILED" || orders.none { req[it] == Waiting } }
        always("WaitingRequestCanEnd") {
            orders.all { !(msgs.isEmpty() && req[it] == Waiting && !disposed) || page[it] == Page.Open || (has("TrackHost") && !host && page.values.any { p -> p == Page.Open }) }
        }
        always("SuccessReportedOnce") {
            reported.all { o -> orders.count { result[it] == Result(Kind.Success, o) && req[it] in setOf(Done, Returned) } + published.count { it == o } == 1 }
        }
    }
}

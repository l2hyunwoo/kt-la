// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec

/** The example of the readme about things that must end. */
internal object RetrySpec {
    data class Retry(val phase: String = "idle", val tries: Int = 0)

    val retrySpec = spec(Retry()) {
        action("send", { phase == "idle" }, guaranteed = true) { copy(phase = "sent", tries = tries + 1) }
        action("ok", { phase == "sent" }) { copy(phase = "done") }
        action("error", { phase == "sent" }, guaranteed = true) { copy(phase = if (tries >= 3) "gaveUp" else "idle") }

        eventually("a sent request ends", after = { phase == "sent" }) { phase == "done" || phase == "gaveUp" }
        mayStop { phase == "done" || phase == "gaveUp" }
    }
}

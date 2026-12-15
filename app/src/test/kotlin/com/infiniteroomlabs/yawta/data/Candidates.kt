package com.infiniteroomlabs.yawta.data

import java.io.ByteArrayInputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A [PlanCandidate] of [bytes], made the way the app makes one; fails when they are not a valid plan. */
internal fun candidateOf(bytes: ByteArray): PlanCandidate =
    (PlanImporter.check { ByteArrayInputStream(bytes) } as ImportCheck.Accepted).candidate

/** A clock fixed on Wednesday 2026-12-16, 09:30 UTC, for stores whose tests do not look at the time. */
internal val fixedClock: () -> Clock = { Clock.fixed(Instant.parse("2026-12-16T09:30:00Z"), ZoneOffset.UTC) }

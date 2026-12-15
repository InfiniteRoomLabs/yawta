package com.infiniteroomlabs.yawta.data

import java.io.ByteArrayInputStream

/** A [PlanCandidate] of [bytes], made the way the app makes one; fails when they are not a valid plan. */
internal fun candidateOf(bytes: ByteArray): PlanCandidate =
    (PlanImporter.check { ByteArrayInputStream(bytes) } as ImportCheck.Accepted).candidate

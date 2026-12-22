package com.example.domain

/**
 * Closed-open millisecond span [startMs, endMs).
 */
data class TimeSpan(
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Pure Kotlin interval arithmetic for overlap-safe gap-only inserts and compact
 * persistent measured coverage ledgers (surviving 24-hour raw cleanup).
 */
object TimeIntervalUtils {
    const val ONE_HOUR_MS = 3_600_000L

    /** Merges overlapping or adjacent valid spans into sorted disjoint spans. */
    fun mergeSpans(spans: List<TimeSpan>): List<TimeSpan> {
        val valid = spans.filter { it.endMs > it.startMs }
        if (valid.size <= 1) return valid
        val sorted = valid.sortedWith(compareBy<TimeSpan> { it.startMs }.thenBy { it.endMs })
        val out = ArrayList<TimeSpan>(sorted.size)
        var curStart = sorted[0].startMs
        var curEnd = sorted[0].endMs
        for (i in 1 until sorted.size) {
            val s = sorted[i]
            if (s.startMs <= curEnd) {
                if (s.endMs > curEnd) curEnd = s.endMs
            } else {
                out.add(TimeSpan(curStart, curEnd))
                curStart = s.startMs
                curEnd = s.endMs
            }
        }
        out.add(TimeSpan(curStart, curEnd))
        return out
    }

    /** Subtracts [covered] spans from [base], returning strictly uncovered gaps in ascending order. */
    fun subtractSpans(base: TimeSpan, covered: List<TimeSpan>): List<TimeSpan> {
        if (base.endMs <= base.startMs) return emptyList()
        if (covered.isEmpty()) return listOf(base)
        val merged = mergeSpans(covered)
        val gaps = ArrayList<TimeSpan>()
        var cursor = base.startMs
        for (c in merged) {
            if (c.endMs <= cursor) continue
            if (c.startMs >= base.endMs) break
            if (c.startMs > cursor) {
                gaps.add(TimeSpan(cursor, minOf(c.startMs, base.endMs)))
            }
            if (c.endMs > cursor) {
                cursor = c.endMs
            }
            if (cursor >= base.endMs) break
        }
        if (cursor < base.endMs) {
            gaps.add(TimeSpan(cursor, base.endMs))
        }
        return gaps
    }

    /** Subtracts [covered] from each span in [bases]. */
    fun subtractSpansFromList(bases: List<TimeSpan>, covered: List<TimeSpan>): List<TimeSpan> {
        if (bases.isEmpty()) return emptyList()
        if (covered.isEmpty()) return mergeSpans(bases)
        val mergedCovered = mergeSpans(covered)
        val out = ArrayList<TimeSpan>()
        for (b in mergeSpans(bases)) {
            out.addAll(subtractSpans(b, mergedCovered))
        }
        return out
    }

    /** Intersects two sets of spans, returning disjoint overlapping portions. */
    fun intersectSpans(a: List<TimeSpan>, b: List<TimeSpan>): List<TimeSpan> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        val ma = mergeSpans(a)
        val mb = mergeSpans(b)
        val out = ArrayList<TimeSpan>()
        var i = 0
        var j = 0
        while (i < ma.size && j < mb.size) {
            val s = maxOf(ma[i].startMs, mb[j].startMs)
            val e = minOf(ma[i].endMs, mb[j].endMs)
            if (e > s) out.add(TimeSpan(s, e))
            if (ma[i].endMs < mb[j].endMs) i++ else j++
        }
        return out
    }

    fun intersectSpan(base: TimeSpan, filter: List<TimeSpan>): List<TimeSpan> =
        intersectSpans(listOf(base), filter)

    fun totalDurationMs(spans: List<TimeSpan>): Long =
        mergeSpans(spans).sumOf { it.durationMs }

    /**
     * Encodes spans clipped to [hourStartEpoch, hourStartEpoch + maxHourMs] as compact
     * relative millisecond offset pairs "start-end,start-end".
     */
    fun encodeRelativeOffsets(
        hourStartEpoch: Long,
        spans: List<TimeSpan>,
        maxHourMs: Long = ONE_HOUR_MS
    ): String {
        val clipped = spans.mapNotNull { s ->
            val lo = (s.startMs - hourStartEpoch).coerceIn(0L, maxHourMs)
            val hi = (s.endMs - hourStartEpoch).coerceIn(0L, maxHourMs)
            if (hi > lo) TimeSpan(lo, hi) else null
        }
        val merged = mergeSpans(clipped)
        if (merged.isEmpty()) return ""
        return merged.joinToString(",") { "${it.startMs}-${it.endMs}" }
    }

    /**
     * Decodes relative offset pairs back to absolute epoch [TimeSpan]s.
     */
    fun decodeRelativeOffsets(
        hourStartEpoch: Long,
        encoded: String,
        maxHourMs: Long = ONE_HOUR_MS
    ): List<TimeSpan> {
        if (encoded.isBlank()) return emptyList()
        val parsed = ArrayList<TimeSpan>()
        for (token in encoded.split(',')) {
            val dash = token.indexOf('-')
            if (dash <= 0) continue
            val lo = token.substring(0, dash).toLongOrNull() ?: continue
            val hi = token.substring(dash + 1).toLongOrNull() ?: continue
            val clampedLo = lo.coerceIn(0L, maxHourMs)
            val clampedHi = hi.coerceIn(0L, maxHourMs)
            if (clampedHi > clampedLo) {
                parsed.add(TimeSpan(hourStartEpoch + clampedLo, hourStartEpoch + clampedHi))
            }
        }
        return mergeSpans(parsed)
    }

    /** Merges newly measured spans into an existing compact relative-offset string. */
    fun mergeEncodedHourOffsets(
        hourStartEpoch: Long,
        existingEncoded: String,
        newSpans: List<TimeSpan>,
        maxHourMs: Long = ONE_HOUR_MS
    ): String {
        val existing = decodeRelativeOffsets(hourStartEpoch, existingEncoded, maxHourMs)
        return encodeRelativeOffsets(hourStartEpoch, existing + newSpans, maxHourMs)
    }
}

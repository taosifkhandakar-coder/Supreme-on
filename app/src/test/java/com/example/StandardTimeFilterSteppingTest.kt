package com.example

import com.example.domain.StandardTimePreset
import com.example.domain.TimeFilterState
import com.example.domain.canStepBackward
import com.example.domain.canStepForward
import com.example.domain.resolveTimeFilter
import com.example.domain.stepBackward
import com.example.domain.stepForward
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class StandardTimeFilterSteppingTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val today = "2026-12-19"

    @Test
    fun dateRange_stepsBackAndForwardByOwnLength_clampsAtToday() {
        val initial = TimeFilterState(
            type = StandardTimePreset.DATE_RANGE,
            rangeStart = "2026-12-16",
            rangeEnd = "2026-12-18"
        )
        val back = stepBackward(initial, todayDate = today, earliestDate = "2026-12-01", tz = utc)
        assertEquals("2026-12-13", back.rangeStart)
        assertEquals("2026-12-15", back.rangeEnd)

        val fwd = stepForward(back, todayDate = today, earliestDate = "2026-12-01", tz = utc)
        assertEquals("2026-12-16", fwd.rangeStart)
        assertEquals("2026-12-18", fwd.rangeEnd)

        // Stepping forward once more clamps end to today (2026-12-19) keeping length 3
        val clamped = stepForward(fwd, todayDate = today, earliestDate = "2026-12-01", tz = utc)
        assertEquals("2026-12-17", clamped.rangeStart)
        assertEquals("2026-12-19", clamped.rangeEnd)
        assertFalse(canStepForward(clamped, todayDate = today, earliestDate = "2026-12-01", tz = utc))
    }

    @Test
    fun presets_stepOffsetsProperly_andLifetimeDisablesStepping() {
        val todayState = TimeFilterState(type = StandardTimePreset.TODAY)
        assertFalse(canStepForward(todayState, todayDate = today, tz = utc))
        assertTrue(canStepBackward(todayState, todayDate = today, earliestDate = "2026-12-01", tz = utc))

        val yest = stepBackward(todayState, todayDate = today, earliestDate = "2026-12-01", tz = utc)
        assertEquals(-1, yest.offset)
        assertTrue(canStepForward(yest, todayDate = today, tz = utc))
        val backToday = stepForward(yest, todayDate = today, tz = utc)
        assertEquals(0, backToday.offset)

        val week = TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 7)
        val prevWeek = stepBackward(week, todayDate = today, earliestDate = "2026-11-01", tz = utc)
        assertEquals(-1, prevWeek.offset)

        val lifetime = TimeFilterState(type = StandardTimePreset.LIFETIME)
        assertFalse(canStepBackward(lifetime, todayDate = today, earliestDate = "2026-11-01", tz = utc))
        assertFalse(canStepForward(lifetime, todayDate = today, earliestDate = "2026-11-01", tz = utc))
    }

    @Test
    fun earliestDateLimit_stopsBackwardStepping() {
        val state = TimeFilterState(
            type = StandardTimePreset.DATE_RANGE,
            rangeStart = "2026-12-10",
            rangeEnd = "2026-12-12"
        )
        assertFalse(canStepBackward(state, todayDate = today, earliestDate = "2026-12-10", tz = utc))

        // When earliestDate is not yet known/provided (null), stepping presets must remain enabled
        val todayState = TimeFilterState(type = StandardTimePreset.TODAY)
        assertTrue(canStepBackward(todayState, todayDate = today, earliestDate = null, tz = utc))
        assertFalse(canStepForward(todayState, todayDate = today, earliestDate = null, tz = utc))
        assertEquals(-1, stepBackward(todayState, todayDate = today, earliestDate = null, tz = utc).offset)
        assertFalse(canStepBackward(TimeFilterState(type = StandardTimePreset.LIFETIME), todayDate = today, earliestDate = null, tz = utc))
    }

    @Test
    fun encodeAndDecode_roundTripPreservesAllFields() {
        val original = TimeFilterState(
            type = StandardTimePreset.DATE_RANGE,
            offset = 0,
            lastXDays = 14,
            rangeStart = "2026-12-01",
            rangeEnd = "2026-12-10"
        )
        val encoded = original.encode()
        val decoded = TimeFilterState.decode(encoded)
        assertEquals(original, decoded)
        assertTrue(resolveTimeFilter(decoded, todayDate = today, earliestDate = "2026-11-01", tz = utc).canStepBackward)
    }
}

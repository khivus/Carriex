package com.example.carriex.updates

import org.junit.Assert.*
import org.junit.Test

class UpdateScheduleTest {
    @Test fun automaticChecksAreOptOutAndNoMoreThanDaily() {
        assertFalse(UpdateSchedule.due(false, 0, 1000))
        assertTrue(UpdateSchedule.due(true, 0, 1000))
        assertFalse(UpdateSchedule.due(true, 1000, 86_400_999))
        assertTrue(UpdateSchedule.due(true, 1000, 86_401_000))
    }
    @Test fun ClockRollbackDoesNotStrandChecks() {
        assertTrue(UpdateSchedule.due(true, 10_000, 9000))
    }
}

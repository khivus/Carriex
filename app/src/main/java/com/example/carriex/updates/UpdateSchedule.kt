package com.example.carriex.updates

object UpdateSchedule {
    fun due(automatic: Boolean, lastAttempt: Long, now: Long) = automatic &&
        (lastAttempt <= 0 || now < lastAttempt || now - lastAttempt >= 86_400_000L)
}

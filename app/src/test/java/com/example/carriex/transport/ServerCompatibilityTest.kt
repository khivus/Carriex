package com.example.carriex.transport

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ServerCompatibilityTest {
    private fun health(protocol: Int = 3) = JSONObject().put("version", "0.6.0")
        .put("cover_transport", CoverFrames.PROTOCOL).put("compatibility",
        JSONObject().put("protocol", protocol).put("min_app_version_code", 10)
            .put("recommended_app_version_code", 11).put("max_app_version_code", 11))

    @Test fun independentlyVersionedAppAndServerHaveFullLimitedOrIncompatibleStatus() {
        assertEquals(ServerCompatibility.Level.FULL, ServerCompatibility.parse(health(), 11, true).level)
        assertEquals(ServerCompatibility.Level.LIMITED, ServerCompatibility.parse(health(), 10, true).level)
        assertEquals(ServerCompatibility.Action.UPDATE_APP, ServerCompatibility.parse(health(), 9, true).action)
        assertEquals(ServerCompatibility.Action.OLDER_APP_OR_HOST, ServerCompatibility.parse(health(), 12, true).action)
        assertEquals(ServerCompatibility.Level.INCOMPATIBLE, ServerCompatibility.parse(health(4), 11, true).level)
        val withoutRange = JSONObject().put("cover_transport", CoverFrames.PROTOCOL)
        assertEquals(ServerCompatibility.Level.LIMITED, ServerCompatibility.parse(withoutRange, 11, true).level)
    }

    @Test fun unknownCoverProtocolIsIncompatibleWithoutAssumingItIsOlder() {
        val health = health().put("cover_transport", "carriex-cover-v2")
        val result = ServerCompatibility.parse(health, 11, true)
        assertEquals(ServerCompatibility.Level.INCOMPATIBLE, result.level)
        assertEquals(ServerCompatibility.Action.ASK_HOST, result.action)
    }

    @Test fun legacyConnectionModeStillUsesTheAdvertisedAppRange() {
        val health = health().apply { remove("cover_transport") }
        assertEquals(ServerCompatibility.Level.FULL, ServerCompatibility.parse(health, 11, false).level)
    }
}

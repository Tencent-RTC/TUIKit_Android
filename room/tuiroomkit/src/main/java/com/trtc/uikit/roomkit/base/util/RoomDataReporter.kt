package com.trtc.uikit.roomkit.base.util

import io.trtc.tuikit.atomicxcore.api.room.RoomStore
import org.json.JSONObject

object RoomDataReporter {
    private const val FRAMEWORK_NATIVE = 1
    private const val COMPONENT_ROOM = 18
    private const val LANGUAGE_JAVA = 1

    fun reportComponent() {
        val params = JSONObject()
            .put("framework", FRAMEWORK_NATIVE)
            .put("component", COMPONENT_ROOM)
            .put("language", LANGUAGE_JAVA)
        val payload = JSONObject()
            .put("api", "LoginModule.setFramework")
            .put("params", params)
            .toString()
        RoomStore.shared().callExperimentalAPI(payload, null)
    }
}

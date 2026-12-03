package com.trtc.uikit.roomkit.preroom.schedule

import android.os.Bundle
import com.trtc.uikit.roomkit.base.theme.BaseActivity

class RoomScheduleAttendeesActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = RoomScheduleAttendeesView(this)
        setContentView(view)
        view.init(intent.getStringExtra(EXTRA_ROOM_ID).orEmpty())
    }

    companion object {
        const val EXTRA_ROOM_ID = "room_id"
    }
}

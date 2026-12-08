package com.trtc.uikit.roomkit.preroom.schedule

import android.os.Bundle
import com.trtc.uikit.roomkit.base.theme.BaseActivity

class RoomScheduleActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = RoomScheduleView(this)
        setContentView(view)
        view.init(intent.getStringExtra(EXTRA_EDIT_ROOM_ID).orEmpty())
    }

    companion object {
        const val EXTRA_EDIT_ROOM_ID = "edit_room_id"
    }
}

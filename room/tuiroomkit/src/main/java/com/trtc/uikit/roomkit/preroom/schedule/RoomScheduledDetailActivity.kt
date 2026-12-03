package com.trtc.uikit.roomkit.preroom.schedule

import android.os.Bundle
import com.trtc.uikit.roomkit.base.theme.BaseActivity

class RoomScheduledDetailActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = RoomScheduledDetailView(this)
        setContentView(view)
        view.init(intent.getStringExtra(EXTRA_ROOM_ID).orEmpty())
    }

    companion object {
        const val EXTRA_ROOM_ID = "room_id"
    }
}

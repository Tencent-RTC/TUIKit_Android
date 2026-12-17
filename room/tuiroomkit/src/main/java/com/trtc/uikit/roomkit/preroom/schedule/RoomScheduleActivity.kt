package com.trtc.uikit.roomkit.preroom.schedule

import android.os.Bundle
import com.trtc.uikit.roomkit.base.theme.BaseActivity

class RoomScheduleActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = RoomScheduleView(this)
        setContentView(view)
        view.isShowDetailPage = intent.getBooleanExtra(EXTRA_SHOW_DETAIL_PAGE, true)
        view.presetRoomName = intent.getStringExtra(EXTRA_DEFAULT_ROOM_NAME)
        view.init(intent.getStringExtra(EXTRA_ROOM_ID).orEmpty(), intent.getBooleanExtra(EXTRA_IS_EDIT_MODE, false))
    }

    companion object {
        const val EXTRA_ROOM_ID = "room_id"
        const val EXTRA_IS_EDIT_MODE = "is_edit_mode"
        const val EXTRA_SHOW_DETAIL_PAGE = "show_detail_page"
        const val EXTRA_DEFAULT_ROOM_NAME = "default_room_name"
    }
}

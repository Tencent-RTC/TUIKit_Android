package com.tencent.uikit.app

import androidx.appcompat.app.AppCompatDelegate
import com.tencent.uikit.app.main.resolveRoomNightModeForSave
import com.tencent.uikit.app.main.resolveTabNightMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun roomTabRestoresSelectedNightMode() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_YES,
            resolveTabNightMode(0, AppCompatDelegate.MODE_NIGHT_YES),
        )
    }

    @Test
    fun savingRoomTabUsesLatestModeWithoutConfigurationChange() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_NO,
            resolveRoomNightModeForSave(
                selectedTab = 0,
                savedMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                currentMode = AppCompatDelegate.MODE_NIGHT_NO,
            ),
        )
    }

    @Test
    fun nonRoomTabsRemainLight() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_NO,
            resolveTabNightMode(1, AppCompatDelegate.MODE_NIGHT_YES),
        )
    }

    @Test
    fun roomFragmentsRefreshInflatedRootOnConfigurationChange() {
        listOf("RoomHome", "RoomQuickStart", "RoomJoin").forEach { name ->
            val viewSource = File("src/main/java/com/tencent/uikit/app/room/${name}View.kt").readText()
            val fragmentSource = File("src/main/java/com/tencent/uikit/app/room/${name}Fragment.kt").readText()
            assertTrue("$name must forward uiMode changes", "override fun onConfigurationChanged" in fragmentSource)
            assertTrue("$name must refresh its content view", "(view as? ${name}View)?.applyTheme()" in fragmentSource)
            assertTrue(
                "$name must refresh the inflated XML root",
                "getChildAt(0).background = AppCompatResources.getDrawable" in viewSource,
            )
        }
    }

    @Test
    fun roomSettingsSelectionRefreshesApplicationPage() {
        val activitySource = File("src/main/java/com/tencent/uikit/app/main/MainActivity.kt").readText()
        assertTrue("MainActivity must refresh the current Room page", "internal fun refreshRoomTheme()" in activitySource)
        assertTrue("MainActivity must refresh after settings dismiss", "override fun onWindowFocusChanged" in activitySource)
        assertTrue("MainActivity must refresh on focus gain", "if (hasFocus) refreshRoomTheme()" in activitySource)
        listOf("RoomHomeView", "RoomQuickStartView", "RoomJoinView").forEach { viewName ->
            assertTrue("MainActivity must refresh $viewName", "is $viewName ->" in activitySource)
        }
    }

    @Test
    fun roomSettingsSelectionRefreshesNestedScheduleArtwork() {
        val dialogSource = File(
            "../../room/tuiroomkit/src/main/java/com/trtc/uikit/roomkit/inroom/features/setting/RoomSettingsDialog.kt",
        ).readText()
        val scheduleSource = File(
            "../../room/tuiroomkit/src/main/java/com/trtc/uikit/roomkit/preroom/schedule/RoomScheduleListView.kt",
        ).readText()
        assertTrue("Schedule artwork must use the Room theme binding", "RoomTheme.bind(this, ::applyTheme)" in scheduleSource)
        assertTrue("Schedule artwork must reload its night drawable", "emptyArt.setImageDrawable" in scheduleSource)
        assertTrue(
            "Schedule artwork must reload when the home window regains focus",
            "override fun onWindowFocusChanged(hasWindowFocus: Boolean)" in scheduleSource,
        )
        assertTrue(
            "Schedule artwork must refresh on focus gain",
            "if (hasWindowFocus) applyTheme()" in scheduleSource,
        )
        assertTrue(
            "Settings must dispatch the theme to bound views in the host Activity",
            "activity.window?.let { RoomTheme.applyToHierarchy(it.decorView) }" in dialogSource,
        )
    }
}

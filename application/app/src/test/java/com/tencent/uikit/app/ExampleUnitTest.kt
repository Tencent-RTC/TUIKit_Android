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
}
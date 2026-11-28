package com.lumaos.pro.launcher.core.prefs

import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.launcher.model.HomeItem
import com.lumaos.pro.launcher.launcher.model.HomeLayout
import com.lumaos.pro.launcher.launcher.model.HomeLayoutCodec
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetRestorePrefsTest {
    private fun layout(id: Int) = HomeLayout(pages = listOf(listOf(HomeItem.Widget(id, "example/.Provider", 3))))

    @Test fun `restore remaps base and customized profiles and survives reopening the store`() = withDir { dir ->
        withStore(dir) { prefs ->
            prefs.setHomeLayoutRaw(HomeLayoutCodec.encode(layout(4)))
            prefs.setHomeLayoutRaw(ContextProfile.WORK, HomeLayoutCodec.encode(layout(7)))
            prefs.remapRestoredWidgetIds(mapOf(4 to 14, 7 to 17))
        }
        withStore(dir) { prefs ->
            assertEquals(setOf(14), HomeLayoutCodec.decode(prefs.homeLayoutRaw.first()).widgetIds())
            assertEquals(setOf(14), HomeLayoutCodec.decode(prefs.homeLayoutRaw(ContextProfile.PERSONAL).first()).widgetIds())
            val work = HomeLayoutCodec.decode(prefs.homeLayoutRaw(ContextProfile.WORK).first())
            assertEquals(setOf(17), work.widgetIds())
            assertEquals(3, (work.pages.single().single() as HomeItem.Widget).rows)
        }
    }

    @Test fun `restore preserves unknown and damaged layouts rather than rewriting a lossy decode`() = withDir { dir ->
        withStore(dir) { prefs ->
            val unknown = "v999\nP|W|4|example/.Provider|3\n"
            val damaged = "v2\nD|\nP|W|4|example/.Provider|3,BROKEN\n"
            prefs.setHomeLayoutRaw(unknown)
            prefs.setHomeLayoutRaw(ContextProfile.WORK, damaged)
            prefs.remapRestoredWidgetIds(mapOf(4 to 14))
            assertEquals(unknown, prefs.homeLayoutRaw.first())
            assertEquals(damaged, prefs.homeLayoutRaw(ContextProfile.WORK).first())
        }
    }
}

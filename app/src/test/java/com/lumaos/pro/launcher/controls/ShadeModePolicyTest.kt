package com.lumaos.pro.launcher.controls

import com.lumaos.pro.launcher.context.ContextProfile
import com.lumaos.pro.launcher.core.model.ComponentKey
import com.lumaos.pro.launcher.notifications.NotificationCardModel
import com.lumaos.pro.launcher.notifications.NotificationPolicy
import org.junit.Assert.*
import org.junit.Test

class ShadeModePolicyTest {
    private val own = "com.lumaos.pro.launcher"
    private val pin = ComponentKey("example.mail", "example.mail.Main")
    private fun resolve(state: ShadeModeState, now: Long = 100_000) = ShadeModePolicy.resolve(state, now, own)
    private fun card(key: String, pkg: String = "ordinary", time: Long = 1L, ongoing: Boolean = false,
                     category: String? = null, conversation: Boolean = false) = NotificationCardModel(
        key, pkg, pkg, "Title", "Body", 0, time, ongoing, !ongoing, true,
        false, emptyList(), null, conversation, category = category
    )

    @Test fun `every transition preserves unique sections shortcuts and exact available controls`() {
        for (from in ContextProfile.entries) for (to in ContextProfile.entries) {
            for (available in listOf(TileId.entries.toList(), listOf(TileId.WIFI, TileId.FOCUS), emptyList())) {
                val before = resolve(ShadeModeState(from))
                val after = resolve(before.state.copy(profile = to))
                assertEquals(ShadeControlSection.entries.toSet(), after.sections.toSet())
                assertEquals(4, after.sections.size)
                assertEquals(ShadeShortcut.entries.toSet(), after.shortcuts.toSet())
                assertEquals(4, after.shortcuts.size)
                val tiles = ShadeModePolicy.tiles(available, after)
                assertEquals(available.toSet(), tiles.toSet())
                assertEquals(tiles.size, tiles.distinct().size)
                assertEquals(tiles, ShadeModePolicy.tiles(available, after))
            }
        }
    }

    @Test fun `priorities are specific to the four actual contexts`() {
        assertEquals(ShadeControlSection.MEDIA, resolve(ShadeModeState(ContextProfile.PERSONAL)).sections[1])
        assertEquals(ShadeControlSection.SYSTEM, resolve(ShadeModeState(ContextProfile.WORK)).sections[1])
        assertEquals(ShadeTool.TIMER, resolve(ShadeModeState(ContextProfile.STUDY)).tool)
        assertEquals(ShadeTool.ALARMS, resolve(ShadeModeState(ContextProfile.SLEEP)).tool)
        assertEquals(ShadeControlSection.LEVELS, resolve(ShadeModeState(ContextProfile.SLEEP)).sections[1])
    }

    @Test fun `Focus only applies to Work and Study and never becomes a fifth mode`() {
        ContextProfile.entries.forEach { profile ->
            val mode = resolve(ShadeModeState(profile, focusEnabled = true))
            assertEquals(profile == ContextProfile.WORK || profile == ContextProfile.STUDY, mode.focusSupported)
            assertEquals(mode.focusSupported, mode.focusActive)
            assertFalse(resolve(mode.state.copy(focusEnabled = false)).focusActive)
        }
    }

    @Test fun `hidden and restricted pins stay hidden while safety and profile bound pause are honored`() {
        val hidden = ComponentKey("example.secret", "example.secret.Main")
        val safety = ComponentKey("com.android.dialer", "com.android.dialer.Main")
        val state = ShadeModeState(ContextProfile.WORK, focusEnabled = true,
            pinned = listOf(pin, hidden, safety, pin), hidden = setOf(hidden), restricted = setOf(pin, safety))
        assertEquals(listOf(safety), resolve(state).apps)
        assertEquals(listOf(pin, safety), resolve(state.copy(unlockProfile = ContextProfile.WORK, unlockUntil = 100_001)).apps)
        assertEquals(listOf(safety), resolve(state.copy(unlockProfile = ContextProfile.STUDY, unlockUntil = 100_001)).apps)
        val expires = state.copy(unlockProfile = ContextProfile.WORK, unlockUntil = 100_000)
        assertFalse(resolve(expires).paused)
        assertEquals(listOf(safety), resolve(expires).apps)
        assertEquals(listOf(pin, safety), resolve(state.copy(profile = ContextProfile.PERSONAL)).apps)
    }

    @Test fun `elapsed time is truthful for legacy starts clock reversal and entering enabled focus`() {
        assertNull(resolve(ShadeModeState()).elapsedMillis)
        assertNull(resolve(ShadeModeState(profileSince = 100_001)).elapsedMillis)
        assertEquals(90_000L, resolve(ShadeModeState(profileSince = 10_000)).elapsedMillis)
        val focus = ShadeModeState(ContextProfile.STUDY, profileSince = 80_000,
            focusEnabled = true, focusSince = 20_000)
        assertEquals(20_000L, resolve(focus).elapsedMillis)
        assertEquals(10_000L, resolve(focus.copy(focusSince = 90_000)).elapsedMillis)
        assertNull(resolve(focus.copy(focusSince = null)).elapsedMillis)
    }

    @Test fun `emergency ongoing and selected apps rank before conversations without mutating cards`() {
        val cards = listOf(card("ordinary", time = 999), card("conversation", conversation = true),
            card("chosen", pkg = "chosen"), card("ongoing", ongoing = true), card("call", category = "call"))
        val ranked = ShadeModePolicy.notifications(cards, ShadeModeState(ContextProfile.WORK, notificationPriority = setOf("chosen")))
        assertEquals(listOf("call", "ongoing", "chosen", "conversation", "ordinary"), ranked.map { it.key })
        assertEquals(cards.toSet(), ranked.toSet())
        assertEquals("ordinary", cards.first().key)
        assertFalse(NotificationPolicy.canClear(ranked[1].clearable, ranked[1].ongoing))
    }

    @Test fun `selected apps and calls beyond old 24 card window survive final presentation cap`() {
        val cards = (0..40).map { card("$it", time = it.toLong()) } + card("old-priority", pkg = "chosen") +
            card("old-call", category = "call")
        val ranked = ShadeModePolicy.notifications(cards, ShadeModeState(notificationPriority = setOf("chosen")))
        assertEquals(NotificationPolicy.MAX_CARDS, ranked.size)
        assertEquals(listOf("old-call", "old-priority"), ranked.take(2).map { it.key })
        val unselected = ShadeModePolicy.notifications(cards, ShadeModeState())
        assertFalse(unselected.any { it.key == "old-priority" })
    }

    @Test fun `grouping keeps ranked leader and private notification content stays unchanged`() {
        val privateCard = card("private", pkg = "chosen").copy(contentHidden = true, title = null, body = null, groupKey = "g")
        val child = card("child", pkg = "chosen").copy(groupKey = "g")
        val ranked = ShadeModePolicy.notifications(listOf(privateCard, child, card("other")),
            ShadeModeState(notificationPriority = setOf("chosen")))
        val rows = NotificationPolicy.displayRows(ranked, emptySet())
        assertEquals("private", rows.first().card.key)
        assertEquals(2, rows.first().groupSize)
        assertNull(rows.first().card.body)
        val expanded = NotificationPolicy.displayRows(ranked, setOf(NotificationPolicy.GroupId("chosen", "g")))
        assertEquals(3, expanded.size)
    }
}

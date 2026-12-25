package com.lumaos.pro.launcher.vault.ui

import com.lumaos.pro.launcher.vault.VaultOnDisk
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultSession
import com.lumaos.pro.launcher.vault.platform.VaultManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What is in the Vault after a note was typed, left, locked, picked up again or discarded. */
class VaultNoteDraftTests {

    private val vault = VaultOnDisk()
    private val manager get() = vault.manager

    @Before
    fun setUp() {
        vault.create()
    }

    @After
    fun tearDown() = vault.close()

    private fun notes(): Map<String, String> = manager.items().associate { it.name to manager.readNote(it) }

    private fun open(item: VaultItem) = VaultNoteDraft(manager, item, manager.readNote(item))

    /** Switching apps saves, and so does coming back and pressing Back. */
    @Test
    fun aNewNoteSavedTwiceIsOneNote() {
        val draft = VaultNoteDraft(manager, null, "")
        manager.accept { draft.save("", "first") }
        manager.accept { draft.save("list", "first, second") }
        vault.onLane {}

        assertEquals(mapOf("list" to "first, second"), notes())
    }

    @Test
    fun aNoteHandedOverWhileTheVaultLocksIsThereAfterwards() {
        val draft = VaultNoteDraft(manager, null, "")
        manager.session.addListener(object : VaultSession.Listener {
            override fun onLocking(reason: VaultSession.LockReason) = manager.accept { draft.save("half", "a sente") }
        })

        vault.idleTooLong()

        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        assertEquals(mapOf("half" to "a sente"), notes())
    }

    @Test
    fun aTitleAloneIsKeptAndAnEmptyNoteIsNot() {
        VaultNoteDraft(manager, null, "").save("call the bank", "")
        VaultNoteDraft(manager, null, "").save("  ", "\n")

        assertEquals(mapOf("call the bank" to ""), notes())
    }

    @Test
    fun leavingANoteUnchangedDoesNotRewriteIt() {
        val item = manager.addNote("title", "text")

        open(item).save("title", "text")

        assertEquals(listOf(item), manager.items())
    }

    @Test
    fun discardingANewNoteRemovesWhatWasSavedOnTheWay() {
        val draft = VaultNoteDraft(manager, null, "")
        draft.save("oops", "text")
        draft.discard()

        assertTrue(manager.items().isEmpty())
        assertTrue("its file as well", manager.paths.objects.listFiles()!!.isEmpty())
    }

    @Test
    fun discardingChangesBringsBackTheNoteAsItWasOpened() {
        val draft = open(manager.addNote("title", "original"))
        draft.save("title", "changed")
        draft.save("other title", "changed again")
        draft.discard()

        assertEquals(mapOf("title" to "original"), notes())
    }

    /** The next attempt has to be a real one, so a failure must not count as saved. */
    @Test
    fun aFailedSaveIsTriedAgain() {
        val draft = VaultNoteDraft(manager, null, "")
        manager.lock()
        assertTrue(runCatching { draft.save("title", "text") }.isFailure)

        assertEquals(VaultManager.UnlockResult.Success, vault.unlock())
        draft.save("title", "text")

        assertEquals(mapOf("title" to "text"), notes())
    }
}

package com.lumaos.pro.launcher.vault

import com.lumaos.pro.launcher.vault.core.VaultCrypto
import com.lumaos.pro.launcher.vault.core.VaultEncoding
import com.lumaos.pro.launcher.vault.core.VaultIndex
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultItemKind
import com.lumaos.pro.launcher.vault.core.VaultKeyring
import com.lumaos.pro.launcher.vault.core.VaultMetadataStore
import com.lumaos.pro.launcher.vault.core.VaultObjectStore
import com.lumaos.pro.launcher.vault.core.VaultStreamAead
import com.lumaos.pro.launcher.vault.platform.VaultManager.UnlockResult
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Files that an earlier build saved around an auto-lock.
 *
 * Their data key was wrapped with a master key that had just been wiped. They are in the
 * index, and they did not open. The first unlock with this build puts that right.
 */
class VaultWipedKeyRepairTests {

    private val vault = VaultOnDisk()
    private val manager get() = vault.manager
    private val content = ByteArray(200_000) { (it * 7).toByte() }

    @After
    fun tearDown() = vault.close()

    @Test
    fun aFileSavedUnderAWipedKeyOpensAfterTheNextUnlock() {
        vault.create()
        val masterKey = manager.session.currentKeys()!!.masterKey.copyOf()
        val healthy = manager.addNote("healthy", "text")
        manager.lock()
        vault.onLane {}
        val index = VaultMetadataStore(manager.paths, VaultMetadataStore.keyFor(masterKey))
        val broken = savedByAnEarlierBuild()
        index.commit(asAnEarlierBuildLeavesIt(index.read(vault.keyRing.vaultId)!!).withItem(broken))
        assertThrows(Exception::class.java) { VaultObjectStore(manager.paths, masterKey).unwrapDek(broken) }

        assertEquals(UnlockResult.Success, vault.unlock())

        assertArrayEquals(content, vault.read(manager.item(broken.id)!!))
        assertEquals("a healthy item is not touched", healthy, manager.item(healthy.id))
        manager.lock()
        assertEquals(UnlockResult.Success, vault.unlock())
        assertArrayEquals("and it stays that way", content, vault.read(manager.item(broken.id)!!))
    }

    @Test
    fun anItemThatIsReallyDamagedStaysAsItIs() {
        vault.create()
        val masterKey = manager.session.currentKeys()!!.masterKey
        val damaged = manager.addNote("damaged", "text").copy(wrappedDek = VaultEncoding.base64(ByteArray(48)))
        val index = asAnEarlierBuildLeavesIt(manager.index()!!).withItem(damaged)

        val checked = VaultObjectStore(manager.paths, masterKey).repairWipedKeys(index)

        assertEquals(listOf(damaged), checked.items)
        assertTrue("and is not tried at every unlock", checked.settings.objectKeysCheckedAtMs > 0L)
    }

    private fun asAnEarlierBuildLeavesIt(index: VaultIndex): VaultIndex =
        index.withSettings(index.settings.copy(objectKeysCheckedAtMs = 0L))

    /** Written out by hand, because this build refuses to do it. */
    private fun savedByAnEarlierBuild(): VaultItem {
        val wiped = ByteArray(VaultCrypto.KEY_BYTES)
        assertThrows(IllegalStateException::class.java) { VaultObjectStore(manager.paths, wiped).store(content.inputStream()) }
        val id = VaultEncoding.newId()
        val dataKey = VaultCrypto.newKey()
        manager.paths.objectFile(id).outputStream().use { VaultStreamAead.encrypt(dataKey, content.inputStream(), it) }
        val wrapped = VaultCrypto.seal(
            VaultKeyring.objectKeyWrapperKey(wiped, id),
            dataKey,
            "lumaos/vault/object-dek/v1|$id".toByteArray()
        )
        return VaultItem(
            id = id,
            kind = VaultItemKind.DOCUMENT,
            name = "report.bin",
            mimeType = "application/octet-stream",
            sizeBytes = content.size.toLong(),
            addedAtMs = 1L,
            capturedAtMs = 1L,
            folderId = null,
            dekIv = VaultEncoding.base64(wrapped.iv),
            wrappedDek = VaultEncoding.base64(wrapped.ciphertext)
        )
    }
}

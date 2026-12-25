package com.lumaos.pro.launcher.vault

import com.lumaos.pro.launcher.vault.core.VaultCrypto
import com.lumaos.pro.launcher.vault.core.VaultGuardAuthenticator
import com.lumaos.pro.launcher.vault.core.VaultKeyring
import com.lumaos.pro.launcher.vault.core.VaultPinPolicy
import com.lumaos.pro.launcher.vault.platform.VaultManager.PinChangeResult
import com.lumaos.pro.launcher.vault.platform.VaultManager.UnlockResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Replacing the PIN and the recovery key, and what a copy of the vault's files is worth.
 *
 * All of it on the real manager and real files, because the point is always the same:
 * which secrets open what is on disk afterwards.
 */
class VaultPinAndRecoveryTests {

    private val open = ArrayList<VaultOnDisk>()

    private fun vault(phone: FakePhone = FakePhone()): VaultOnDisk = VaultOnDisk(phone).also { open += it }

    /** The same files in the hands of another build or another phone. */
    private fun VaultOnDisk.openedOn(phone: FakePhone): VaultOnDisk {
        val copy = Files.createTempDirectory("vault-copy").toFile()
        root.copyRecursively(copy, overwrite = true)
        // Whoever copies the files leaves the record of wrong attempts out.
        if (phone.throttleKey !== this.phone.throttleKey) File(copy, "no_backup/vault/guard.json").delete()
        return VaultOnDisk(phone, copy).also { open += it }
    }

    private fun VaultOnDisk.samePhoneWith(pinKey: VaultGuardAuthenticator) = FakePhone(pinKey, phone.throttleKey)

    @After
    fun tearDown() = open.forEach { it.close() }

    // ------------------------------------------------------------------
    // Change PIN
    // ------------------------------------------------------------------

    @Test
    fun aChangedPinOpensTheVaultAndTheOldOneDoesNot() {
        val vault = vault()
        vault.create()

        assertEquals(PinChangeResult.Success, vault.onLane { vault.manager.changePin(VaultOnDisk.PIN, OTHER_PIN) })
        vault.manager.lock()

        assertTrue(vault.unlock(VaultOnDisk.PIN) is UnlockResult.WrongPin)
        assertEquals(UnlockResult.Success, vault.unlock(OTHER_PIN))
    }

    @Test
    fun aWrongCurrentPinChangesNothing() {
        val vault = vault()
        vault.create()

        assertEquals(PinChangeResult.WrongCurrentPin, vault.manager.changePin("90817263", OTHER_PIN))
        vault.manager.lock()

        assertEquals(UnlockResult.Success, vault.unlock())
    }

    @Test
    fun gettingInForgetsEarlierWrongPins() {
        val vault = vault()
        val code = vault.create()
        vault.manager.lock()
        repeat(4) { assertTrue(vault.unlock(OTHER_PIN) is UnlockResult.WrongPin) }
        assertTrue(vault.unlock() is UnlockResult.Throttled)

        assertEquals(UnlockResult.Success, vault.manager.unlockWithRecovery(code))

        assertEquals(0L, vault.manager.pinRetryDelayMs())
        vault.manager.lock()
        assertEquals(UnlockResult.Success, vault.unlock())
    }

    /** `keyring.json.bak` used to hold the previous wrapper, which the previous PIN still opened. */
    @Test
    fun noCopyOfAReplacedKeyStaysOnDisk() {
        val vault = vault()
        vault.create()
        val before = vault.keyRing

        vault.manager.changePin(VaultOnDisk.PIN, OTHER_PIN)
        vault.manager.replaceRecoveryKey(vault.manager.newRecoveryCode())

        val everything = vault.root.walk().filter { it.isFile }.map { it.readBytes().toString(Charsets.ISO_8859_1) }.toList()
        for (old in listOf(before.pin!!, before.recovery!!)) {
            val wrapped = VaultKeyring.toJson(before.copy(pin = old, recovery = null))
                .substringAfter("\"wrapped\"").substringAfter('"').substringBefore('"')
            assertTrue(wrapped.length > 40)
            assertFalse("a replaced key is still on disk", everything.any { it.contains(wrapped) })
        }
    }

    /** What an earlier build left behind when the PIN was changed around a lock. */
    @Test
    fun aPinThatWrapsAWipedKeyLeadsToTheRecoveryKey() {
        val vault = vault()
        val code = vault.create()
        vault.manager.lock()
        val good = vault.keyRing.pin!!
        val wiped = VaultCrypto.seal(
            VaultCrypto.pbkdf2Sha256(OTHER_PIN.toCharArray(), good.salt, good.iterations),
            ByteArray(VaultCrypto.KEY_BYTES),
            VaultKeyring.aad(VaultKeyring.PIN_SCHEME, vault.keyRing.vaultId)
        )
        val broken = good.copy(scheme = VaultKeyring.PIN_SCHEME, iv = wiped.iv, wrapped = wiped.ciphertext)
        vault.manager.paths.keyRing.writeText(VaultKeyring.toJson(vault.keyRing.copy(pin = broken)))

        assertEquals(UnlockResult.KeysInvalidated, vault.unlock(OTHER_PIN))
        assertEquals(UnlockResult.Success, vault.manager.unlockWithRecovery(code))
    }

    // ------------------------------------------------------------------
    // Recovery key
    // ------------------------------------------------------------------

    @Test
    fun aNewRecoveryKeyWorksOnlyOnceItIsConfirmed() {
        val vault = vault()
        val old = vault.create()
        val new = vault.manager.newRecoveryCode()

        // The vault locks while the new key is on the screen.
        vault.manager.lock()
        assertEquals(UnlockResult.WrongRecoveryKey, vault.manager.unlockWithRecovery(new))
        assertEquals(UnlockResult.Success, vault.manager.unlockWithRecovery(old))

        vault.manager.replaceRecoveryKey(new)
        assertTrue(vault.manager.recoveryStatus().confirmed)
        vault.manager.lock()
        assertEquals(UnlockResult.WrongRecoveryKey, vault.manager.unlockWithRecovery(old))
        assertEquals(UnlockResult.Success, vault.manager.unlockWithRecovery(new))
    }

    @Test
    fun aPinSetAfterRecoveryIsRefusedOnceTheVaultHasLocked() {
        val vault = vault()
        val code = vault.create()
        vault.manager.lock()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithRecovery(code))
        vault.idleTooLong()

        assertThrows(IllegalStateException::class.java) { vault.manager.setPinAfterRecovery(OTHER_PIN) }

        assertEquals(UnlockResult.Success, vault.manager.unlockWithRecovery(code))
        assertEquals(VaultPinPolicy.Result.Ok, vault.manager.setPinAfterRecovery(OTHER_PIN))
        vault.manager.lock()
        assertEquals(UnlockResult.Success, vault.unlock(OTHER_PIN))
    }

    // ------------------------------------------------------------------
    // The PIN is tied to the phone
    // ------------------------------------------------------------------

    /** The right PIN is not enough elsewhere, so trying every PIN is not either. */
    @Test
    fun copiedFilesDoNotOpenWithThePinOnAnotherPhone() {
        val vault = vault()
        val code = vault.create()
        assertEquals(VaultKeyring.PIN_DEVICE_SCHEME, vault.keyRing.pin!!.scheme)

        val usedPhone = FakeGuardAuthenticator.keyBytesDistinctFrom(FakeGuardAuthenticator()).apply { ensureInitialised() }
        assertTrue(vault.openedOn(FakePhone(pinKey = usedPhone)).unlock() is UnlockResult.WrongPin)
        assertEquals(UnlockResult.KeysInvalidated, vault.openedOn(FakePhone()).unlock())

        assertEquals(
            "the recovery key does not depend on the phone",
            UnlockResult.Success,
            vault.openedOn(FakePhone()).manager.unlockWithRecovery(code)
        )
    }

    @Test
    fun aLostKeystoreKeyIsNotCountedAsAWrongPin() {
        val vault = vault()
        vault.create()
        val emptied = vault.openedOn(vault.samePhoneWith(pinKey = FakeGuardAuthenticator()))

        repeat(6) { assertEquals(UnlockResult.KeysInvalidated, emptied.unlock()) }

        assertEquals(0L, emptied.manager.pinRetryDelayMs())
    }

    @Test
    fun aVaultFromBeforeIsTiedToThePhoneAtTheNextUnlock() {
        val before = vault(FakePhone(pinKey = NoKeystore))
        val code = before.create()
        before.manager.confirmRecoverySaved()
        assertEquals(VaultKeyring.PIN_SCHEME, before.keyRing.pin!!.scheme)

        val updated = before.openedOn(before.samePhoneWith(pinKey = FakeGuardAuthenticator()))
        val leftover = updated.manager.paths.oldKeyRing.apply { writeText("{}") }
        assertEquals(UnlockResult.Success, updated.unlock())

        assertEquals(VaultKeyring.PIN_DEVICE_SCHEME, updated.keyRing.pin!!.scheme)
        assertFalse("the copy that the PIN alone opens is gone", leftover.exists())
        updated.manager.lock()
        assertEquals(UnlockResult.Success, updated.unlock())
        updated.manager.lock()
        assertEquals(UnlockResult.Success, updated.manager.unlockWithRecovery(code))
    }

    /** Afterwards a phone that loses its key opens only with the recovery key, so that has to exist on paper. */
    @Test
    fun aVaultWithoutAConfirmedRecoveryKeyIsLeftAsItIs() {
        val before = vault(FakePhone(pinKey = NoKeystore))
        before.create()

        val updated = before.openedOn(before.samePhoneWith(pinKey = FakeGuardAuthenticator()))
        assertEquals(UnlockResult.Success, updated.unlock())

        assertEquals(VaultKeyring.PIN_SCHEME, updated.keyRing.pin!!.scheme)
    }

    /** A Keystore that answers differently every time would lock the owner out. */
    @Test
    fun anUnreliableKeystoreIsNotUsed() {
        val vault = vault(FakePhone(pinKey = object : VaultGuardAuthenticator by FakeGuardAuthenticator() {
            private var calls = 0
            override fun sign(data: ByteArray): ByteArray = ByteArray(32) { (calls + it).toByte() }.also { calls++ }
        }))
        vault.create()

        assertEquals(VaultKeyring.PIN_SCHEME, vault.keyRing.pin!!.scheme)
        vault.manager.lock()
        assertEquals(UnlockResult.Success, vault.unlock())
    }

    /** A phone without a usable Keystore, which is also what every build before this one amounts to. */
    private object NoKeystore : VaultGuardAuthenticator {
        override fun isInitialised() = false
        override fun ensureInitialised() = Unit
        override fun sign(data: ByteArray): ByteArray? = null
        override fun verify(data: ByteArray, tag: ByteArray) = false
    }

    private companion object {
        const val OTHER_PIN = "73920518"
    }
}

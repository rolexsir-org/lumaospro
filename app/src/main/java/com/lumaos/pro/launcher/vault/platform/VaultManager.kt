package com.lumaos.pro.launcher.vault.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lumaos.pro.launcher.core.util.LumaLog
import com.lumaos.pro.launcher.vault.core.VaultAutoLock
import com.lumaos.pro.launcher.vault.core.VaultBackup
import com.lumaos.pro.launcher.vault.core.VaultCrypto
import com.lumaos.pro.launcher.vault.core.VaultCryptoException
import com.lumaos.pro.launcher.vault.core.VaultDeviceKeyException
import com.lumaos.pro.launcher.vault.core.VaultEncoding
import com.lumaos.pro.launcher.vault.core.VaultEventType
import com.lumaos.pro.launcher.vault.core.VaultFiles
import com.lumaos.pro.launcher.vault.core.VaultGuardAuthenticator
import com.lumaos.pro.launcher.vault.core.VaultConcealment
import com.lumaos.pro.launcher.vault.core.HiddenApp
import com.lumaos.pro.launcher.vault.core.VaultHiddenApp
import com.lumaos.pro.launcher.vault.core.VaultIndex
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultItemKind
import com.lumaos.pro.launcher.vault.core.VaultKeyFile
import com.lumaos.pro.launcher.vault.core.VaultKeyring
import com.lumaos.pro.launcher.vault.core.VaultLockedException
import com.lumaos.pro.launcher.vault.core.VaultMetadataStore
import com.lumaos.pro.launcher.vault.core.VaultObjectReader
import com.lumaos.pro.launcher.vault.core.VaultObjectStore
import com.lumaos.pro.launcher.vault.core.VaultPaths
import com.lumaos.pro.launcher.vault.core.VaultPinPolicy
import com.lumaos.pro.launcher.vault.core.VaultRecoveryCode
import com.lumaos.pro.launcher.vault.core.VaultSession
import com.lumaos.pro.launcher.vault.core.VaultUnlockGuard
import com.lumaos.pro.launcher.vault.core.VaultWrappedKey
import com.lumaos.pro.launcher.vault.core.VaultWrongRecoveryKeyException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import kotlinx.coroutines.flow.update

/**
 * The single entry point to LumaOS Vault.
 *
 * Everything the UI can do goes through this class, which keeps four invariants
 * in one place instead of spread over seven screens:
 *
 *  1. **No key, no data.** Every read and write requires an unlocked
 *     [VaultSession]; locking drops the derived stores, so a stale screen cannot
 *     decrypt anything even if it is still on the back stack.
 *  2. **Commit order.** Object payloads are verified and synced before the index
 *     that references them is written; deletions remove the index entry first and
 *     the payload afterwards. A crash can leave an unreferenced encrypted file
 *     (swept later), never a reference to nothing.
 *  3. **Honest state.** Backup status, biometric status and recovery status are
 *     derived from what is actually on disk and in the Keystore, never cached as
 *     an optimistic flag.
 *  4. **A lock waits for nothing and damages nothing.** Every way to lock goes
 *     through [VaultSession], which takes the keys away at once. Work that is already
 *     running, or was handed to [accept], finishes with the keys it started with, and
 *     only then are the bytes wiped. Writes are serialised on this object; nothing
 *     that only reads waits for them, so the main thread never waits for an import.
 *
 * Long operations (importing, exporting, backing up) run on [ioExecutor] and are
 * exposed as blocking calls: Vault's activities own their lifecycle and post the
 * results back to the main thread explicitly, so no coroutine scope outlives a
 * screen that has been finished.
 */
class VaultManager(
    private val context: Context,
    /** Ties the PIN to this phone. Tests on a JVM pass their own keys: there is no Keystore there. */
    private val pinKey: VaultGuardAuthenticator = VaultGuardSigner(VaultGuardSigner.PIN_KEY_ALIAS),
    /**
     * Authenticates the retry throttle with a non-exportable Keystore HMAC.
     *
     * The record stays readable before unlock (it must be), but it can no longer be
     * edited or deleted to reset the delay: the signer's Keystore entry outlives the
     * file and is the witness that turns "missing" into "removed".
     */
    private val guardSigner: VaultGuardAuthenticator = VaultGuardSigner()
) {

    companion object {
        /** Everything private lives here; `noBackupFilesDir` is never backed up. */
        const val VAULT_DIR = "vault"

        const val PREFS = "lumaos_vault"

        /** Hard cap for in-memory note reading; keeps a huge body off the heap. */
        const val MAX_TEXT_BYTES = 2L * 1024 * 1024

        /** Best-effort guess for imported files, used for icons and viewers. */
        fun kindForMime(mimeType: String, name: String): VaultItemKind {
            val lower = mimeType.lowercase()
            val extension = name.substringAfterLast('.', "").lowercase()
            return when {
                lower.startsWith("image/") -> VaultItemKind.IMAGE
                lower.startsWith("video/") -> VaultItemKind.VIDEO
                lower.startsWith("audio/") -> VaultItemKind.AUDIO
                lower == "application/pdf" -> VaultItemKind.SCAN
                lower.startsWith("text/") -> VaultItemKind.DOCUMENT
                extension in setOf("jpg", "jpeg", "png", "webp", "heic", "gif") -> VaultItemKind.IMAGE
                extension in setOf("mp4", "webm", "mkv", "3gp", "mov") -> VaultItemKind.VIDEO
                extension in setOf("m4a", "mp3", "ogg", "opus", "wav", "aac") -> VaultItemKind.AUDIO
                extension == "pdf" -> VaultItemKind.SCAN
                else -> VaultItemKind.DOCUMENT
            }
        }

        /** MIME type for a captured object when the platform does not supply one. */
        fun mimeFor(kind: VaultItemKind, fallbackName: String): String = when (kind) {
            VaultItemKind.IMAGE -> "image/jpeg"
            VaultItemKind.VIDEO -> "video/mp4"
            VaultItemKind.AUDIO -> "audio/mp4"
            VaultItemKind.NOTE -> "text/plain"
            VaultItemKind.SCAN -> "application/pdf"
            else -> if (fallbackName.endsWith(".pdf")) "application/pdf" else "application/octet-stream"
        }
    }

    val paths = VaultPaths(File(context.noBackupFilesDir, VAULT_DIR))
    val session = VaultSession()
    private val keyGuard = VaultDeviceKeyGuard(context)

    private val guard = VaultUnlockGuard(paths.guard, guardSigner) { readKeyFile()?.vaultId }

    /**
     * Device-bound mirror of the hidden-app list, readable before authentication.
     *
     * The encrypted index below is authoritative; this is a derived copy the
     * launcher can consult at boot. It is written on every change and rebuilt on
     * every unlock, so it cannot drift.
     */
    private val concealment = VaultConcealmentStore(context, paths)

    /** Single background lane: vault writes are serialised by design. */
    val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "lumaos-vault").apply { priority = Thread.NORM_PRIORITY - 1 }
    }

    /** The open vault. Its keys decide whether it still is: see [openVault]. */
    private val unlocked = AtomicReference<Unlocked?>(null)

    /** The vault this thread is working for, so that what it calls keeps using the same one. */
    private val mine = ThreadLocal<Unlocked>()
    private val acceptedCount = AtomicInteger()

    init {
        // The first listener, so that everything derived from the keys is gone before
        // any screen hears about the lock - whoever asked for it.
        session.addListener(object : VaultSession.Listener {
            override fun onLocked(reason: VaultSession.LockReason) = forgetOpenVault()
        })
    }

    /**
     * Ticks whenever the set of hidden apps can have changed.
     *
     * The launcher's drawer is a ViewModel-scoped flow, so it cannot poll; it maps
     * this counter to [hiddenComponentKeys]. Emitting on unlock, lock, hide and
     * restore covers every transition, and the counter carries no content itself.
     */
    private val _hiddenAppsRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val hiddenAppsRevision: kotlinx.coroutines.flow.StateFlow<Long> = _hiddenAppsRevision

    private fun bumpHiddenApps() {
        _hiddenAppsRevision.update { it + 1 }
    }

    /**
     * Republishes the hidden-app set after a change: bumps the revision the drawer
     * observes and rewrites the device-bound mirror the launcher reads at boot.
     *
     * The mirror write is best-effort *by design*: the Vault index has already been
     * committed at this point, so a failed mirror write cannot lose the selection -
     * it only means the pre-unlock drawer is one edit stale until the next unlock
     * rebuilds it. Failing the user's "hide" because a Keystore call hiccuped would
     * be worse, so the outcome is logged and the next unlock repairs it.
     */
    private fun publishHiddenApps() {
        bumpHiddenApps()
        mirrorHiddenApps()
    }

    /** Rebuilds the device-bound mirror from the authoritative index. */
    @Synchronized
    private fun mirrorHiddenApps() {
        val current = openVault() ?: return
        val entries = current.index.settings.hiddenApps.map {
            VaultConcealment.Entry(it.packageName, it.className, it.userSerial, it.label)
        }
        concealment.write(current.vaultId, entries)
    }

    /**
     * The hidden-app selection as the launcher may see it **before** authentication.
     *
     * This is the fix for "hidden apps are visible after a reboot": after a reboot
     * there is no master key, so [hiddenComponentKeys] is empty, and the drawer used
     * to show everything. This reads the sealed, device-bound mirror instead.
     *
     * Never throws; a vault that has never hidden anything reports an empty set.
     */
    fun concealedComponentKeys(): Set<String> = concealment.load(currentVaultId()).keys

    /** Richer form of [concealedComponentKeys] for the Vault's own status UI. */
    fun concealmentState(): VaultConcealment.State = concealment.load(currentVaultId())

    /**
     * The vault id, if a key ring exists.
     *
     * Read from `keyring.json` (wrapped key material only), which is available
     * before unlock because the PIN has to be verified against it.
     */
    private fun currentVaultId(): String? = readKeyFile()?.vaultId

    /** A lock happened while the index could still be written; record it next time. */
    @Volatile
    private var pendingLockEvent = false

    /** Derived state that exists only while the vault is open. */
    private class Unlocked(
        val keys: VaultSession.Keys,
        val metadata: VaultMetadataStore,
        val objects: VaultObjectStore,
        @Volatile var index: VaultIndex
    ) {
        val vaultId: String get() = keys.vaultId
        val masterKey: ByteArray get() = keys.masterKey
    }

    // ------------------------------------------------------------------
    // Using the open vault
    // ------------------------------------------------------------------

    /**
     * The vault the caller may use, or null while it is locked.
     *
     * The last case is work that began, or was accepted, before a lock: it may finish
     * with the vault it started with.
     */
    private fun openVault(): Unlocked? {
        val own = mine.get()
        return own?.takeUnless { it.keys.isDestroyed }
            ?: unlocked.get()?.takeUnless { it.keys.isDestroyed }
            ?: own
    }

    /**
     * Runs [work] with the open vault and keeps its keys intact until that is done.
     *
     * Throws [VaultLockedException] when the vault is locked, so nothing is ever
     * written with keys that are gone.
     */
    private inline fun <T> withOpenVault(work: (Unlocked) -> T): T {
        val current = openVault() ?: throw VaultLockedException()
        if (!current.keys.hold()) throw VaultLockedException()
        try {
            if (current.keys.isDestroyed) {
                // Locked meanwhile. The vault may have been opened, changed and locked
                // again since: continue from what is on disk, not from memory.
                current.index = current.metadata.read(current.vaultId) ?: throw VaultLockedException()
            }
            return workingFor(current) { work(current) }
        } finally {
            current.keys.release()
        }
    }

    private inline fun <T> workingFor(vault: Unlocked, work: () -> T): T {
        val before = mine.get()
        mine.set(vault)
        try {
            return work()
        } finally {
            if (before == null) mine.remove() else mine.set(before)
        }
    }

    /**
     * Queues work that a lock must not stop.
     *
     * For everything the user has asked for that would otherwise be lost: a note, a
     * recording, a photo. The keys are held from this call on, not from when the work
     * starts, because it can be waiting behind a long import when the vault locks.
     *
     * Throws [VaultLockedException] when the vault is already locked.
     */
    fun accept(work: () -> Unit) {
        val current = openVault()
        if (current == null || !current.keys.hold()) throw VaultLockedException()
        acceptedCount.incrementAndGet()
        ioExecutor.execute {
            try {
                workingFor(current) {
                    runCatching(work).onFailure { LumaLog.e("Vault work failed: ${it.javaClass.simpleName}") }
                }
            } finally {
                acceptedCount.decrementAndGet()
                current.keys.release()
            }
        }
    }

    /** True while work handed to [accept] is waiting or running. An unlock comes after it. */
    val isSaving: Boolean get() = acceptedCount.get() > 0

    // ------------------------------------------------------------------
    // Status
    // ------------------------------------------------------------------

    data class BackupState(
        val kind: Kind,
        val lastSuccessAtMs: Long,
        val pending: Boolean,
        val destinationLabel: String?
    ) {
        enum class Kind {
            /** No destination chosen yet. */
            NOT_CONFIGURED,
            /** Latest backup completed and verified; nothing changed since. */
            PROTECTED,
            /** Recent changes are not yet in a verified backup. */
            PENDING,
            /** The last attempt failed; the reason is in the security log. */
            FAILED,
            /** A destination was chosen but cannot be written to any more. */
            DESTINATION_LOST
        }
    }

    data class Status(
        val vaultCreated: Boolean,
        val unlocked: Boolean,
        val autoLock: VaultAutoLock,
        val lockOnLeave: Boolean,
        val biometricEnabled: Boolean,
        val biometricAvailability: VaultDeviceKeyGuard.Availability,
        /** A wrapper exists but the Keystore key behind it is gone. */
        val biometricNeedsSetup: Boolean,
        val recoveryConfigured: Boolean,
        val recoveryConfirmed: Boolean,
        val itemCount: Int,
        val storageBytes: Long
    )

    fun isVaultCreated(): Boolean = paths.exists()

    /** Snapshot for screens that are already unlocked. */
    fun status(): Status {
        val keyFile = readKeyFile()
        val index = index()
        val biometricWrapper = keyFile?.biometric
        return Status(
            vaultCreated = keyFile != null,
            unlocked = session.isUnlocked,
            autoLock = index?.settings?.autoLock ?: VaultAutoLock.DEFAULT,
            lockOnLeave = index?.settings?.lockOnLeave ?: false,
            biometricEnabled = index?.settings?.biometricEnabled ?: false,
            biometricAvailability = keyGuard.availability(),
            biometricNeedsSetup = keyFile?.biometric != null && keyGuard.isInvalidated(biometricWrapper?.keystoreAlias),
            recoveryConfigured = keyFile?.recovery != null,
            recoveryConfirmed = (index?.settings?.recoveryConfirmedAtMs ?: 0L) > 0L,
            itemCount = index?.items?.size ?: 0,
            storageBytes = paths.objectBytes() + if (paths.metadata.isFile) paths.metadata.length() else 0L
        )
    }

    fun backupState(): BackupState {
        val backup = index()?.settings?.backup ?: run {
            // Locked: the destination choice is not secret but lives in the
            // encrypted index, so "not configured" is the honest answer.
            return BackupState(BackupState.Kind.NOT_CONFIGURED, 0L, false, null)
        }
        val destination = backup.destinationUri
        return when {
            destination == null -> BackupState(BackupState.Kind.NOT_CONFIGURED, 0L, false, null)
            !hasDestinationPermission(destination) ->
                BackupState(BackupState.Kind.DESTINATION_LOST, backup.lastSuccessAtMs, true, backup.destinationLabel)
            backup.lastFailure != null && backup.lastSuccessAtMs == 0L ->
                BackupState(BackupState.Kind.FAILED, 0L, true, backup.destinationLabel)
            backup.lastFailure != null && backup.pendingSinceMs > 0 ->
                BackupState(BackupState.Kind.FAILED, backup.lastSuccessAtMs, true, backup.destinationLabel)
            backup.pendingSinceMs > 0L || backup.lastSuccessAtMs == 0L ->
                BackupState(BackupState.Kind.PENDING, backup.lastSuccessAtMs, true, backup.destinationLabel)
            backup.lastVerified ->
                BackupState(BackupState.Kind.PROTECTED, backup.lastSuccessAtMs, false, backup.destinationLabel)
            else -> BackupState(BackupState.Kind.PENDING, backup.lastSuccessAtMs, true, backup.destinationLabel)
        }
    }

    // ------------------------------------------------------------------
    // Creation
    // ------------------------------------------------------------------

    sealed class CreateResult {
        data class Success(val recoveryCode: String, val vaultId: String) : CreateResult()
        data class InvalidPin(val reason: VaultPinPolicy.Reason) : CreateResult()
        data object AlreadyExists : CreateResult()
        data class Failed(val message: String) : CreateResult()
    }

    /**
     * Creates a brand-new vault with its own independent master key.
     *
     * The recovery key is generated here, shown once by the caller and never
     * stored in plaintext: only its wrapping of the master key is persisted. The
     * caller must make the user confirm they wrote it down (see
     * [confirmRecoverySaved]) before the vault is treated as safe to use.
     */
    /**
     * Creates a vault from PIN characters.
     *
     * The `CharArray` overload exists so the lock screen never has to build an
     * immutable `String` of the user's PIN: a `String` cannot be wiped, a character
     * array can. The caller keeps ownership and is expected to zero it.
     */
    @Synchronized
    fun createVault(pin: CharArray, biometricEnabled: Boolean): CreateResult {
        if (isVaultCreated()) return CreateResult.AlreadyExists
        when (val validation = VaultPinPolicy.validate(pin)) {
            is VaultPinPolicy.Result.Rejected -> return CreateResult.InvalidPin(validation.reason)
            VaultPinPolicy.Result.Ok -> Unit
        }
        val locksSeen = session.lockCount
        return try {
            paths.ensureDirectories()
            paths.clearStaging()
            val vaultId = VaultEncoding.newId()
            val masterKey = VaultKeyring.newMasterKey()
            val recoverySecret = VaultRecoveryCode.generate()
            // Calibrated per device so a low-end phone does not spend two seconds
            // per unlock while a fast one is not left with a cheap KDF.
            val iterations = calibratedIterations()
            val keyFile = VaultKeyFile(
                vaultId = vaultId,
                createdAtMs = System.currentTimeMillis(),
                pin = VaultKeyring.wrapWithPin(masterKey, pin, vaultId, iterations = iterations, deviceKey = pinKey),
                recovery = VaultKeyring.wrapWithRecovery(masterKey, recoverySecret, vaultId),
                biometric = null
            )
            writeKeyFile(keyFile)
            val metadata = VaultMetadataStore(paths, VaultMetadataStore.keyFor(masterKey))
            val seeded = metadata.commit(VaultIndex.empty(vaultId).withEvent(VaultEventType.CREATED))
            val keys = VaultSession.Keys(masterKey, vaultId, onWiped = metadata::destroy)
            publish(Unlocked(keys, metadata, VaultObjectStore(paths, masterKey), seeded), locksSeen)
            // A brand-new vault gets a clean throttle record: this is the *only*
            // path allowed to reset the failure counter unconditionally, and it
            // needs the vault to have just been created. Deleting guard.json by hand
            // does not go through here and is reported as a deletion instead.
            runCatching { guard.resetForNewVault() }
                .onFailure { LumaLog.e("Throttle record could not be initialised", it) }
            // Nothing is hidden in a new vault; drop any mirror left by a previous one.
            runCatching { concealment.clear() }
            bumpHiddenApps()
            LumaLog.i("Vault created") // never logs identifiers or content
            CreateResult.Success(VaultRecoveryCode.format(recoverySecret), vaultId).also {
                VaultCrypto.zeroize(recoverySecret)
            }
        } catch (e: Exception) {
            LumaLog.e("Vault creation failed: ${e.javaClass.simpleName}")
            CreateResult.Failed(userMessage(e))
        }
    }

    /** Convenience overload; the String's characters are copied and wiped again. */
    @Synchronized
    fun createVault(pin: String, biometricEnabled: Boolean): CreateResult {
        val chars = pin.toCharArray()
        return try {
            createVault(chars, biometricEnabled)
        } finally {
            chars.fill('\u0000')
        }
    }

    /** Records that the user confirmed they stored the recovery key. */
    @Synchronized
    fun confirmRecoverySaved() = withOpenVault { current ->
        val index = current.index.withSettings(
            current.index.settings.copy(recoveryConfirmedAtMs = System.currentTimeMillis())
        )
        commit(current, index)
    }

    // ------------------------------------------------------------------
    // Unlock
    // ------------------------------------------------------------------

    sealed class UnlockResult {
        data object Success : UnlockResult()
        data class WrongPin(val failures: Int, val retryAfterMs: Long) : UnlockResult()
        data class Throttled(val retryAfterMs: Long) : UnlockResult()
        data object NoPinConfigured : UnlockResult()
        data object WrongRecoveryKey : UnlockResult()

        /** This way in no longer works, whatever is entered. The recovery key still does. */
        data object KeysInvalidated : UnlockResult()

        /** Correct, but the vault was told to lock while this was being checked. */
        data object LockedMeanwhile : UnlockResult()
        data class Failed(val message: String) : UnlockResult()
    }

    /** Milliseconds the caller must wait before another PIN attempt is allowed. */
    fun pinRetryDelayMs(): Long = guard.state().remainingDelayMs(System.currentTimeMillis())

    /**
     * The throttle record's integrity, for the Security screen and diagnostics.
     *
     * Exposed so the app can *say* that the record was damaged, removed or edited
     * instead of only refusing attempts. Like every read of the guard, it persists
     * the deletion penalty if the record has been removed (see
     * [VaultUnlockGuard.state]); the Security screen is reached after a successful
     * unlock, where the record has just been rewritten, so in practice this is a
     * pure read.
     */
    fun throttleState(): VaultUnlockGuard.State = guard.state()

    /**
     * Verifies a PIN.
     *
     * The characters are used in place and not copied: the caller owns the array and
     * the UI wipes it as soon as this returns. Nothing derived from the PIN is
     * cached - the only value kept across calls is the calibrated iteration *count*.
     *
     * @param locksSeen [VaultSession.lockCount] when the user asked. The check can wait
     *   behind a save, and a screen that went off meanwhile must stay locked.
     */
    @Synchronized
    fun unlockWithPin(pin: CharArray, locksSeen: Long = session.lockCount): UnlockResult {
        val now = System.currentTimeMillis()
        val state = guard.state(now)
        if (state.isThrottled(now)) return UnlockResult.Throttled(state.remainingDelayMs(now))
        val keyFile = readKeyFile() ?: return UnlockResult.Failed("Vault is not set up")
        val wrapper = keyFile.pin ?: return UnlockResult.NoPinConfigured
        val masterKey = try {
            VaultKeyring.unwrapWithPin(wrapper, pin, keyFile.vaultId, pinKey)
        } catch (e: VaultCryptoException) {
            val failed = guard.recordFailure(now)
            return UnlockResult.WrongPin(failed.failures, failed.remainingDelayMs(now))
        } catch (e: VaultDeviceKeyException) {
            // No PIN can be checked without that key, so this is not a wrong guess.
            return UnlockResult.KeysInvalidated
        } catch (e: Exception) {
            return UnlockResult.Failed(userMessage(e))
        }
        // An earlier build could change the PIN with a master key that a lock had just
        // wiped. Such a wrapper opens, but not onto anything.
        if (masterKey.all { it == 0.toByte() }) return UnlockResult.KeysInvalidated
        val result = completeUnlock(keyFile, masterKey, VaultEventType.UNLOCKED_PIN, locksSeen)
        if (result == UnlockResult.Success) tieToThisPhone(wrapper, pin)
        return result
    }

    /**
     * Upgrades a PIN wrapper written before [VaultKeyring.PIN_DEVICE_SCHEME].
     *
     * Not before the user has confirmed the recovery key: a phone that loses its
     * Keystore key can only be opened with that one afterwards.
     */
    private fun tieToThisPhone(wrapper: VaultWrappedKey, pin: CharArray) {
        if (wrapper.scheme == VaultKeyring.PIN_DEVICE_SCHEME) return
        runCatching {
            withOpenVault { current ->
                if (current.index.settings.recoveryConfirmedAtMs == 0L) return
                val tied = VaultKeyring.wrapWithPin(
                    current.masterKey,
                    pin,
                    current.vaultId,
                    iterations = wrapper.iterations,
                    deviceKey = pinKey
                )
                if (tied.scheme == VaultKeyring.PIN_DEVICE_SCHEME) updateKeyFile { it.copy(pin = tied) }
            }
        }.onFailure { LumaLog.e("Vault could not be tied to this phone: ${it.javaClass.simpleName}") }
    }

    /** Convenience overload for callers that already hold a String. */
    @Synchronized
    fun unlockWithPin(pin: String): UnlockResult {
        val chars = pin.toCharArray()
        return try {
            unlockWithPin(chars)
        } finally {
            chars.fill('\u0000')
        }
    }

    /**
     * Unlocks with the recovery key.
     *
     * Works with no PIN, no biometrics and no Keystore state, which is why it is
     * the documented path after a forgotten PIN, a wiped biometric enrolment or a
     * restored backup on a new phone. A successful recovery unlock must be
     * followed by [setPinAfterRecovery] so the vault again has a device-local PIN.
     */
    @Synchronized
    fun unlockWithRecovery(code: String, locksSeen: Long = session.lockCount): UnlockResult {
        val keyFile = readKeyFile() ?: return UnlockResult.Failed("Vault is not set up")
        val masterKey = unwrapWithRecovery(keyFile, code) ?: return UnlockResult.WrongRecoveryKey
        return completeUnlock(keyFile, masterKey, VaultEventType.UNLOCKED_RECOVERY, locksSeen)
    }

    /** The master key, or null when [code] does not open it. */
    private fun unwrapWithRecovery(keyFile: VaultKeyFile, code: String): ByteArray? {
        val wrapper = keyFile.recovery ?: return null
        val secret = VaultRecoveryCode.parse(code) ?: return null
        return try {
            VaultKeyring.unwrapWithRecovery(wrapper, secret, keyFile.vaultId)
        } catch (e: VaultCryptoException) {
            null
        } finally {
            VaultCrypto.zeroize(secret)
        }
    }

    /** After a recovery unlock the vault has no usable PIN; set one now. */
    @Synchronized
    fun setPinAfterRecovery(pin: CharArray): VaultPinPolicy.Result {
        val validation = VaultPinPolicy.validate(pin)
        if (validation is VaultPinPolicy.Result.Rejected) return validation
        withOpenVault { current -> replacePin(current, pin) }
        return VaultPinPolicy.Result.Ok
    }

    /** Wraps the master key of [current] under a new PIN. The caller has validated it. */
    private fun replacePin(current: Unlocked, pin: CharArray) {
        val wrapper = VaultKeyring.wrapWithPin(
            current.masterKey,
            pin,
            current.vaultId,
            iterations = calibratedIterations(),
            deviceKey = pinKey
        )
        updateKeyFile { it.copy(pin = wrapper) }
        // The new PIN is in force from here on. Failing to log that is not a failed change.
        runCatching { commit(current, current.index.withEvent(VaultEventType.PIN_CHANGED)) }
    }

    /** Convenience overload for callers that already hold a String. */
    @Synchronized
    fun setPinAfterRecovery(pin: String): VaultPinPolicy.Result {
        val chars = pin.toCharArray()
        return try {
            setPinAfterRecovery(chars)
        } finally {
            chars.fill('\u0000')
        }
    }

    private fun completeUnlock(
        keyFile: VaultKeyFile,
        masterKey: ByteArray,
        event: VaultEventType,
        locksSeen: Long
    ): UnlockResult {
        val opened = try {
            openIndex(keyFile, masterKey, event) ?: return UnlockResult.Failed("Vault data is missing")
        } catch (e: Exception) {
            return UnlockResult.Failed(userMessage(e))
        }
        return if (enter(opened, locksSeen)) UnlockResult.Success else UnlockResult.LockedMeanwhile
    }

    /**
     * Proves [masterKey] against the index on disk and builds what hangs on it.
     *
     * Owns the key from here on, and wipes it on failure. Null when there is no index.
     * The vault is not open yet: that is [publish].
     */
    private fun openIndex(keyFile: VaultKeyFile, masterKey: ByteArray, event: VaultEventType): Unlocked? {
        val metadata = VaultMetadataStore(paths, VaultMetadataStore.keyFor(masterKey))
        val objects = VaultObjectStore(paths, masterKey)
        val keys = VaultSession.Keys(masterKey, keyFile.vaultId, onWiped = metadata::destroy)
        var opened: Unlocked? = null
        try {
            var index = metadata.read(keyFile.vaultId) ?: return null
            if (pendingLockEvent) index = index.withEvent(VaultEventType.LOCKED)
            index = objects.repairWipedKeys(index)
            opened = Unlocked(keys, metadata, objects, metadata.commit(index.withEvent(event)))
            pendingLockEvent = false
            return opened
        } finally {
            if (opened == null) keys.destroy()
        }
    }

    /**
     * The last steps of every way in. False when a lock was requested after [locksSeen]:
     * then the vault stays locked and the keys are wiped.
     */
    private fun enter(opened: Unlocked, locksSeen: Long): Boolean {
        // The right key was given, so earlier wrong attempts no longer count.
        guard.recordSuccess()
        // Before the vault opens, because this has to be right even if it does not: the
        // drawer hides apps by the mirror for as long as the vault is locked.
        workingFor(opened) {
            // The old launcher-level Hide Apps list becomes Vault data exactly once.
            // A failure here must not stop an otherwise valid unlock: the legacy
            // preference is still there and the migration retries next time.
            runCatching { completeLegacyHiddenAppMigration() }
                .onFailure { LumaLog.e("Legacy hidden-app import did not complete", it) }
            // The encrypted index is authoritative. Rebuild the device-bound mirror
            // from it now, while we hold the key, so a mirror that was lost, damaged,
            // written by an older build, or left stale by an interrupted write is
            // correct again for the next reboot.
            runCatching { mirrorHiddenApps() }
                .onFailure { LumaLog.e("Hidden-app mirror could not be rebuilt", it) }
        }
        // Anything left in staging belongs to an operation that died with the
        // process; it is never the only copy of anything.
        paths.clearStaging()
        runCatching { VaultFiles.shred(paths.oldKeyRing) }
        runCatching { opened.objects.sweepOrphans(opened.index) }
        return publish(opened, locksSeen).also { bumpHiddenApps() }
    }

    private fun publish(opened: Unlocked, locksSeen: Long): Boolean {
        val settings = opened.index.settings
        session.configure(settings.autoLock, settings.lockOnLeave)
        // Set first: whoever hears that the session is open reads the index next.
        unlocked.set(opened)
        if (session.unlock(opened.keys, locksSeen)) return true
        unlocked.compareAndSet(opened, null)
        opened.keys.destroy()
        pendingLockEvent = true
        return false
    }

    // ------------------------------------------------------------------
    // Lock
    // ------------------------------------------------------------------

    /**
     * Locks the vault and hides all content.
     *
     * Returns at once, also while something is being saved: see [VaultSession.Keys].
     */
    fun lock(reason: VaultSession.LockReason = VaultSession.LockReason.USER) = session.lock(reason)

    /** Runs on every lock, whoever asked for it, on the thread that asked. */
    private fun forgetOpenVault() {
        val closed = unlocked.get()
        // An unlock can already have put a new vault here; that one stays.
        if (closed != null && closed.keys.isDestroyed) unlocked.compareAndSet(closed, null)
        // Locking happens on the main thread (screen-off, activity stop), so no
        // disk write is allowed here. The event is queued and committed with the
        // next unlock instead, which costs nothing and cannot block the UI.
        pendingLockEvent = true
        bumpHiddenApps()
        VaultMediaCache.clear()
        // Staging can hold the recording that is being encrypted right now, or one that
        // is next in line. Saves go first; what is left after them is nobody's.
        runCatching { ioExecutor.execute { clearStagingAfterLock() } }
    }

    @Synchronized
    private fun clearStagingAfterLock() {
        if (!session.isUnlocked) paths.clearStaging()
    }

    // ------------------------------------------------------------------
    // PIN and recovery management
    // ------------------------------------------------------------------

    sealed class PinChangeResult {
        data object Success : PinChangeResult()
        data object WrongCurrentPin : PinChangeResult()
        data class InvalidNewPin(val reason: VaultPinPolicy.Reason) : PinChangeResult()
        data class Failed(val message: String) : PinChangeResult()
    }

    /**
     * Changes the PIN by re-wrapping the master key.
     *
     * No stored object is touched: the master key is unchanged, so a PIN change is
     * a single 32-byte authenticated rewrite regardless of how many gigabytes the
     * vault holds.
     */
    @Synchronized
    fun changePin(currentPin: CharArray, newPin: CharArray): PinChangeResult {
        when (val validation = VaultPinPolicy.validate(newPin)) {
            is VaultPinPolicy.Result.Rejected -> return PinChangeResult.InvalidNewPin(validation.reason)
            VaultPinPolicy.Result.Ok -> Unit
        }
        return try {
            withOpenVault { current ->
                val keyFile = readKeyFile() ?: return PinChangeResult.Failed("Vault is not set up")
                keyFile.pin?.let { existing ->
                    // The unwrapped copy of the master key only proves the current PIN, so
                    // it is destroyed immediately instead of being handed to a session.
                    val verified = try {
                        VaultKeyring.unwrapWithPin(existing, currentPin, keyFile.vaultId, pinKey)
                    } catch (e: VaultCryptoException) {
                        return PinChangeResult.WrongCurrentPin
                    }
                    VaultCrypto.zeroize(verified)
                }
                replacePin(current, newPin)
            }
            PinChangeResult.Success
        } catch (e: Exception) {
            PinChangeResult.Failed(userMessage(e))
        }
    }

    /** Convenience overload for callers that already hold Strings. */
    @Synchronized
    fun changePin(currentPin: String, newPin: String): PinChangeResult {
        val currentChars = currentPin.toCharArray()
        val newChars = newPin.toCharArray()
        return try {
            changePin(currentChars, newChars)
        } finally {
            currentChars.fill('\u0000')
            newChars.fill('\u0000')
        }
    }

    data class RecoveryStatus(
        val configured: Boolean,
        val confirmed: Boolean,
        val createdAtMs: Long,
        val rotatedAtMs: Long
    )

    fun recoveryStatus(): RecoveryStatus {
        val keyFile = readKeyFile()
        val settings = index()?.settings
        return RecoveryStatus(
            configured = keyFile?.recovery != null,
            confirmed = (settings?.recoveryConfirmedAtMs ?: 0L) > 0L,
            createdAtMs = keyFile?.recovery?.createdAtMs ?: 0L,
            rotatedAtMs = settings?.recoveryRotatedAtMs ?: 0L
        )
    }

    /**
     * A new recovery key to show to the user. It opens nothing until
     * [replaceRecoveryKey].
     */
    fun newRecoveryCode(): String {
        val secret = VaultRecoveryCode.generate()
        return try {
            VaultRecoveryCode.format(secret)
        } finally {
            VaultCrypto.zeroize(secret)
        }
    }

    /**
     * Makes [code] the recovery key by re-wrapping the same master key under it.
     *
     * Call it once the user has confirmed that the new key is written down. It is shown
     * only once and the vault can lock while it is on the screen, so replacing the old
     * key any earlier could leave the user with none that works.
     *
     * The old recovery key stops opening *this* vault immediately. Backups made
     * before the rotation keep their own wrapped copy of the master key, so they
     * still need the *previous* recovery key - the UI says so explicitly rather
     * than implying that rotation retroactively protects old backups.
     */
    @Synchronized
    fun replaceRecoveryKey(code: String) = withOpenVault { current ->
        val secret = requireNotNull(VaultRecoveryCode.parse(code)) { "Not a recovery key" }
        val wrapper = try {
            VaultKeyring.wrapWithRecovery(current.masterKey, secret, current.vaultId)
        } finally {
            VaultCrypto.zeroize(secret)
        }
        updateKeyFile { it.copy(recovery = wrapper) }
        val now = System.currentTimeMillis()
        commit(
            current,
            current.index.withSettings(
                current.index.settings.copy(recoveryRotatedAtMs = now, recoveryConfirmedAtMs = now)
            ).withEvent(VaultEventType.RECOVERY_ROTATED)
        )
    }

    // ------------------------------------------------------------------
    // Biometrics
    // ------------------------------------------------------------------

    fun biometricAvailability(): VaultDeviceKeyGuard.Availability = keyGuard.availability()

    fun isBiometricEnabled(): Boolean = readKeyFile()?.biometric != null &&
        index()?.settings?.biometricEnabled != false

    /** True when the wrapper survived but the Keystore key did not. */
    fun biometricNeedsSetup(): Boolean {
        val wrapper = readKeyFile()?.biometric ?: return false
        return keyGuard.isInvalidated(wrapper.keystoreAlias)
    }

    /**
     * Prepares biometric enrolment: creates a device-bound Keystore key and
     * returns the cipher the prompt must authorise.
     */
    fun prepareBiometricEnrollment(): Cipher? {
        val current = openVault() ?: return null
        if (keyGuard.availability() != VaultDeviceKeyGuard.Availability.AVAILABLE) return null
        val alias = VaultDeviceKeyGuard.aliasFor(current.vaultId)
        return runCatching { keyGuard.createKeyAndEncryptCipher(alias) }.getOrElse {
            LumaLog.e("Biometric key could not be created: ${it.javaClass.simpleName}")
            null
        }
    }

    /** Called with the cipher returned by [prepareBiometricEnrollment] after the prompt succeeded. */
    @Synchronized
    fun completeBiometricEnrollment(cipher: Cipher): Boolean = try {
        withOpenVault { current ->
            val wrapped = cipher.doFinal(current.masterKey)
            val iv = cipher.iv ?: throw VaultCryptoException("Keystore cipher has no IV")
            updateKeyFile {
                it.copy(
                    biometric = VaultWrappedKey(
                        scheme = VaultKeyring.BIOMETRIC_SCHEME,
                        salt = VaultCrypto.EMPTY,
                        iterations = 0,
                        iv = iv,
                        wrapped = wrapped,
                        keystoreAlias = VaultDeviceKeyGuard.aliasFor(current.vaultId),
                        createdAtMs = System.currentTimeMillis()
                    )
                )
            }
            commit(
                current,
                current.index.withSettings(current.index.settings.copy(biometricEnabled = true))
                    .withEvent(VaultEventType.BIOMETRIC_ENABLED)
            )
        }
        true
    } catch (e: Exception) {
        LumaLog.e("Biometric enrolment failed: ${e.javaClass.simpleName}")
        currentVaultId()?.let { keyGuard.deleteKey(VaultDeviceKeyGuard.aliasFor(it)) }
        false
    }

    /**
     * Prepares a biometric unlock: returns the cipher to hand to the prompt.
     *
     * Returns null when there is no wrapper or the Keystore key has been
     * invalidated; the caller then offers the PIN instead and says why.
     */
    fun prepareBiometricUnlock(): Cipher? {
        val keyFile = readKeyFile() ?: return null
        val wrapper = keyFile.biometric ?: return null
        val alias = wrapper.keystoreAlias ?: return null
        if (keyGuard.isInvalidated(alias)) {
            markBiometricInvalidated()
            return null
        }
        return runCatching { keyGuard.decryptCipher(alias, wrapper.iv) }.getOrElse {
            markBiometricInvalidated()
            null
        }
    }

    /** Completes a biometric unlock with the cipher the prompt authorised. */
    @Synchronized
    fun completeBiometricUnlock(cipher: Cipher, locksSeen: Long = session.lockCount): UnlockResult {
        val keyFile = readKeyFile() ?: return UnlockResult.Failed("Vault is not set up")
        val wrapper = keyFile.biometric ?: return UnlockResult.Failed("Biometrics are not set up")
        val masterKey = try {
            cipher.doFinal(wrapper.wrapped)
        } catch (e: Exception) {
            // The Keystore refused: biometric enrolment changed, or the key was
            // invalidated. Drop the dead wrapper so the UI can be truthful.
            markBiometricInvalidated()
            return UnlockResult.KeysInvalidated
        }
        return completeUnlock(keyFile, masterKey, VaultEventType.UNLOCKED_BIOMETRIC, locksSeen)
    }

    fun disableBiometric() = dropBiometric(VaultEventType.BIOMETRIC_DISABLED)

    /**
     * Replaces the dead wrapper with nothing and records why.
     *
     * A new biometric wrapper can only be created from an unlocked vault, because
     * the Keystore key that encrypts the master key requires an authenticated user
     * - so re-enrolment is always "unlock with PIN, then turn biometrics on".
     */
    private fun markBiometricInvalidated() = dropBiometric(VaultEventType.BIOMETRIC_INVALIDATED)

    /** Called on the main thread, so only the key ring is written here; the index follows. */
    private fun dropBiometric(event: VaultEventType) {
        runCatching {
            val alias = readKeyFile()?.biometric?.keystoreAlias
            updateKeyFile { it.copy(biometric = null) }
            if (alias != null) keyGuard.deleteKey(alias)
        }
        // While locked there is no index to change; an absent wrapper says enough.
        if (openVault() == null) return
        runCatching {
            accept {
                withOpenVault { current ->
                    commit(
                        current,
                        current.index.withSettings(current.index.settings.copy(biometricEnabled = false))
                            .withEvent(event)
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Session settings
    // ------------------------------------------------------------------

    @Synchronized
    fun updateLockSettings(autoLock: VaultAutoLock, lockOnLeave: Boolean) {
        session.configure(autoLock, lockOnLeave)
        withOpenVault { current ->
            commit(
                current,
                current.index.withSettings(current.index.settings.copy(autoLock = autoLock, lockOnLeave = lockOnLeave))
            )
        }
    }

    // ------------------------------------------------------------------
    // Items
    // ------------------------------------------------------------------

    fun index(): VaultIndex? = openVault()?.index

    fun items(kinds: Set<VaultItemKind> = VaultItemKind.entries.toSet()): List<VaultItem> =
        index()?.items?.filter { it.kind in kinds }?.sortedByDescending { it.capturedAtMs } ?: emptyList()

    fun item(id: String): VaultItem? = index()?.item(id)

    /**
     * Encrypts a stream into the vault.
     *
     * The source can be a SAF descriptor, a camera scratch file or a note body;
     * it is consumed once and never copied in the clear.
     */
    @Synchronized
    fun addStream(
        source: InputStream,
        kind: VaultItemKind,
        name: String,
        mimeType: String,
        folderId: String? = null,
        origin: String = "import",
        capturedAtMs: Long = System.currentTimeMillis()
    ): VaultItem = withOpenVault { current ->
        val stored = current.objects.store(source)
        val item = VaultItem(
            id = stored.id,
            kind = kind,
            name = name,
            mimeType = mimeType,
            sizeBytes = stored.sizeBytes,
            addedAtMs = System.currentTimeMillis(),
            capturedAtMs = capturedAtMs,
            folderId = folderId,
            dekIv = stored.dekIv,
            wrappedDek = stored.wrappedDek,
            origin = origin
        )
        val bounds = if (kind == VaultItemKind.IMAGE) VaultMediaCache.boundsOf(current.objects, item) else 0 to 0
        val measured = item.copy(width = bounds.first, height = bounds.second)
        commit(current, current.index.withItem(measured).markBackupPending())
        measured
    }

    /** Imports a document chosen through the Storage Access Framework. */
    @Synchronized
    fun importUri(uri: Uri, name: String, mimeType: String, kind: VaultItemKind? = null): VaultItem = withOpenVault { _ ->
        val resolvedKind = kind ?: kindForMime(mimeType, name)
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("The selected file could not be opened")
        stream.use { addStream(it, resolvedKind, name, mimeType, origin = "import") }
    }

    /** Creates a note: the body is stored as an encrypted object like any other file. */
    @Synchronized
    fun addNote(title: String, body: String): VaultItem {
        val name = title.ifBlank { "Untitled note" }
        val bytes = body.toByteArray(Charsets.UTF_8)
        return try {
            addStream(bytes.inputStream(), VaultItemKind.NOTE, name, "text/plain", origin = "note")
        } finally {
            VaultCrypto.zeroize(bytes)
        }
    }

    /** Reads a note's body, decrypting it only into memory. */
    fun readNote(item: VaultItem): String = withOpenVault { current ->
        if (item.sizeBytes > MAX_TEXT_BYTES) throw IllegalStateException("Note is too large to open")
        val bytes = java.io.ByteArrayOutputStream().use { out ->
            current.objects.copyTo(item, out)
            out.toByteArray()
        }
        try {
            String(bytes, Charsets.UTF_8)
        } finally {
            VaultCrypto.zeroize(bytes)
        }
    }

    /**
     * Rewrites a note.
     *
     * The new body is written as a new object with a new data key and committed
     * before the old payload is shredded, so an interrupted edit cannot destroy
     * the version the user started from.
     */
    @Synchronized
    fun updateNote(item: VaultItem, title: String, body: String): VaultItem = withOpenVault { current ->
        val bytes = body.toByteArray(Charsets.UTF_8)
        val stored = try {
            current.objects.store(bytes.inputStream())
        } finally {
            VaultCrypto.zeroize(bytes)
        }
        val updated = item.copy(
            id = stored.id,
            name = title.ifBlank { item.name },
            sizeBytes = stored.sizeBytes,
            dekIv = stored.dekIv,
            wrappedDek = stored.wrappedDek,
            capturedAtMs = System.currentTimeMillis()
        )
        val next = current.index.withoutItem(item.id).withItem(updated).markBackupPending()
        // The old payload is replaced here, so the commit must not leave a
        // generation behind that still holds its wrapped key.
        current.index = current.metadata.commitAndScrubPrevious(next)
        VaultMediaCache.evict(item.id)
        VaultMediaCache.evict(updated.id)
        current.objects.delete(item.id)
        updated
    }

    @Synchronized
    fun rename(item: VaultItem, newName: String): VaultItem = withOpenVault { current ->
        val cleaned = newName.trim().ifBlank { item.name }
        val updated = item.copy(name = cleaned)
        commit(current, current.index.withItem(updated).markBackupPending())
        updated
    }

    @Synchronized
    fun setFavorite(item: VaultItem, favorite: Boolean): VaultItem = withOpenVault { current ->
        val updated = item.copy(favorite = favorite)
        commit(current, current.index.withItem(updated))
        updated
    }

    // ------------------------------------------------------------------
    // Hidden apps
    // ------------------------------------------------------------------

    /**
     * The launcher entries the user has moved into the Vault.
     *
     * This is the *only* way the launcher learns what to hide, and it returns an
     * empty set while the vault is locked - which is exactly why the drawer of a
     * locked device shows every app, and why hiding state cannot be read without
     * authenticating. The list itself is encrypted at rest inside `meta.bin`.
     */
    fun hiddenApps(): List<VaultHiddenApp> =
        index()?.settings?.hiddenApps.orEmpty().map {
            VaultHiddenApp(it.packageName, it.className, it.userSerial, it.label, it.hiddenAtMs)
        }

    /** The hidden component keys in `serial:pkg/cls` form, or empty when locked. */
    fun hiddenComponentKeys(): Set<String> =
        index()?.hiddenComponentKeys() ?: emptySet()

    /**
     * Hides [app] from the launcher drawer.
     *
     * Nothing is done to the application itself: it is not uninstalled, disabled,
     * suspended or cleared. The only change is this encrypted list plus the
     * drawer's filter, so the app keeps running and keeps its data - and any
     * other launcher on the device still shows it. `VaultHiddenApps` in the UI
     * says so in plain words, because "hidden" is not "isolated".
     */
    @Synchronized
    fun hideApp(app: VaultHiddenApp): Boolean = withOpenVault { current ->
        if (app.packageName.isBlank() || app.className.isBlank()) return false
        if (current.index.settings.hiddenApps.any { it.componentKey == app.componentKey }) return true
        commit(
            current,
            current.index.withHiddenApp(
                HiddenApp(app.packageName, app.className, app.userSerial, app.label, System.currentTimeMillis())
            ).withEvent(VaultEventType.HIDDEN_APP_ADDED)
        )
        publishHiddenApps()
        true
    }

    /**
     * Restores a hidden app to the drawer.
     *
     * Removing the entry is the whole operation: the app was never touched, so
     * there is nothing to undo beyond forgetting that it was hidden.
     */
    @Synchronized
    fun unhideApp(componentKey: String): Boolean = withOpenVault { current ->
        if (current.index.settings.hiddenApps.none { it.componentKey == componentKey }) return false
        commit(current, current.index.withoutHiddenApp(componentKey).withEvent(VaultEventType.HIDDEN_APP_REMOVED))
        publishHiddenApps()
        true
    }

    /**
     * Moves hidden-app selections from the old plain-preferences list into the
     * encrypted index. Runs once per vault, and only ever *adds*.
     *
     * The previous implementation kept `hidden_apps_<profile>` in DataStore. Users
     * who already hid apps must not see them reappear on upgrade, so on the first
     * unlock after this change the entries are imported. The caller passes the
     * legacy keys; an entry already present (or written concurrently) is skipped,
     * so running this twice changes nothing. The legacy preference itself is left
     * in place - the migration is additive and reversible, and nothing is deleted
     * from the user's existing data.
     *
     * Returns the number of entries imported, for the security log and tests.
     */
    @Synchronized
    fun importLegacyHiddenApps(legacy: List<VaultHiddenApp>): Int = withOpenVault { current ->
        if (legacy.isEmpty()) return 0
        val existing = current.index.settings.hiddenApps.mapTo(HashSet()) { it.componentKey }
        val additions = legacy
            .filter { it.packageName.isNotBlank() && it.className.isNotBlank() }
            .filter { it.componentKey !in existing }
            .distinctBy { it.componentKey }
            .map { HiddenApp(it.packageName, it.className, it.userSerial, it.label, System.currentTimeMillis()) }
        if (additions.isEmpty()) return 0
        var index = current.index
        additions.forEach { index = index.withHiddenApp(it) }
        commit(current, index.withEvent(VaultEventType.HIDDEN_APP_ADDED))
        publishHiddenApps()
        additions.size
    }

    /**
     * Runs [importLegacyHiddenApps] once per vault, on the first unlock.
     *
     * The marker is written only after a successful commit. A device that upgrades
     * from the old launcher-level Hide Apps therefore keeps every hidden app, and a
     * process that dies mid-import simply tries again next unlock - the import is
     * additive and idempotent, so re-running it cannot duplicate or resurrect
     * anything.
     *
     * If there is nothing to import, the marker is still written: the prefs are
     * empty, so there is nothing to return for, and leaving it unset would re-read
     * them on every unlock for the life of the install.
     */
    @Synchronized
    private fun completeLegacyHiddenAppMigration() {
        if (paths.launchMigration.isFile) return
        // Null means "not known yet". The old list lives in DataStore, which has no
        // synchronous read, so the caller caches it in the background at startup.
        // Unlocking before that first read must not be mistaken for "no legacy list":
        // it would mark the migration done and strand the selection in the old pref.
        val legacy = runCatching { legacyHiddenAppReader() }.getOrNull() ?: return
        val imported = importLegacyHiddenApps(legacy)
        if (legacy.isNotEmpty() && imported == 0 && !legacyEntriesPresent(legacy)) {
            // Nothing was written and nothing was already there: treat as unfinished
            // so a transient failure is retried rather than silently losing the list.
            return
        }
        runCatching {
            paths.ensureDirectories()
            paths.launchMigration.writeText(LAUNCH_MIGRATION_VERSION)
        }.onFailure { LumaLog.e("Could not record launch migration marker", it) }
    }

    /** True when every legacy entry is already in the index (a no-op import). */
    private fun legacyEntriesPresent(legacy: List<VaultHiddenApp>): Boolean {
        val existing = hiddenComponentKeys()
        return legacy.all { it.componentKey in existing }
    }

    /**
     * Supplies the old Hide Apps preference, or null while that value has not been
     * read yet.
     *
     * Set by [com.lumaos.pro.launcher.core.LumaCore] at startup, so the Vault does
     * not have to depend on the preference layer. The default returns an empty list,
     * which keeps unit tests and a fresh install trivial.
     */
    @Volatile
    var legacyHiddenAppReader: () -> List<VaultHiddenApp>? = { emptyList() }

    /**
     * Removes an item: index first, payload second, stale generations last.
     *
     * The order is what makes an interrupted deletion safe. The new index (without
     * the item) is committed and fsynced before anything is destroyed, so a crash
     * at any point leaves either "the item still exists" or "the item is gone and
     * its payload is an unreferenced file that [VaultObjectStore.sweepOrphans]
     * shreds at the next unlock". It can never leave an index entry pointing at a
     * half-destroyed payload.
     *
     * The commit also overwrites `meta.bin.bak`, and this is the part that makes
     * the deletion cryptographic rather than merely structural: the backup
     * generation still contained the object's *wrapped data key*. Removing the
     * payload while leaving that key behind would allow anyone who later recovered
     * both files to decrypt the content again. Once the key is gone from every
     * generation of the index, no remaining legitimate key can open that object -
     * not the master key, not an index restored from a backup, not an older PIN
     * wrapper (which protects the same master key, so it does not help either).
     *
     * Thumbnails live in an in-memory LRU only - nothing decrypted is ever written
     * to disk - so evicting the entry drops the last decoded copy of the pixels.
     */
    @Synchronized
    fun delete(item: VaultItem) = withOpenVault { current ->
        val committed = current.metadata.commitAndScrubPrevious(
            current.index.withoutItem(item.id).markBackupPending()
        )
        current.index = committed
        VaultMediaCache.evict(item.id)
        current.objects.delete(item.id)
    }

    /** Opens an item for reading (image decoding, playback, viewer). */
    fun open(item: VaultItem): VaultObjectReader = withOpenVault { current -> current.objects.open(item) }

    /**
     * Decodes a thumbnail in memory (never to disk) for grids and recents.
     */
    fun thumbnail(item: VaultItem, maxPixels: Int = 384): android.graphics.Bitmap? = decode(item, maxPixels)

    /** Decodes a full-size view of an image, bounded by [maxPixels] on the long edge. */
    fun bitmap(item: VaultItem, maxPixels: Int = 2048): android.graphics.Bitmap? = decode(item, maxPixels)

    private fun decode(item: VaultItem, maxPixels: Int): android.graphics.Bitmap? {
        val current = openVault() ?: return null
        val bitmap = VaultMediaCache.bitmap(current.objects, item, maxPixels)
        if (!current.keys.isDestroyed) return bitmap
        // Locked while decoding: the cache was emptied before this picture went into it.
        VaultMediaCache.clear()
        return null
    }

    /**
     * Random-access decrypting source for `MediaPlayer`, so audio and video play
     * from ciphertext without a plaintext copy anywhere.
     */
    fun mediaSource(item: VaultItem): VaultMediaDataSource? =
        runCatching { VaultMediaDataSource(open(item)) }.getOrNull()

    /** Streams an item's plaintext to a caller-supplied stream (export/view). */
    fun copyTo(item: VaultItem, sink: OutputStream): Long =
        withOpenVault { current -> current.objects.copyTo(item, sink) }

    /**
     * Exports one item to a user-chosen destination.
     *
     * Always an explicit user action: the moment bytes leave the vault they are
     * ordinary files, visible to galleries, other apps and cloud sync. The UI
     * says so before it opens the destination picker.
     */
    @Synchronized
    fun exportTo(item: VaultItem, destination: Uri): Long = withOpenVault { current ->
        val stream: OutputStream = context.contentResolver.openOutputStream(destination, "wt")
            ?: throw IllegalStateException("The export destination could not be opened")
        val written = stream.use { current.objects.copyTo(item, it) }
        commit(current, current.index.withEvent(VaultEventType.EXPORTED))
        written
    }

    // ------------------------------------------------------------------
    // Backup and restore
    // ------------------------------------------------------------------

    data class BackupResult(val bytes: Long, val verified: Boolean, val destinationLabel: String?)

    /**
     * Writes a verified encrypted backup to [destination].
     *
     * "Verified" means the container was read back and its integrity digest and
     * structure checked. Success is only recorded after that, so the security
     * centre can never claim protection that does not exist.
     */
    @Synchronized
    fun backupTo(destination: Uri, label: String?): BackupResult = withOpenVault { current ->
        val keyFile = readKeyFile() ?: throw IllegalStateException("Vault is not set up")
        val recovery = keyFile.recovery ?: throw IllegalStateException("No recovery key is configured")
        if (!paths.metadata.isFile) throw IllegalStateException("Vault index is missing")

        val started = System.currentTimeMillis()
        // The container is finished and integrity-checked on local storage first.
        // The destination is touched only once a complete, verified backup exists,
        // so a provider that fails mid-upload cannot leave a truncated file behind
        // that still looks like a backup - and nothing is ever written over a good
        // backup that has not been replaced by a complete one.
        val staged = runCatching { paths.stagingFile(".lvbk") }.getOrNull()
            ?: throw IllegalStateException("The staging area is unavailable")
        val written = try {
            VaultBackup.writeToFile(
                paths = paths,
                vaultId = current.vaultId,
                recoveryWrapper = recovery,
                requiredObjectIds = current.index.items.map { item -> item.id }.toSet(),
                file = staged
            )
            val out = context.contentResolver.openOutputStream(destination, "wt")
                ?: throw IllegalStateException("The backup destination could not be opened")
            var copied = 0L
            out.use { sink ->
                FileInputStream(staged).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        sink.write(buffer, 0, read)
                        copied += read
                    }
                }
                sink.flush()
            }
            if (copied != staged.length()) throw IllegalStateException("The backup was not written completely")
            copied
        } catch (e: Exception) {
            recordBackupFailure(current, userMessage(e), label, destination, started)
            VaultFiles.shredCiphertext(staged)
            throw e
        }
        VaultFiles.shredCiphertext(staged)
        val verified = verifyContainer(destination)
        if (!verified) {
            recordBackupFailure(current, "The written backup did not verify", label, destination, started)
            throw IllegalStateException("The backup did not verify")
        }
        val settings = current.index.settings.copy(
            backup = current.index.settings.backup.copy(
                destinationUri = destination.toString(),
                destinationLabel = label ?: current.index.settings.backup.destinationLabel,
                lastSuccessAtMs = System.currentTimeMillis(),
                lastAttemptAtMs = started,
                lastFailure = null,
                lastVerified = true,
                lastBytes = written,
                pendingSinceMs = 0L
            )
        )
        commit(current, current.index.withSettings(settings).withEvent(VaultEventType.BACKUP_OK))
        persistDestination(destination)
        BackupResult(written, true, label)
    }

    private fun recordBackupFailure(
        current: Unlocked,
        message: String,
        label: String?,
        destination: Uri,
        startedAtMs: Long
    ) {
        val settings = current.index.settings.copy(
            backup = current.index.settings.backup.copy(
                destinationUri = destination.toString(),
                destinationLabel = label ?: current.index.settings.backup.destinationLabel,
                lastAttemptAtMs = startedAtMs,
                lastFailure = message,
                lastVerified = false
            )
        )
        runCatching { commit(current, current.index.withSettings(settings).withEvent(VaultEventType.BACKUP_FAILED)) }
    }

    /** Remembers a destination so the next backup can offer it again. */
    @Synchronized
    fun rememberDestination(destination: Uri, label: String?) = withOpenVault { current ->
        val settings = current.index.settings.copy(
            backup = current.index.settings.backup.copy(
                destinationUri = destination.toString(),
                destinationLabel = label ?: destination.lastPathSegment
            )
        )
        commit(current, current.index.withSettings(settings))
        persistDestination(destination)
    }

    data class RestorePreview(
        val vaultId: String,
        val createdAtMs: Long,
        val itemCount: Int,
        val totalBytes: Long
    )

    /** Reads a backup's header so the UI can describe it before asking for the key. */
    fun inspectBackup(source: Uri): RestorePreview? {
        val stream = context.contentResolver.openInputStream(source) ?: return null
        return stream.use {
            val info = VaultBackup.inspect(it)
            RestorePreview(info.vaultId, info.createdAtMs, info.itemCount, info.totalBytes)
        }
    }

    sealed class RestoreResult {
        data class Success(val itemCount: Int) : RestoreResult()
        data object WrongRecoveryKey : RestoreResult()
        data object Corrupt : RestoreResult()
        data class Failed(val message: String) : RestoreResult()
    }

    /**
     * Restores a backup over the current vault.
     *
     * The restored bytes are written to a sibling directory and only swapped in
     * after the container's integrity digest and the recovered master key have
     * both checked out. The previous vault directory is kept until the new PIN
     * has been written, so a failure at any point leaves the old vault intact.
     *
     * The vault locks first and is open again at the end - unless the screen went off
     * in the meantime. That does not stop a restore, which can easily outlast the
     * screen, but the restored vault then waits for its new PIN.
     */
    fun restoreFrom(source: Uri, recoveryCode: String, newPin: String): RestoreResult =
        restore(context.contentResolver.getType(source) ?: "backup", recoveryCode, newPin) {
            context.contentResolver.openInputStream(source)
        }

    /** [restoreFrom] for any stream. [source] returns null when it cannot be opened. */
    @Synchronized
    internal fun restore(
        label: String,
        recoveryCode: String,
        newPin: String,
        source: () -> InputStream?
    ): RestoreResult {
        when (val validation = VaultPinPolicy.validate(newPin)) {
            is VaultPinPolicy.Result.Rejected -> return RestoreResult.Failed("pin:" + validation.reason.name)
            VaultPinPolicy.Result.Ok -> Unit
        }
        val secret = VaultRecoveryCode.parse(recoveryCode) ?: return RestoreResult.WrongRecoveryKey
        val stagingRoot = File(paths.root.parentFile, VAULT_DIR + ".restore")
        val previousRoot = File(paths.root.parentFile, VAULT_DIR + ".previous")
        VaultFiles.deleteRecursively(stagingRoot)
        VaultFiles.deleteRecursively(previousRoot)
        val stagingPaths = VaultPaths(stagingRoot)
        lock(VaultSession.LockReason.RESTORE)
        val locksSeen = session.lockCount
        // The folder is about to be deleted without being overwritten.
        paths.clearStaging()
        return try {
            val stream = source() ?: return RestoreResult.Failed("The backup could not be opened")
            val restored = try {
                stream.use { VaultBackup.restore(it, stagingPaths, secret) }
            } finally {
                VaultCrypto.zeroize(secret)
            }
            if (!paths.keyRing.exists() || !paths.root.exists()) {
                // Nothing to displace: move straight into place.
                if (!stagingRoot.renameTo(paths.root)) return RestoreResult.Failed("The vault could not be moved into place")
            } else {
                if (!paths.root.renameTo(previousRoot)) return RestoreResult.Failed("The existing vault could not be set aside")
                if (!stagingRoot.renameTo(paths.root)) {
                    previousRoot.renameTo(paths.root)
                    return RestoreResult.Failed("The restored vault could not be moved into place")
                }
            }
            // From here on the restored directory is in place. Any failure must put
            // the previous vault back rather than leave a half-established one:
            // a restored vault that never got a PIN would otherwise be openable
            // only with the recovery key while the user's original data sits in a
            // directory they cannot reach.
            val opened = openRestored(recoveryCode, newPin, label)
            if (opened == null) {
                VaultFiles.deleteRecursively(paths.root)
                if (previousRoot.isDirectory) previousRoot.renameTo(paths.root)
                return RestoreResult.Failed("The restore could not be completed; the previous Vault was kept")
            }
            VaultFiles.deleteRecursively(previousRoot)
            enter(opened, locksSeen)
            RestoreResult.Success(restored.itemCount)
        } catch (e: VaultWrongRecoveryKeyException) {
            VaultFiles.deleteRecursively(stagingRoot)
            RestoreResult.WrongRecoveryKey
        } catch (e: VaultCryptoException) {
            VaultFiles.deleteRecursively(stagingRoot)
            RestoreResult.Corrupt
        } catch (e: Exception) {
            VaultFiles.deleteRecursively(stagingRoot)
            RestoreResult.Failed(userMessage(e))
        }
    }

    /**
     * Opens the vault that a restore has just put in place and gives it this phone's PIN.
     *
     * Goes through the same steps as an unlock, so the master key is proven against the
     * restored index. Null when any step fails; the caller then puts the old vault back.
     */
    private fun openRestored(recoveryCode: String, newPin: String, label: String): Unlocked? {
        var opened: Unlocked? = null
        val pin = newPin.toCharArray()
        return try {
            val keyFile = readKeyFile() ?: return null
            val masterKey = unwrapWithRecovery(keyFile, recoveryCode) ?: return null
            opened = openIndex(keyFile, masterKey, VaultEventType.UNLOCKED_RECOVERY) ?: return null
            replacePin(opened, pin)
            val settings = opened.index.settings
            commit(
                opened,
                opened.index.withSettings(
                    settings.copy(
                        backup = settings.backup.copy(
                            lastFailure = null,
                            pendingSinceMs = System.currentTimeMillis(),
                            destinationLabel = settings.backup.destinationLabel ?: label
                        )
                    )
                ).withEvent(VaultEventType.RESTORED)
            )
            opened
        } catch (e: Exception) {
            LumaLog.e("The restored vault could not be opened: ${e.javaClass.simpleName}")
            opened?.keys?.destroy()
            null
        } finally {
            pin.fill('\u0000')
        }
    }

    /**
     * Streams a container through SHA-256 and compares the trailer.
     *
     * This is the "verify" half of "never report success until the backup is
     * complete and verified": the destination is read back from the provider,
     * not assumed to match what we wrote.
     */
    fun verifyContainer(uri: Uri): Boolean {
        val stream = context.contentResolver.openInputStream(uri) ?: return false
        return stream.use { input -> VaultBackup.verify(input) }
    }

    /** Whether the persisted permission for a backup destination is still valid. */
    fun hasDestinationPermission(uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
    }

    private fun persistDestination(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    // ------------------------------------------------------------------
    // Security log
    // ------------------------------------------------------------------

    fun events(): List<com.lumaos.pro.launcher.vault.core.VaultEvent> = index()?.events?.reversed() ?: emptyList()

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun commit(current: Unlocked, index: VaultIndex) {
        val stored = current.metadata.commit(index)
        current.index = stored
    }

    private fun readKeyFile(): VaultKeyFile? {
        if (!paths.keyRing.isFile) return null
        return try {
            VaultKeyring.fromJson(paths.keyRing.readText())
        } catch (e: Exception) {
            LumaLog.e("Vault key ring is unreadable: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Keeps no copy of the previous key ring: one would still open with the PIN or the
     * recovery key that is being replaced.
     */
    private fun writeKeyFile(keyFile: VaultKeyFile) = synchronized(keyFileLock) {
        VaultFiles.writeReplacingNoBackup(paths.keyRing, VaultKeyring.toJson(keyFile).toByteArray(Charsets.UTF_8))
    }

    /** Changes the key ring as it is on disk now, so two changes cannot undo each other. */
    private fun updateKeyFile(change: (VaultKeyFile) -> VaultKeyFile) = synchronized(keyFileLock) {
        writeKeyFile(change(readKeyFile() ?: throw IllegalStateException("Vault is not set up")))
    }

    /** Only ever held for one small file, unlike this object's own lock. */
    private val keyFileLock = Any()

    private var iterationsCache: Int? = null

    private fun calibratedIterations(): Int = iterationsCache ?: VaultCrypto.calibratePbkdf2Iterations().also {
        iterationsCache = it
    }

    private fun userMessage(e: Exception): String = when (e) {
        is java.io.IOException -> "Storage is unavailable"
        is VaultCryptoException -> "Vault data could not be verified"
        is VaultLockedException -> "Vault is locked"
        else -> "Something went wrong"
    }

}

/** Process-wide accessor; the manager is owned by [com.lumaos.pro.launcher.core.LumaCore]. */
private const val LAUNCH_MIGRATION_VERSION = "1:legacy-hidden-apps"

internal fun android.content.Context.vault(): VaultManager =
    (applicationContext as com.lumaos.pro.launcher.core.LumaApp).core.vault

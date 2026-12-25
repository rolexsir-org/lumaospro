package com.lumaos.pro.launcher.vault.core

import com.lumaos.pro.launcher.core.util.LumaLog
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Vault session lifecycle: the single authority on whether the master key is
 * available to the rest of the app.
 *
 * The session exists for exactly as long as the vault is unlocked, holds the
 * master key, and destroys it on lock. Nothing else in Vault keeps a long-lived
 * copy of key material, so a lock is one call that zeroizes one buffer and
 * notifies everyone who listens. [Listener] is how the rest of Vault stays in
 * step: whatever is derived from the key has to go when the session says so,
 * whoever asked for the lock.
 *
 * Transitions:
 *
 * ```
 *  LOCKED --unlock--> UNLOCKED --conceal--> UNLOCKED_CONCEALED
 *     ^                  |                       |
 *     |                  +------ reveal ---------+
 *     +------------------ lock (screen off, timeout, leave, user action, process death)
 * ```
 *
 * "Concealed" is what happens the instant the app stops being visible: Vault
 * hides every preview immediately (the activity shows an opaque shield), but the
 * idle timer keeps running, so a quick glance at a notification does not force a
 * full re-authentication while an abandoned session still expires.
 *
 * This class is pure Kotlin so its rules are unit-tested without an emulator; the
 * Android side only feeds it screen-off, background and clock events. Locking and
 * unlocking may come from different threads (the main thread and Vault's own).
 */
class VaultSession(
    private val clock: () -> Long = System::currentTimeMillis
) {

    enum class State { LOCKED, UNLOCKED, UNLOCKED_CONCEALED }

    enum class LockReason(val id: String) {
        USER("user"),
        SCREEN_OFF("screen_off"),
        TIMEOUT("timeout"),
        LEFT_APP("left_app"),
        PROCESS_DEATH("process_death"),
        RESTORE("restore"),
        FAILED_BIOMETRIC("failed_biometric")
    }

    /**
     * Key material for an unlocked session. Owns the byte array it is handed.
     *
     * A lock takes the key away from the session at once, but a write that is still
     * encrypting has to finish with the key it started with: wiping the bytes under
     * it stores data that nobody can open again. Such a write calls [hold] first, and
     * the bytes are wiped as soon as the last holder calls [release].
     *
     * @param onWiped destroys what was derived from this key, at the same moment.
     */
    class Keys(val masterKey: ByteArray, val vaultId: String, private val onWiped: () -> Unit = {}) {
        private var destroyed = false
        private var wiped = false
        private var holders = 0

        /** True once the vault has locked, even if a write is still finishing. */
        val isDestroyed: Boolean get() = synchronized(this) { destroyed }

        /** True while the vault is open with this key. */
        fun isUsable(): Boolean = synchronized(this) { !destroyed && masterKey.any { it != 0.toByte() } }

        /** Keeps the bytes valid until [release]. False when they are already gone. */
        fun hold(): Boolean = synchronized(this) {
            if (!wiped) holders++
            !wiped
        }

        fun release() = synchronized(this) {
            holders--
            wipeWhenUnused()
        }

        internal fun destroy() = synchronized(this) {
            destroyed = true
            wipeWhenUnused()
        }

        private fun wipeWhenUnused() {
            if (!destroyed || wiped || holders > 0) return
            wiped = true
            VaultCrypto.zeroize(masterKey)
            onWiped()
        }
    }

    interface Listener {
        /** Called when the vault becomes available; runs on the caller's thread. */
        fun onUnlocked(keys: Keys) {}

        /**
         * The vault is about to lock and the keys still work.
         *
         * The last chance to save what exists nowhere else, such as a note being
         * typed or a recording being made. Runs on the thread that is locking, so it
         * must hand its work over (holding the key) rather than do it here.
         */
        fun onLocking(reason: LockReason) {}

        /** Called on every lock, once the keys are out of reach. */
        fun onLocked(reason: LockReason) {}

        /** Vault lost visibility: hide previews now. */
        fun onConcealed() {}

        /** Vault is visible again (unlock still valid). */
        fun onRevealed() {}
    }

    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile
    var state: State = State.LOCKED
        private set

    @Volatile
    private var keys: Keys? = null
    @Volatile
    private var autoLockMillis: Long = VaultAutoLock.DEFAULT.millis
    @Volatile
    private var lockOnLeave: Boolean = false
    @Volatile
    private var lastInteractionMs: Long = 0L
    @Volatile
    private var concealedAtMs: Long = 0L

    /** True while [Listener.onLocking] is being delivered. */
    private var locking = false
    private var locksRequested = 0L

    val isUnlocked: Boolean get() = state != State.LOCKED

    /** Current key material, or null while locked. Never cache this. */
    fun currentKeys(): Keys? = if (state == State.LOCKED) null else keys

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    /** Applies the user's auto-lock preference. Takes effect immediately. */
    fun configure(autoLock: VaultAutoLock, lockOnLeave: Boolean) {
        autoLockMillis = autoLock.millis
        this.lockOnLeave = lockOnLeave
    }

    fun autoLockMillis(): Long = autoLockMillis

    /**
     * How often a lock has been asked for, including while already locked.
     *
     * Checking a PIN takes a moment. Read this before starting and give it to
     * [unlock] afterwards: if the screen went off in between, the unlock is refused.
     */
    val lockCount: Long get() = synchronized(this) { locksRequested }

    /**
     * Marks a successful authentication.
     *
     * The keys handed in become the session's property: callers must not keep or
     * reuse the array afterwards, because locking zeroizes it.
     *
     * Returns false, leaving the vault locked and the keys with the caller, when a
     * lock was requested after [locksSeen] was read.
     */
    fun unlock(keys: Keys, locksSeen: Long = lockCount): Boolean {
        val replaced = synchronized(this) {
            if (locksRequested != locksSeen) return false
            val previous = this.keys
            this.keys = keys
            state = State.UNLOCKED
            concealedAtMs = 0L
            lastInteractionMs = clock()
            previous
        }
        replaced?.destroy()
        listeners.forEach { it.onUnlocked(keys) }
        return true
    }

    fun lock(reason: LockReason = LockReason.USER) {
        synchronized(this) {
            locksRequested++
            if (state == State.LOCKED || locking) return
            locking = true
        }
        for (listener in listeners) {
            // A screen that fails to hand over its work must not keep the vault open.
            runCatching { listener.onLocking(reason) }
                .onFailure { LumaLog.e("A Vault screen could not hand over its work: ${it.javaClass.simpleName}") }
        }
        dropKeys()
        listeners.forEach { it.onLocked(reason) }
    }

    private fun dropKeys() {
        val previous = synchronized(this) {
            val held = keys
            keys = null
            state = State.LOCKED
            concealedAtMs = 0L
            locking = false
            held
        }
        previous?.destroy()
    }

    /** The vault lost foreground visibility. */
    fun conceal() {
        hide()
        if (lockOnLeave) lock(LockReason.LEFT_APP)
    }

    /**
     * A system file picker that Vault itself opened is in front.
     *
     * That is not leaving. Locking here would close the screen that is waiting for the
     * file, so with lock-on-leave nobody could import, export or back up. The idle
     * timeout and screen-off still lock as usual.
     */
    fun concealForPicker() = hide()

    private fun hide() {
        synchronized(this) {
            if (state != State.UNLOCKED) return
            state = State.UNLOCKED_CONCEALED
            concealedAtMs = clock()
        }
        listeners.forEach { it.onConcealed() }
    }

    /** The vault is visible again. */
    fun reveal() {
        synchronized(this) {
            if (state != State.UNLOCKED_CONCEALED) return
            state = State.UNLOCKED
            lastInteractionMs = clock()
        }
        listeners.forEach { it.onRevealed() }
    }

    /** Records user interaction, which is what the idle timer measures. */
    fun touch() {
        if (state == State.LOCKED) return
        lastInteractionMs = clock()
    }

    /** Screen turned off: locked unconditionally, no grace period. */
    fun onScreenOff() {
        lock(LockReason.SCREEN_OFF)
    }

    /** True when the idle timeout has elapsed and the session must be locked. */
    fun isIdleExpired(nowMs: Long = clock()): Boolean {
        if (state == State.LOCKED) return false
        val reference = if (state == State.UNLOCKED_CONCEALED) {
            maxOf(lastInteractionMs, concealedAtMs)
        } else {
            lastInteractionMs
        }
        return nowMs - reference >= autoLockMillis
    }

    /**
     * Called by the UI ticker. Locks when the idle threshold has passed, which is
     * the single mechanism behind the configurable inactivity timeout.
     */
    fun tick(nowMs: Long = clock()): Boolean {
        if (isIdleExpired(nowMs)) {
            lock(LockReason.TIMEOUT)
            return true
        }
        return false
    }

    /** Milliseconds until the idle timeout, for scheduling the next tick. */
    fun millisUntilIdle(): Long {
        if (state == State.LOCKED) return autoLockMillis
        val reference = if (state == State.UNLOCKED_CONCEALED) {
            maxOf(lastInteractionMs, concealedAtMs)
        } else {
            lastInteractionMs
        }
        return (reference + autoLockMillis - clock()).coerceAtLeast(0L)
    }

    /** Lock without notifying listeners, used when the process is going away. */
    fun onProcessDeath() = dropKeys()
}

/** The vault was locked before this could run. Nothing was read or changed. */
class VaultLockedException : IllegalStateException("Vault is locked")

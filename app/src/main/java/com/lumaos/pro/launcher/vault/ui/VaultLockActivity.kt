package com.lumaos.pro.launcher.vault.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.lumaos.pro.launcher.vault.core.VaultPinPolicy
import com.lumaos.pro.launcher.vault.core.VaultRecoveryCode
import com.lumaos.pro.launcher.vault.platform.VaultBiometricGate
import com.lumaos.pro.launcher.vault.platform.VaultDeviceKeyGuard
import com.lumaos.pro.launcher.vault.platform.VaultManager

/**
 * The vault door: first-run setup, PIN unlock, biometric unlock and recovery.
 *
 * Design rules that this screen follows literally:
 *
 *  - the PIN never touches a normal keyboard, so no IME has ever seen it and no
 *    keyboard-suggestion database could have learned it (the pad is drawn here);
 *  - the recovery key is shown exactly once, before the vault contains anything,
 *    and the screen refuses to continue until the user confirms they saved it;
 *  - every failure is explained in plain language, including the counter that
 *    shows how long the next attempt has to wait;
 *  - biometrics are an *addition*, never a replacement: the PIN pad is always
 *    present, and the recovery key path is always reachable.
 */
class VaultLockActivity : VaultScreenActivity() {

    private enum class Stage {
        SETUP_PIN,
        SETUP_CONFIRM,
        SETUP_RECOVERY,
        UNLOCK_PIN,
        UNLOCK_RECOVERY,
        UNLOCK_NEW_PIN
    }

    private var stage: Stage = Stage.UNLOCK_PIN
    private val buffer = StringBuilder()

    /**
     * The first PIN of the setup flow, held as characters.
     *
     * A `String` cannot be wiped, so the PIN never becomes one: the buffer is copied
     * into this array, the array is handed to the manager, and both are zeroed as
     * soon as they are no longer needed.
     */
    private var firstPin: CharArray = CharArray(0)
    /** Guards against a double-tap queueing the same recovery check twice. */
    private var recoveryCheckInFlight = false
    private var recoveryCodeForSetup: String = ""
    private var setupVaultId: String = ""

    private lateinit var body: LinearLayout
    private lateinit var dotsRow: LinearLayout
    private lateinit var messageView: android.widget.TextView
    private lateinit var actionButton: android.widget.TextView
    private var biometricButton: android.widget.TextView? = null
    private var retryAtMs: Long = 0L

    private val biometricGate: VaultBiometricGate by lazy { VaultBiometricGate(this) }

    override fun requiresUnlockedVault(): Boolean = false

    /**
     * A lock while this screen is showing must **not** close it.
     *
     * The base class starts the lock screen and finishes, which is right for a
     * content screen holding decrypted pixels. Here it is the opposite of what the
     * user needs: screen-off, the idle timeout, or a biometric failure would
     * finish the door and leave no attached Vault screen at all - so the vault
     * concealed, and the user was dropped out of the app instead of being asked
     * for a PIN. This screen already *is* the locked state; it only has to reset
     * itself to the PIN entry and say why.
     */
    override fun onVaultLocked() {
        val unsavedKey = stage == Stage.SETUP_RECOVERY
        recoveryCheckInFlight = false
        buffer.clear()
        retryAtMs = 0L
        stage = if (manager.isVaultCreated()) Stage.UNLOCK_PIN else Stage.SETUP_PIN
        render()
        showMessage(
            if (unsavedKey) {
                "The Vault locked before you confirmed your recovery key. Unlock it and get a new key in the Security Centre."
            } else {
                "The Vault locked. Enter your PIN to continue."
            },
            VaultDesign.colorTextSecondary
        )
    }

    companion object {
        /**
         * Screen to open once the vault is unlocked.
         *
         * Set when the caller's intent is "authenticate, then take me somewhere",
         * e.g. the drawer's "Hide apps in the Vault" entry. Without it every entry
         * point landed on the Vault home and the user had to find the section
         * again after typing a PIN - and the drawer's menu entry would look like it
         * had done nothing.
         */
        const val EXTRA_DESTINATION = "com.lumaos.pro.launcher.vault.DESTINATION"
        const val DESTINATION_HIDDEN_APPS = com.lumaos.pro.launcher.vault.core.VaultDestination.HIDDEN_APPS

        /** Lock screen intent that continues into [destination] after unlocking. */
        fun intent(context: android.content.Context, destination: String? = null): Intent =
            Intent(context, VaultLockActivity::class.java).apply {
                if (destination != null) putExtra(EXTRA_DESTINATION, destination)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }

    override fun onCreateContent(): View {
        stage = if (manager.isVaultCreated()) Stage.UNLOCK_PIN else Stage.SETUP_PIN
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body = scrollColumn()
        scroll.addView(body)
        render()
        return scroll
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    private fun render() {
        // Writing the recovery key down takes longer than most screens stay on, and the
        // key is gone once the screen is off.
        root.keepScreenOn = stage == Stage.SETUP_RECOVERY
        body.removeAllViews()
        when (stage) {
            Stage.SETUP_PIN -> renderSetupPin()
            Stage.SETUP_CONFIRM -> renderConfirmPin()
            Stage.SETUP_RECOVERY -> renderRecoverySetup()
            Stage.UNLOCK_PIN -> renderUnlock()
            Stage.UNLOCK_RECOVERY -> renderRecoveryUnlock()
            Stage.UNLOCK_NEW_PIN -> renderNewPinAfterRecovery()
        }
    }

    private fun renderSetupPin() {
        body.addView(VaultUi.hero(this, "Create your Vault"))
        body.addView(VaultUi.caption(this, "A private space inside LumaOS Pro. Everything you put here is encrypted on this device and never appears in your normal gallery, files or backups."))
        body.addView(VaultUi.spacer(this, VaultDesign.spaceXL))
        body.addView(VaultUi.sectionHeader(this, "Choose a PIN"))
        body.addView(VaultUi.caption(this, "Eight digits or more is recommended. Six is the minimum: Vault is only as private as this PIN is long."))
        body.addView(VaultUi.spacer(this, VaultDesign.spaceMD))
        buildPinPad(onSubmit = { submitSetupPin() }, onBiometric = null)
    }

    private fun renderConfirmPin() {
        body.addView(VaultUi.title(this, "Confirm your PIN"))
        body.addView(VaultUi.caption(this, "Enter the same PIN once more. This is the only way to open the vault."))
        body.addView(VaultUi.spacer(this, VaultDesign.spaceXL))
        buildPinPad(onSubmit = { submitConfirmPin() }, onBiometric = null)
    }

    private fun renderRecoverySetup() {
        body.addView(VaultUi.hero(this, "Save your recovery key"))
        body.addView(
            VaultUi.caption(
                this,
                "This is the only way back into the vault if you forget your PIN, replace this phone, or reset it. " +
                    "Vault is end-to-end encrypted: no one - including us - can restore your content without it."
            )
        )
        body.addView(VaultUi.spacer(this, VaultDesign.spaceLG))

        val codeBox = VaultUi.card(this).apply {
            background = VaultDesign.surfaceDrawable(this@VaultLockActivity, VaultDesign.colorCardStrong, VaultDesign.radiusLarge)
        }
        val code = VaultUi.text(
            this,
            recoveryCodeForSetup,
            VaultDesign.typeHeadingSp,
            VaultDesign.colorTextPrimary,
            VaultUi.Weight.MEDIUM
        ).apply {
            typeface = Typeface.MONOSPACE
            setLineSpacing(VaultDesign.dp(this@VaultLockActivity, 6f).toFloat(), 1.4f)
            letterSpacing = 0.06f
            // Deliberately not selectable: a long-press would copy the master
            // recovery secret to the system clipboard, where every app can read it
            // and where it survives this screen. Write it down instead.
            setTextIsSelectable(false)
            isLongClickable = false
            setOnLongClickListener { true }
        }
        code.text = recoveryCodeForSetup
        codeBox.addView(code)
        body.addView(codeBox)

        body.addView(VaultUi.spacer(this, VaultDesign.spaceMD))
        body.addView(
            VaultUi.message(
                this,
                "Write it down and keep it somewhere physically safe, separate from this phone. " +
                    "If you lose both your PIN and this key, your Vault content cannot be recovered by anyone.",
                VaultDesign.colorWarning
            )
        )

        val confirm = CheckBox(this).apply {
            text = "I have written down my recovery key"
            setTextColor(VaultDesign.colorTextPrimary)
            buttonTintList = android.content.res.ColorStateList.valueOf(VaultDesign.colorAccent)
            setPadding(0, VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceSM), 0, 0)
            setOnCheckedChangeListener { _, checked -> actionButton.isEnabled = checked; actionButton.alpha = if (checked) 1f else 0.4f }
        }
        body.addView(confirm)

        body.addView(VaultUi.spacer(this, VaultDesign.spaceMD))
        actionButton = VaultUi.primaryButton(this, "Continue") { finishSetup() }
        actionButton.isEnabled = false
        actionButton.alpha = 0.4f
        body.addView(actionButton)
    }

    private fun renderUnlock() {
        body.addView(VaultUi.hero(this, "LumaOS Vault"))
        body.addView(VaultUi.caption(this, "Enter your PIN to unlock."))
        body.addView(VaultUi.spacer(this, VaultDesign.spaceXL))
        buildPinPad(
            onSubmit = { submitUnlock() },
            onBiometric = if (shouldOfferBiometric()) ({ promptBiometric() }) else null
        )
        body.addView(VaultUi.spacer(this, VaultDesign.spaceMD))
        body.addView(
            VaultUi.text(this, "Forgot your PIN?", VaultDesign.typeCaptionSp, VaultDesign.colorAccent, VaultUi.Weight.MEDIUM).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(0, VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceMD), 0, 0)
                setOnClickListener {
                    buffer.clear()
                    stage = Stage.UNLOCK_RECOVERY
                    render()
                }
            }
        )
    }

    private fun renderRecoveryUnlock() {
        body.addView(VaultUi.title(this, "Use your recovery key"))
        body.addView(VaultUi.caption(this, "Type the key you saved when you created the Vault. Dashes and capitals do not matter."))
        body.addView(VaultUi.spacer(this, VaultDesign.spaceLG))

        val field = EditText(this).apply {
            hint = "XXXX-XXXX-XXXX-XXXX-…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            // A recovery key is a secret: no autofill, no personalised suggestions,
            // no learning, and no "save to keyboard" offer.
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
            filters = arrayOf(InputFilter.LengthFilter(VaultRecoveryCode.TOTAL_CHARS + 16))
            setTextColor(VaultDesign.colorTextPrimary)
            setHintTextColor(VaultDesign.colorTextTertiary)
            typeface = Typeface.MONOSPACE
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, VaultDesign.typeCaptionSp)
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(
                VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceMD),
                VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceSM),
                VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceMD),
                VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceSM)
            )
            background = VaultDesign.surfaceDrawable(this@VaultLockActivity, VaultDesign.colorCard, VaultDesign.radiusMedium)
        }
        body.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        messageView = VaultUi.message(this, "", VaultDesign.colorDanger)
        messageView.visibility = View.GONE
        body.addView(messageView)

        body.addView(VaultUi.spacer(this, VaultDesign.spaceMD))
        body.addView(VaultUi.primaryButton(this, "Unlock with recovery key") {
            val code = field.text.toString()
            if (!VaultRecoveryCode.isValid(code)) {
                showMessage("That does not look like a complete recovery key. Check for a mistyped character.")
                return@primaryButton
            }
            unlockWithRecovery(code)
        })
        body.addView(VaultUi.secondaryButton(this, "Back to PIN") {
            stage = Stage.UNLOCK_PIN
            render()
        })
    }

    private fun renderNewPinAfterRecovery() {
        body.addView(VaultUi.hero(this, "Set a new PIN"))
        body.addView(VaultUi.caption(this, "Your recovery key opened the vault. Choose a PIN for this device so you can open it quickly next time."))
        body.addView(VaultUi.spacer(this, VaultDesign.spaceMD))
        buildPinPad(onSubmit = { submitNewPin() }, onBiometric = null)
    }

    // ------------------------------------------------------------------
    // PIN pad
    // ------------------------------------------------------------------

    private fun buildPinPad(onSubmit: () -> Unit, onBiometric: (() -> Unit)?) {
        dotsRow = VaultUi.row(this).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        body.addView(dotsRow)

        body.addView(VaultUi.spacer(this, VaultDesign.spaceLG))

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("⌫", "0", ""),
        )
        for (rowKeys in rows) {
            val row = VaultUi.row(this).apply { gravity = Gravity.CENTER }
            for (key in rowKeys) {
                val cell = FrameLayout(this)
                val cellParams = LinearLayout.LayoutParams(0, VaultDesign.dp(this, 60f), 1f).apply {
                    marginStart = VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceXXS)
                    marginEnd = VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceXXS)
                    topMargin = VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceXXS)
                    bottomMargin = VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceXXS)
                }
                cell.layoutParams = cellParams
                if (key.isNotEmpty()) {
                    val keyView = VaultUi.text(
                        this,
                        key,
                        if (key == "⌫") VaultDesign.typeHeadingSp else VaultDesign.typeTitleSp + 4f,
                        VaultDesign.colorTextPrimary,
                        VaultUi.Weight.REGULAR
                    ).apply {
                        gravity = Gravity.CENTER
                        isClickable = true
                        background = VaultDesign.surfaceDrawable(this@VaultLockActivity, 0x14FFFFFF, VaultDesign.radiusLarge)
                        setOnClickListener {
                            if (key == "⌫") {
                                if (buffer.isNotEmpty()) buffer.deleteCharAt(buffer.length - 1)
                            } else if (buffer.length < VaultPinPolicy.MAX_LENGTH) {
                                buffer.append(key)
                            }
                            updateDots()
                        }
                    }
                    cell.addView(
                        keyView,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    )
                }
                row.addView(cell)
            }
            grid.addView(row)
        }
        body.addView(grid)

        messageView = VaultUi.message(this, "", VaultDesign.colorDanger)
        messageView.visibility = View.GONE
        body.addView(messageView)

        actionButton = VaultUi.primaryButton(this, if (stage == Stage.SETUP_PIN) "Continue" else "Unlock", onSubmit)
        actionButton.isEnabled = false
        actionButton.alpha = 0.4f
        body.addView(actionButton)

        biometricButton = onBiometric?.let { action ->
            VaultUi.secondaryButton(this, "Use fingerprint or face") { action() }.also { body.addView(it) }
        }

        updateDots()
        if (retryAtMs > System.currentTimeMillis()) startRetryCountdown()
    }

    private fun updateDots() {
        if (!::dotsRow.isInitialized) return
        dotsRow.removeAllViews()
        val count = maxOf(buffer.length, 6)
        for (index in 0 until count) {
            val filled = index < buffer.length
            dotsRow.addView(View(this).apply {
                val size = VaultDesign.dp(this@VaultLockActivity, if (filled) 12f else 8f)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    val gap = VaultDesign.dp(this@VaultLockActivity, VaultDesign.spaceXS)
                    marginStart = gap / 2
                    marginEnd = gap / 2
                }
                background = VaultDesign.surfaceDrawable(
                    this@VaultLockActivity,
                    if (filled) VaultDesign.colorAccent else VaultDesign.colorStroke,
                    VaultDesign.radiusFull,
                    Color.TRANSPARENT
                )
            })
        }
        if (!::actionButton.isInitialized) return
        val ready = buffer.length >= VaultPinPolicy.MIN_LENGTH
        actionButton.isEnabled = ready && retryAtMs <= System.currentTimeMillis()
        actionButton.alpha = if (actionButton.isEnabled) 1f else 0.4f
    }

    /**
     * Shows an inline error.
     *
     * `messageView` is created by [buildPinPad], which the recovery-key and
     * new-PIN stages do not call - so an incorrect recovery key used to throw
     * `UninitializedPropertyAccessException` and take the process down. A wrong
     * recovery key is a normal event and must produce a message, never a crash.
     * When there is no inline view yet, the message is attached to this stage's
     * body instead, so it is still visible and still belongs to this screen.
     */
    private fun showMessage(text: String, color: Int = VaultDesign.colorDanger) {
        if (::messageView.isInitialized) {
            messageView.text = text
            messageView.setTextColor(color)
            messageView.visibility = View.VISIBLE
            return
        }
        val inline = VaultUi.message(this, text, color)
        if (::body.isInitialized) {
            body.addView(inline)
        }
    }

    // ------------------------------------------------------------------
    // Setup
    // ------------------------------------------------------------------

    private fun submitSetupPin() {
        val pin = bufferChars()
        when (val validation = VaultPinPolicy.validate(pin)) {
            is VaultPinPolicy.Result.Rejected -> {
                pin.fill('\u0000')
                showMessage(describe(validation.reason))
                buffer.clear()
                updateDots()
            }
            VaultPinPolicy.Result.Ok -> {
                firstPin.fill('\u0000')
                firstPin = pin
                buffer.clear()
                stage = Stage.SETUP_CONFIRM
                render()
            }
        }
    }

    /** Copies the digit buffer into characters that can be wiped. */
    private fun bufferChars(): CharArray = CharArray(buffer.length) { buffer[it] }

    private fun submitConfirmPin() {
        val pin = bufferChars()
        if (!pin.contentEquals(firstPin)) {
            pin.fill('\u0000')
            buffer.clear()
            firstPin.fill('\u0000')
            stage = Stage.SETUP_PIN
            render()
            showMessage("The PINs do not match. Let's try again.")
            return
        }
        pin.fill('\u0000')
        buffer.clear()
        createVault(firstPin)
    }

    private fun createVault(pin: CharArray) {
        body.addView(VaultUi.busyRow(this, "Creating your Vault…"))
        actionButton.isEnabled = false
        io({
            try {
                manager.createVault(pin, biometricEnabled = false)
            } finally {
                pin.fill('\u0000')
                firstPin.fill('\u0000')
            }
        }) { result ->
            val outcome = result.getOrNull()
            when (outcome) {
                is VaultManager.CreateResult.Success -> {
                    recoveryCodeForSetup = outcome.recoveryCode
                    setupVaultId = outcome.vaultId
                    firstPin.fill('\u0000')
                    stage = Stage.SETUP_RECOVERY
                    render()
                }
                is VaultManager.CreateResult.InvalidPin -> {
                    stage = Stage.SETUP_PIN
                    render()
                    showMessage(describe(outcome.reason))
                }
                else -> {
                    stage = Stage.SETUP_PIN
                    render()
                    showMessage("The Vault could not be created. Your existing LumaOS data is untouched; please try again.")
                }
            }
        }
    }

    private fun finishSetup() {
        actionButton.isEnabled = false
        save("Your recovery key is not confirmed yet. Get a new one in the Security Centre.", {
            manager.confirmRecoverySaved()
        }) { result ->
            when {
                // The Vault locked while it was being created.
                result.isFailure -> onVaultLocked()
                manager.biometricAvailability() == VaultDeviceKeyGuard.Availability.AVAILABLE ->
                    promptBiometricEnrollment()
                else -> openHome()
            }
        }
    }

    /**
     * Enters the vault after a successful authentication.
     *
     * Order still matters, but not for the reason it used to. `startActivity` is
     * asynchronous, so the home screen is not yet started when the next line runs.
     * The lifecycle guard no longer infers "the user left" from that gap: it reads
     * the state of the other Vault activities and sees that this screen's successor
     * has already been created, so the hand-off is recognised as a hand-off with no
     * grace period involved. Starting home *before* finishing this screen keeps that
     * invariant true on every API level instead of relying on the guard to infer it,
     * and costs nothing.
     *
     * `FLAG_ACTIVITY_CLEAR_TOP | SINGLE_TOP` reuses an existing home screen rather
     * than stacking a second one after repeated unlocks.
     */
    private fun openHome() {
        // Read once from the launch intent, then consume it: a later lock/unlock on
        // this same activity must not navigate away from the home screen again.
        val destination = this.intent?.getStringExtra(EXTRA_DESTINATION)
        this.intent?.removeExtra(EXTRA_DESTINATION)
        val target = if (com.lumaos.pro.launcher.vault.core.VaultDestination.opensHiddenApps(destination)) {
            VaultHiddenAppsActivity::class.java
        } else {
            VaultHomeActivity::class.java
        }
        val next = Intent(this, target)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { startActivity(next) }
            .onFailure {
                // The only realistic failure is a misconfigured manifest. Say so
                // instead of finishing silently, which looked like a crash.
                showMessage("The Vault screen could not be opened. Please restart LumaOS Pro.")
                return
            }
        finish()
    }

    // ------------------------------------------------------------------
    // Unlock
    // ------------------------------------------------------------------

    private fun submitUnlock() {
        val pin = bufferChars()
        val locksSeen = manager.session.lockCount
        buffer.clear()
        actionButton.isEnabled = false
        if (manager.isSaving) {
            showMessage("Finishing a save first. The Vault opens as soon as that is done.", VaultDesign.colorTextSecondary)
        }
        io({
            try {
                manager.unlockWithPin(pin, locksSeen)
            } finally {
                pin.fill('\u0000')
            }
        }) { result ->
            when (val outcome = result.getOrNull()) {
                VaultManager.UnlockResult.Success -> openHome()
                is VaultManager.UnlockResult.WrongPin -> {
                    showMessage(
                        if (outcome.retryAfterMs > 0) {
                            "Wrong PIN. Wait ${seconds(outcome.retryAfterMs)} before trying again."
                        } else {
                            "Wrong PIN. Try again."
                        }
                    )
                    retryAtMs = System.currentTimeMillis() + outcome.retryAfterMs
                    updateDots()
                    if (outcome.retryAfterMs > 0) startRetryCountdown()
                }
                is VaultManager.UnlockResult.Throttled -> {
                    showMessage("Too many attempts. Wait ${seconds(outcome.retryAfterMs)} before trying again.")
                    retryAtMs = System.currentTimeMillis() + outcome.retryAfterMs
                    updateDots()
                    startRetryCountdown()
                }
                VaultManager.UnlockResult.NoPinConfigured -> {
                    stage = Stage.UNLOCK_RECOVERY
                    render()
                }
                VaultManager.UnlockResult.KeysInvalidated -> {
                    stage = Stage.UNLOCK_RECOVERY
                    render()
                    showMessage(
                        "Your PIN no longer works on this phone. Your content is intact: open the Vault with your " +
                            "recovery key, then choose a new PIN."
                    )
                }
                else -> {
                    showMessage(describe(outcome))
                    updateDots()
                }
            }
        }
    }

    private fun unlockWithRecovery(code: String) {
        if (recoveryCheckInFlight) return
        recoveryCheckInFlight = true
        val locksSeen = manager.session.lockCount
        val busy = VaultUi.busyRow(this, "Checking your recovery key…")
        body.addView(busy)
        io({ manager.unlockWithRecovery(code, locksSeen) }) { result ->
            recoveryCheckInFlight = false
            body.removeView(busy)
            when (val outcome = result.getOrNull()) {
                VaultManager.UnlockResult.Success -> {
                    buffer.clear()
                    stage = Stage.UNLOCK_NEW_PIN
                    render()
                }
                VaultManager.UnlockResult.WrongRecoveryKey ->
                    showMessage("That recovery key does not open this Vault. Check it against what you saved.")
                else -> showMessage(describe(outcome))
            }
        }
    }

    private fun submitNewPin() {
        val pin = bufferChars()
        when (val validation = VaultPinPolicy.validate(pin)) {
            is VaultPinPolicy.Result.Rejected -> {
                pin.fill('\u0000')
                showMessage(describe(validation.reason))
                buffer.clear()
                updateDots()
            }
            VaultPinPolicy.Result.Ok -> save("Your new PIN was not saved. Your recovery key still opens the Vault.", {
                try {
                    manager.setPinAfterRecovery(pin)
                } finally {
                    pin.fill('\u0000')
                }
            }) { result ->
                when (result.getOrNull()) {
                    VaultPinPolicy.Result.Ok -> openHome()
                    else -> showMessage("That PIN could not be saved. Try a different one.")
                }
            }
        }
    }

    private fun startRetryCountdown() {
        main.postDelayed({
            val remaining = retryAtMs - System.currentTimeMillis()
            if (remaining > 0) {
                if (!isFinishing && ::actionButton.isInitialized) {
                    actionButton.isEnabled = false
                    actionButton.alpha = 0.4f
                    if (::messageView.isInitialized && messageView.visibility == View.VISIBLE) {
                        showMessage("Too many attempts. Wait ${seconds(remaining)} before trying again.")
                    }
                }
                startRetryCountdown()
            } else if (::actionButton.isInitialized) {
                updateDots()
            }
        }, 1000)
    }

    // ------------------------------------------------------------------
    // Biometrics
    // ------------------------------------------------------------------

    private fun shouldOfferBiometric(): Boolean =
        manager.isBiometricEnabled() && manager.biometricAvailability() == VaultDeviceKeyGuard.Availability.AVAILABLE

    private fun promptBiometric() {
        val cipher = manager.prepareBiometricUnlock()
        if (cipher == null) {
            showMessage("Biometric unlock needs to be set up again. Use your PIN, then re-enable it in the Security Centre.", VaultDesign.colorWarning)
            return
        }
        biometricGate.authenticate(
            cipher = cipher,
            title = "Unlock LumaOS Vault",
            subtitle = null
        ) { outcome, authorised ->
            if (outcome != VaultBiometricGate.Outcome.SUCCESS || authorised == null) {
                if (outcome == VaultBiometricGate.Outcome.LOCKOUT) {
                    showMessage("Biometrics are locked. Use your PIN.")
                }
                return@authenticate
            }
            val locksSeen = manager.session.lockCount
            io({ manager.completeBiometricUnlock(authorised, locksSeen) }) { result ->
                when (val outcome = result.getOrNull()) {
                    VaultManager.UnlockResult.Success -> openHome()
                    VaultManager.UnlockResult.LockedMeanwhile -> showMessage(describe(outcome))
                    else -> showMessage("Biometric unlock was refused. Use your PIN.")
                }
            }
        }
    }

    private fun promptBiometricEnrollment() {
        val cipher = manager.prepareBiometricEnrollment()
        if (cipher == null) {
            openHome()
            return
        }
        biometricGate.authenticate(
            cipher = cipher,
            title = "Enable biometric unlock",
            subtitle = "Your fingerprint or face unseals your Vault key. Your PIN still works if it changes."
        ) { outcome, authorised ->
            if (outcome == VaultBiometricGate.Outcome.SUCCESS && authorised != null) {
                io({ manager.completeBiometricEnrollment(authorised) }) { openHome() }
            } else {
                openHome()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        biometricGate.cancel()
    }

    // ------------------------------------------------------------------

    private fun describe(outcome: VaultManager.UnlockResult?): String =
        if (outcome == VaultManager.UnlockResult.LockedMeanwhile) {
            "The screen went off before the Vault was open, so it stayed locked. Try again."
        } else {
            "The Vault could not be opened. Your data has not been changed."
        }

    private fun describe(reason: VaultPinPolicy.Reason): String = when (reason) {
        VaultPinPolicy.Reason.TOO_SHORT -> "Use at least ${VaultPinPolicy.MIN_LENGTH} digits. Eight or more is much safer."
        VaultPinPolicy.Reason.TOO_LONG -> "Use at most ${VaultPinPolicy.MAX_LENGTH} digits."
        VaultPinPolicy.Reason.NOT_DIGITS -> "Use digits only."
        VaultPinPolicy.Reason.REPEATED_DIGIT -> "That PIN is one repeated digit. Choose something less predictable."
        VaultPinPolicy.Reason.SEQUENTIAL -> "That PIN is a simple sequence. Choose something less predictable."
        VaultPinPolicy.Reason.ONLY_FEW_DIGITS -> "That PIN repeats only a couple of digits. Choose something less predictable."
    }

    private fun seconds(millis: Long): String {
        val total = (millis / 1000).coerceAtLeast(1)
        return if (total < 60) "$total seconds" else "${(total + 59) / 60} minutes"
    }
}

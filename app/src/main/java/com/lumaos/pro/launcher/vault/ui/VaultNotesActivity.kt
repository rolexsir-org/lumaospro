package com.lumaos.pro.launcher.vault.ui

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.widget.doAfterTextChanged
import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.core.VaultItemKind

/**
 * Private notes.
 *
 * The body is an encrypted object like any other file, and the editor is built to
 * keep it that way: no autofill, no personalised suggestions, no saving of the
 * field state into the activity bundle, and no preview text anywhere outside this
 * screen.
 *
 * Every way of leaving a note saves it: Back, another app, or the Vault locking. A
 * failed save never replaces the previous version - the old ciphertext is only deleted
 * after the new one is committed - and never closes the editor.
 */
class VaultNotesActivity : VaultScreenActivity() {

    private lateinit var container: LinearLayout

    /** The open note, or null while the list is showing. */
    private var editor: Editor? = null

    private class Editor(val draft: VaultNoteDraft, val title: EditText, val body: EditText)

    /** An open note on its way to the next instance of this screen. In memory only. */
    private class Handover(val draft: VaultNoteDraft, val title: String, val body: String)

    override fun onCreateContent(): View {
        val scroll = ScrollView(this).apply { isFillViewport = true }
        container = scrollColumn()
        scroll.addView(container)
        val open = lastNonConfigurationInstance as? Handover
        if (open != null) showEditor(open.draft, open.title, open.body) else render()
        return scroll
    }

    override fun onResume() {
        super.onResume()
        if (manager.session.isUnlocked && editor == null) render()
    }

    override fun onStop() {
        // Android may end this process at any moment from here on.
        keepText()
        super.onStop()
    }

    override fun onVaultLocking() {
        keepText()
        // Handed over: what happens to this screen now no longer concerns the note.
        editor = null
    }

    override fun onRetainNonConfigurationInstance(): Any? =
        editor?.let { Handover(it.draft, it.title.text.toString(), it.body.text.toString()) }

    private fun render() {
        editor = null
        interceptBack(null)
        container.removeAllViews()
        container.addView(header("Notes", "Text that never leaves the Vault") { finish() })
        container.addView(VaultUi.primaryButton(this, "New note") { openNote(null) })

        val notes = manager.items(setOf(VaultItemKind.NOTE))
        container.addView(VaultUi.spacer(this, VaultDesign.spaceLG))
        container.addView(VaultUi.sectionHeader(this, "Notes · ${notes.size}"))
        if (notes.isEmpty()) {
            container.addView(
                VaultUi.emptyState(
                    this,
                    "No notes yet",
                    "Write down recovery codes, account details or anything you would rather keep inside the Vault."
                )
            )
            return
        }
        for (note in notes) {
            container.addView(
                VaultUi.tile(this, VaultIcons.notes(this), note.name, "Encrypted · tap to open") {
                    openNote(note)
                }
            )
        }
    }

    private fun openNote(note: VaultItem?) {
        val body = if (note == null) "" else runCatching { manager.readNote(note) }.getOrElse {
            // An empty editor in its place would overwrite the note at the first save.
            toast("This note could not be opened. It has not been changed.")
            return
        }
        showEditor(VaultNoteDraft(manager, note, body), note?.name.orEmpty(), body)
    }

    private fun showEditor(draft: VaultNoteDraft, title: String, body: String) {
        container.removeAllViews()
        container.addView(
            header(
                if (draft.isNew) "New note" else "Edit note",
                "Saved by leaving this screen",
                onBack = { saveAndClose() }
            )
        )

        val titleField = privateField("Title").apply { setText(title) }
        container.addView(titleField, matchWidth())

        val bodyField = privateField("Write something private…").apply {
            minLines = 8
            gravity = Gravity.TOP
            setSingleLine(false)
            setText(body)
            setPadding(
                VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceMD),
                VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceMD),
                VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceMD),
                VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceMD)
            )
            background = VaultDesign.surfaceDrawable(this@VaultNotesActivity, VaultDesign.colorCard, VaultDesign.radiusLarge)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceXS) }
        }
        container.addView(bodyField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        container.addView(VaultUi.primaryButton(this, "Save and close") { saveAndClose() })
        container.addView(VaultUi.secondaryButton(this, "Discard") { discard() })

        // Typing never reaches this window, only the keyboard's, so without this the
        // Vault would time out in the middle of a sentence.
        for (field in listOf(titleField, bodyField)) field.doAfterTextChanged { manager.session.touch() }
        editor = Editor(draft, titleField, bodyField)
        interceptBack { saveAndClose() }
    }

    /**
     * A text field whose copy and cut actions mark the clip sensitive.
     *
     * The platform's own Copy action writes an ordinary clip, so it is intercepted
     * here: the selection is copied with `EXTRA_IS_SENSITIVE` set, and only then is a
     * cut applied. Everything else (selection, paste, select-all) falls through to the
     * platform, so copying still works exactly as the user expects.
     */
    private inner class SensitiveField(context: android.content.Context) : EditText(context) {

        override fun onTextContextMenuItem(id: Int): Boolean {
            if (id == android.R.id.copy || id == android.R.id.cut) {
                val start = selectionStart
                val end = selectionEnd
                val from = minOf(start, end)
                val to = maxOf(start, end)
                val content = text
                if (content != null && from >= 0 && to > from && to <= content.length) {
                    val selected = content.subSequence(from, to).toString()
                    val copied = VaultClipboard.copySensitive(
                        this@VaultNotesActivity,
                        "LumaOS Vault note",
                        selected
                    )
                    if (!copied) {
                        // Never fall back to an unmarked copy: it would silently give
                        // the platform an ordinary clip of Vault content.
                        android.widget.Toast.makeText(
                            this@VaultNotesActivity,
                            "This device did not accept the copy.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        return true
                    }
                    if (id == android.R.id.cut) text?.delete(from, to)
                    return true
                }
            }
            return super.onTextContextMenuItem(id)
        }
    }

    private fun privateField(hint: String): EditText = SensitiveField(this).apply {
        this.hint = hint
        // A private note must not be learned, autofilled or restored from a bundle.
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        isSaveEnabled = false
        setTextColor(VaultDesign.colorTextPrimary)
        setHintTextColor(VaultDesign.colorTextTertiary)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, VaultDesign.typeBodySp)
        setPadding(
            VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceMD),
            VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceSM),
            VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceMD),
            VaultDesign.dp(this@VaultNotesActivity, VaultDesign.spaceSM)
        )
        background = VaultDesign.surfaceDrawable(this@VaultNotesActivity, VaultDesign.colorCard, VaultDesign.radiusMedium)
    }

    private fun matchWidth(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    /** Saves what has been typed so far and leaves the note open. */
    private fun keepText() {
        val open = editor ?: return
        saveText(open) { result -> if (result.isFailure) toast(NOT_SAVED) }
    }

    private fun saveAndClose() {
        val open = editor ?: return
        // Anything typed while this is on its way would be lost when the note closes.
        setEditable(open, false)
        saveText(open) { result ->
            if (editor !== open) return@saveText
            if (result.isSuccess) {
                render()
            } else {
                setEditable(open, true)
                toast(NOT_SAVED)
            }
        }
    }

    private fun saveText(open: Editor, then: (Result<Unit>) -> Unit) {
        val title = open.title.text.toString()
        val body = open.body.text.toString()
        save("Your last change to a note could not be saved.", { open.draft.save(title, body) }, then)
    }

    private fun setEditable(open: Editor, editable: Boolean) {
        open.title.isEnabled = editable
        open.body.isEnabled = editable
    }

    private fun discard() {
        val open = editor ?: return
        render()
        save("The note could not be put back as it was.", { open.draft.discard() }) { result ->
            if (result.isFailure) toast("The note could not be put back as it was.")
            if (editor == null) render()
        }
    }

    private companion object {
        const val NOT_SAVED = "The note could not be saved. Your text is still here."
    }
}

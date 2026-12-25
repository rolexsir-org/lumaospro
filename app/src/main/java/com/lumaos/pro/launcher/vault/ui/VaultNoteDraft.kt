package com.lumaos.pro.launcher.vault.ui

import com.lumaos.pro.launcher.vault.core.VaultItem
import com.lumaos.pro.launcher.vault.platform.VaultManager

/**
 * One note while it is being edited: what of it is in the Vault, and what it was before.
 *
 * Holds no views, so it outlives a rotation. [save] and [discard] run on the Vault's lane,
 * where they are queued in order: the second save of a new note finds the item that the
 * first one made, instead of making another.
 */
internal class VaultNoteDraft(private val manager: VaultManager, note: VaultItem?, body: String) {

    private data class Text(val title: String, val body: String)

    private val original = note?.let { Text(it.name, body) }
    private var item = note
    private var saved = original

    /** True for a note that did not exist when it was opened. */
    val isNew: Boolean get() = original == null

    /** Saves what has been typed. Does nothing for an unchanged note or an empty new one. */
    fun save(title: String, body: String) {
        if (item == null && title.isBlank() && body.isBlank()) return
        val text = Text(title.trim().ifBlank { UNTITLED }, body)
        if (text != saved) write(text)
    }

    /** Puts the note back as it was when it was opened, also when it was saved in between. */
    fun discard() {
        if (saved == original) return
        if (original != null) {
            write(original)
        } else {
            item?.let(manager::delete)
            item = null
            saved = null
        }
    }

    private fun write(text: Text) {
        val current = item
        item = if (current == null) {
            manager.addNote(text.title, text.body)
        } else {
            manager.updateNote(current, text.title, text.body)
        }
        saved = text
    }

    private companion object {
        const val UNTITLED = "Untitled note"
    }
}

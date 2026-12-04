package com.alp.compound

import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The Notes screen (📝 at the top right). Stage A: developer notes, moved here from Data. */
class NotesScreen(private val a: MainActivity) {
    fun render() {
        a.subHeader("Notes")
        val cd = a.card()
        a.label("Developer notes", 17f, bold = true, parent = cd)
        cd.addView(a.button("Add note", primary = false) { edit(null) }, a.full())
        for (n in a.d.notes.filter { it.developer }.sortedByDescending { it.created }) {
            a.listRow(cd, n.headline(), "", if (n.open) "Open" else "Done") { edit(n) }
        }
    }

    fun renderEditor() = render()
    fun closeEditor() {}

    private fun edit(n: Note?) {
        val et = EditText(a)
        et.setText(n?.text ?: "")
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        et.minLines = 3
        et.gravity = Gravity.TOP or Gravity.START
        MaterialAlertDialogBuilder(a)
            .setTitle("Developer note")
            .setView(a.padded(et))
            .setPositiveButton("Save") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) {
                    if (n == null) a.d.notes.add(Note(section = "developer", text = t)) else { n.text = t; n.lastModified = nowMs() }
                    a.store.save(); a.render()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

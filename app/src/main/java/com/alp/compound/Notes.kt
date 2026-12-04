package com.alp.compound

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

// 0.6: Notes, rebuilt from Summit's Notes in Compound's style (no course notes, no tasks, no sync).
// Productivity / Gym / Developer at the top, search over all notes, folders and Hide in every list.

const val REQ_NOTE_CAMERA = 6
const val REQ_NOTE_GALLERY = 7

private val TYPES = listOf("bug" to "Bug", "idea" to "Idea", "change" to "Change")
private val SECTIONS = listOf("productivity" to "Productivity", "gym" to "Gym", "developer" to "Developer")

fun typeName(type: String): String = TYPES.firstOrNull { it.first == type }?.second ?: "Idea"

fun appVersion(ctx: Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}

/** Hidden by hand, or pinned to a day that is over (it keeps its pin). */
fun Note.hiddenNow(today: LocalDate): Boolean = hidden || (pin?.let { LocalDate.parse(it).isBefore(today) } == true)

/** Gym notes linked to an exercise: the permanent cues shown at the top of it in a workout. */
fun AppData.cuesFor(exercise: String): List<Note> =
    notes.filter { it.section == "gym" && !it.hidden && it.exercise.equals(exercise, ignoreCase = true) }.sortedBy { it.created }

/** Exercise names from my programs, A–Z. */
fun AppData.programExercises(): List<String> =
    programs.flatMap { p -> p.exercises.map { it.name } }.distinctBy { it.lowercase(Locale.ENGLISH) }.sortedBy { it.lowercase(Locale.ENGLISH) }

/** All open developer notes as one prompt for Claude, grouped by type, with the app version and the data line. */
fun claudePrompt(ctx: Context, d: AppData): Pair<String, Int> {
    val open = d.notes.filter { it.developer && it.open }.sortedBy { it.created }
    val version = appVersion(ctx).ifEmpty { "?" }
    val sb = StringBuilder()
    sb.append("Update my Android app Compound (repo: Alpcont/compound). Follow the repo's CLAUDE.md.\n")
    sb.append("I'm on version $version, exported ${LocalDate.now()}. These are my open notes about the app:\n")
    for ((type, name) in TYPES) {
        val group = open.filter { it.type == type }
        if (group.isEmpty()) continue
        sb.append("\n").append(if (name == "Change") "CHANGES" else name.uppercase(Locale.ENGLISH) + "S").append("\n")
        for ((i, n) in group.withIndex()) {
            val day = Instant.ofEpochMilli(n.created).atZone(ZoneId.systemDefault()).toLocalDate()
            sb.append(i + 1).append(". [").append(day).append("] ").append(n.headline()).append("\n")
            val rest = if (n.title.isBlank()) n.text.trim().substringAfter('\n', "").trim() else n.text.trim()
            for (line in rest.lines()) if (line.isNotBlank()) sb.append("   ").append(line.trim()).append("\n")
            for (c in n.items) sb.append("   - ").append(if (c.done) "[done] " else "").append(c.text).append("\n")
        }
    }
    sb.append("\nData on the device: ${d.sessions.size} workouts, ${d.weights.size} weigh-ins, ${d.cardio.size} cardio, ")
    sb.append("${d.programs.size} programs (${d.programs.joinToString(", ") { it.name }}).\n")
    sb.append("\nKeep all existing features and saved data working. When done: the build must pass on GitHub Actions; ")
    sb.append("tell me what changed, the download link, and a short checklist to test on my phone.")
    return Pair(sb.toString(), open.size)
}

class NotesScreen(private val a: MainActivity) {
    private val d get() = a.d
    private var query = ""
    private var folderOpen: String? = null
    private var hiddenOpen = false
    private fun dp(v: Int) = a.dp(v)
    private fun c(id: Int) = a.c(id)

    /** "productivity", "gym" or "developer". */
    private fun mode(): String = a.ui.getString("notesMode", "productivity") ?: "productivity"

    // ---------------- The list ----------------

    fun render() {
        a.content.addView(a.small("‹ Back") { a.go(a.returnTab) })
        val head = a.row(a.content)
        a.label("Notes", 32f, bold = true, parent = head).apply {
            setPadding(dp(4), 0, 0, dp(4))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        head.addView(a.button("+  New note") { newNote() })

        // Productivity / Gym / Developer.
        val seg = LinearLayout(a)
        seg.background = GradientDrawable().apply { setColor(c(R.color.field)); cornerRadius = dp(14).toFloat() }
        seg.setPadding(dp(4), dp(4), dp(4), dp(4))
        for ((value, label) in SECTIONS) {
            val on = mode() == value
            val b = TextView(a)
            b.text = label
            b.textSize = 14f
            b.gravity = Gravity.CENTER
            b.typeface = Fonts.manrope(a, if (on) 800 else 600)
            b.setTextColor(c(if (on) R.color.on_brand else R.color.text_secondary))
            if (on) b.background = GradientDrawable().apply { setColor(c(R.color.brand)); cornerRadius = dp(11).toFloat() }
            b.setOnClickListener {
                a.ui.edit().putString("notesMode", value).apply()
                query = ""
                folderOpen = null
                hiddenOpen = false
                a.render()
            }
            seg.addView(b, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        a.content.addView(seg, a.full(12))

        // Search over all notes; the results update while typing.
        val search = EditText(a)
        search.hint = "🔍  Search all notes"
        search.textSize = 15f
        search.isSingleLine = true
        search.inputType = InputType.TYPE_CLASS_TEXT
        search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.setTextColor(c(R.color.text_primary))
        search.setHintTextColor(c(R.color.text_secondary))
        search.background = GradientDrawable().apply { setColor(c(R.color.surface)); cornerRadius = dp(14).toFloat() }
        search.setPadding(dp(14), dp(12), dp(14), dp(12))
        search.setText(query)
        a.content.addView(search, a.full(12))

        val list = LinearLayout(a)
        list.orientation = LinearLayout.VERTICAL
        a.content.addView(list)
        fill(list)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString() ?: ""
                fill(list)
            }
        })
    }

    private fun empty(into: LinearLayout, text: String) {
        a.label(text, 14f, secondary = true, parent = into).setPadding(dp(4), dp(16), dp(4), dp(8))
    }

    private fun section(into: LinearLayout, text: String) {
        val t = a.label(text.uppercase(Locale.ENGLISH), 11f, bold = true, secondary = true, parent = into)
        t.letterSpacing = 0.08f
        t.setPadding(dp(4), dp(20), 0, dp(2))
    }

    private fun matches(n: Note, q: String): Boolean =
        n.title.contains(q, true) || n.text.contains(q, true) || n.items.any { it.text.contains(q, true) } || n.exercise.contains(q, true)

    private fun fill(list: LinearLayout) {
        list.removeAllViews()
        val today = LocalDate.now()
        val q = query.trim()
        if (q.isNotEmpty()) {
            val found = d.notes.filter { matches(it, q) }.sortedByDescending { it.lastModified }
            section(list, "${found.size} note${if (found.size == 1) "" else "s"} found")
            if (found.isEmpty()) empty(list, "Nothing matches \"$q\".")
            for (n in found) list.addView(card(n, today))
            return
        }
        when (mode()) {
            "developer" -> developer(list, today)
            "gym" -> {
                val notes = d.notes.filter { it.section == "gym" }
                if (notes.isEmpty() && d.folders.none { it.section == "gym" })
                    empty(list, "Gym notes: cues for an exercise (\"seat 4, grip wide\" shows every time it comes up in a workout), " +
                        "plans, and your reflections after a workout. Tap + New note.")
                grouped(list, notes, "gym", today) { visible ->
                    val pinned = visible.filter { it.pin != null }.sortedBy { it.pin }
                    val cues = visible.filter { it !in pinned && it.exercise.isNotBlank() }.sortedBy { it.exercise.lowercase(Locale.ENGLISH) }
                    val rest = visible.filter { it !in pinned && it !in cues }.sortedByDescending { it.lastModified }
                    if (pinned.isNotEmpty()) { section(list, "Pinned to a day"); pinned.forEach { list.addView(card(it, today)) } }
                    if (cues.isNotEmpty()) { section(list, "Exercise cues"); cues.forEach { list.addView(card(it, today)) } }
                    if (rest.isNotEmpty()) {
                        if (pinned.isNotEmpty() || cues.isNotEmpty()) section(list, "Other notes")
                        rest.forEach { list.addView(card(it, today)) }
                    }
                }
            }
            else -> {
                val notes = d.notes.filter { it.section == "productivity" }
                if (notes.isEmpty() && d.folders.none { it.section == "productivity" })
                    empty(list, "Ideas, lists, plans. Pin a note to a day to see it on Today that day. Tap + New note.")
                grouped(list, notes, "productivity", today) { visible ->
                    val pinned = visible.filter { it.pin != null }.sortedBy { it.pin }
                    val rest = visible.filter { it !in pinned }.sortedByDescending { it.lastModified }
                    if (pinned.isNotEmpty()) { section(list, "Pinned to a day"); pinned.forEach { list.addView(card(it, today)) } }
                    if (rest.isNotEmpty()) {
                        if (pinned.isNotEmpty()) section(list, "Other notes")
                        rest.forEach { list.addView(card(it, today)) }
                    }
                }
            }
        }
    }

    /** The Copy for Claude bar, What's new, filter chips, then the developer notes. */
    private fun developer(list: LinearLayout, today: LocalDate) {
        val notes = d.notes.filter { it.developer }
        val open = notes.filter { it.open }
        val bar = LinearLayout(a)
        bar.orientation = LinearLayout.VERTICAL
        bar.background = GradientDrawable().apply { setColor(c(R.color.brand_container)); cornerRadius = dp(20).toFloat() }
        bar.setPadding(dp(18), dp(16), dp(18), dp(16))
        list.addView(bar, a.full(14))
        a.label("${open.size} open note${if (open.size == 1) "" else "s"}", 18f, bold = true, parent = bar).setTextColor(c(R.color.on_brand_container))
        val counts = TYPES.mapNotNull { (key, name) ->
            val n = open.count { it.type == key }
            if (n == 0) null else "$n " + (if (n == 1) name.lowercase(Locale.ENGLISH) else name.lowercase(Locale.ENGLISH) + "s")
        }
        a.label((counts + "Compound ${appVersion(a)}").joinToString("  ·  "), 13f, parent = bar).setTextColor(c(R.color.on_brand_container))
        val br = a.row(bar)
        br.setPadding(0, dp(10), 0, 0)
        val copy = a.button("Copy for Claude") {
            if (open.isEmpty()) { a.toast("No open developer notes to copy."); return@button }
            val (prompt, count) = claudePrompt(a, d)
            a.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Compound notes for Claude", prompt))
            a.toast("Copied $count open note${if (count == 1) "" else "s"}. Paste it in Claude. Mark notes Done when they're fixed.")
        }
        br.addView(copy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        br.addView(a.button("Share", primary = false) {
            if (open.isEmpty()) { a.toast("No open developer notes to share."); return@button }
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, claudePrompt(a, d).first)
            a.startActivity(Intent.createChooser(i, "Share notes for Claude"))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        if (open.isEmpty()) copy.alpha = 0.5f
        list.addView(a.small("What's new  ›") { showWhatsNew(a, fresh = false) })

        // Filter chips: Open, Bug, Idea, Change, Done.
        val filter = a.ui.getString("notesFilter", "open") ?: "open"
        val chips = LinearLayout(a)
        val hs = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
        list.addView(hs, a.full(6))
        for ((key, label) in listOf("open" to "Open", "bug" to "Bug", "idea" to "Idea", "change" to "Change", "done" to "Done")) {
            val v = a.chip(label) { a.ui.edit().putString("notesFilter", key).apply(); fill(list) }
            a.styleChip(v, filter == key)
            chips.addView(v)
        }
        val shown = when (filter) {
            "done" -> notes.filter { !it.open }.sortedByDescending { it.lastModified }
            "open" -> open.sortedBy { it.created }
            else -> open.filter { it.type == filter }.sortedBy { it.created }
        }
        if (notes.isEmpty()) empty(list, "Bugs, ideas and changes for Compound itself. \"Copy for Claude\" turns the open ones into one prompt.")
        else if (shown.isEmpty()) empty(list, if (filter == "done") "Nothing marked Done yet." else "No open notes here.")
        grouped(list, shown, "developer", today) { visible -> visible.forEach { list.addView(card(it, today)) } }
    }

    /** "Today, 09:12", "Yesterday", "24 Nov". */
    private fun stamp(ms: Long, today: LocalDate): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        return when (val day = t.toLocalDate()) {
            today -> String.format(Locale.US, "Today, %02d:%02d", t.hour, t.minute)
            today.minusDays(1) -> "Yesterday"
            else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMM" else "d MMM yyyy", Locale.ENGLISH))
        }
    }

    private fun relDay(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    }

    /** Tag colours (text, background) for Bug / Idea / Change, in light and dark. */
    private fun tagColors(type: String): Pair<Int, Int> {
        val night = (a.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return when (type) {
            "bug" -> if (!night) 0xFFB42E2E.toInt() to 0xFFFCE8E6.toInt() else 0xFFFF8A80.toInt() to 0xFF3A1E1E.toInt()
            "change" -> if (!night) 0xFF6A3FB8.toInt() to 0xFFEFE8FB.toInt() else 0xFFC7A8FF.toInt() to 0xFF2B2140.toInt()
            else -> if (!night) 0xFF2459B3.toInt() to 0xFFE5EEFC.toInt() else 0xFF8DB8FF.toInt() to 0xFF1B2A44.toInt()
        }
    }

    fun card(n: Note, today: LocalDate): View {
        val cd = LinearLayout(a)
        cd.orientation = LinearLayout.VERTICAL
        cd.background = GradientDrawable().apply { setColor(c(R.color.surface)); cornerRadius = dp(18).toFloat() }
        cd.setPadding(dp(16), dp(14), dp(16), dp(14))
        cd.layoutParams = a.full(10)
        val top = a.row(cd)
        fun tag(text: String, fg: Int, bg: Int) {
            val t = a.label(text, 11f, bold = true, parent = top)
            t.letterSpacing = 0.05f
            t.setTextColor(fg)
            t.background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(7).toFloat() }
            t.setPadding(dp(8), dp(3), dp(8), dp(3))
            (t.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
        }
        val brand = c(R.color.brand)
        val soft = c(R.color.brand_container)
        when {
            n.kind == "reflection" -> tag("REFLECTION", c(R.color.on_brand_container), soft)
            n.developer -> {
                val (fg, bg) = tagColors(n.type)
                tag(typeName(n.type).uppercase(Locale.ENGLISH), fg, bg)
                if (!n.open) tag(if (n.doneIn.isNotEmpty()) "DONE IN ${n.doneIn}" else "DONE", c(R.color.text_secondary), c(R.color.field))
            }
            else -> n.pin?.let { tag("PINNED · " + relDay(LocalDate.parse(it), today).uppercase(Locale.ENGLISH), c(R.color.on_brand_container), soft) }
        }
        if (n.section == "gym" && n.exercise.isNotBlank()) tag(n.exercise.uppercase(Locale.ENGLISH), brand, c(R.color.field))
        a.label(stamp(n.created, today), 12f, secondary = true, parent = top)

        val title = a.label(n.headline(), 16f, bold = true, parent = cd)
        title.maxLines = 2
        title.ellipsize = TextUtils.TruncateAt.END
        title.setPadding(0, dp(8), 0, 0)
        if (n.developer && !n.open) {
            title.setTextColor(c(R.color.text_secondary))
            title.paintFlags = title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        }
        val body = n.text.trim().let { if (n.title.isBlank()) it.substringAfter('\n', "").trim() else it }
        if (body.isNotEmpty()) {
            val tv = a.label(body, 14f, secondary = true, parent = cd)
            tv.maxLines = 3
            tv.ellipsize = TextUtils.TruncateAt.END
            tv.setPadding(0, dp(4), 0, 0)
        }
        val extra = mutableListOf<String>()
        val photos = NotePhotos.list(a, n.id).size
        if (photos > 0) extra.add("$photos photo${if (photos == 1) "" else "s"}")
        if (n.items.isNotEmpty()) extra.add("${n.items.count { it.done }}/${n.items.size} ticked")
        if (extra.isNotEmpty()) a.label(extra.joinToString("  ·  "), 12f, secondary = true, parent = cd).setPadding(0, dp(6), 0, 0)
        cd.setOnClickListener { open(n) }
        cd.setOnLongClickListener { noteMenu(n, cd); true }
        return cd
    }

    // ---------------- Folders and Hidden ----------------

    private fun sectionOf(n: Note): String = n.section

    /** The folders on top (or the open folder's notes), then the visible notes, then "Hidden (n)", folded. */
    private fun grouped(list: LinearLayout, all: List<Note>, section: String, today: LocalDate, show: (List<Note>) -> Unit) {
        val folders = d.folders.filter { it.section == section }.sortedBy { it.name.lowercase(Locale.ENGLISH) }
        val open = folders.firstOrNull { it.id == folderOpen }
        if (open == null) folderOpen = null
        val here = if (open != null) all.filter { it.folder == open.id } else all.filter { n -> folders.none { it.id == n.folder } }
        if (open != null) {
            list.addView(a.small("‹ All notes") { folderOpen = null; a.render() })
            val name = a.label("📁 " + open.name, 22f, bold = true, parent = list)
            name.setPadding(dp(4), dp(4), 0, 0)
            name.setOnLongClickListener { folderMenu(open, name); true }
            if (here.isEmpty()) empty(list, "No notes in this folder yet. Tap + New note to write one here, or hold a note → Move to folder.")
        } else {
            for (f in folders) list.addView(folderRow(f, all.count { it.folder == f.id && !it.hiddenNow(today) }))
            list.addView(a.small("+  New folder") { nameFolder(null, section) })
        }
        show(here.filter { !it.hiddenNow(today) })
        val hidden = here.filter { it.hiddenNow(today) }.sortedByDescending { it.lastModified }
        if (hidden.isNotEmpty()) {
            val head = a.label("Hidden (${hidden.size})  " + (if (hiddenOpen) "⌄" else "›"), 15f, bold = true, secondary = true, parent = list)
            head.setPadding(dp(4), dp(24), dp(16), dp(6))
            head.setOnClickListener { hiddenOpen = !hiddenOpen; a.render() }
            if (hiddenOpen) for (n in hidden) list.addView(card(n, today).also { it.alpha = 0.6f })
        }
    }

    private fun folderRow(f: Folder, count: Int): View {
        val r = LinearLayout(a)
        r.gravity = Gravity.CENTER_VERTICAL
        r.background = GradientDrawable().apply { setColor(c(R.color.surface)); cornerRadius = dp(16).toFloat() }
        r.setPadding(dp(16), dp(14), dp(16), dp(14))
        r.layoutParams = a.full(8)
        a.label("📁", 18f, parent = r)
        a.label(f.name, 15f, bold = true, parent = r).apply {
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        a.label("$count  ›", 14f, secondary = true, parent = r)
        r.setOnClickListener { folderOpen = f.id; hiddenOpen = false; a.render() }
        r.setOnLongClickListener { folderMenu(f, r); true }
        return r
    }

    /** New folder (`f` null) or a new name for one. */
    private fun nameFolder(f: Folder?, section: String) {
        a.askText(if (f == null) "New folder" else "Rename folder", f?.name ?: "", "Folder name, e.g. Machines") { text ->
            val name = text.trim()
            if (name.isEmpty()) return@askText
            val folder = f ?: Folder(section = section).also { d.folders.add(it) }
            folder.name = name
            folder.lastModified = nowMs()
            a.store.save()
            a.render()
        }
    }

    private fun folderMenu(f: Folder, anchor: View) {
        val m = PopupMenu(a, anchor, Gravity.END)
        m.menu.add(0, 1, 0, "Rename")
        m.menu.add(0, 2, 0, "Delete")
        m.setOnMenuItemClickListener {
            if (it.itemId == 1) nameFolder(f, f.section) else {
                val inside = d.notes.filter { n -> n.folder == f.id }
                fun drop(keepNotes: Boolean) {
                    for (n in inside) {
                        if (keepNotes) { n.folder = ""; n.lastModified = nowMs() }
                        else { NotePhotos.deleteAll(a, n.id); d.notes.remove(n) }
                    }
                    d.folders.remove(f)
                    if (folderOpen == f.id) folderOpen = null
                    a.store.save()
                    a.render()
                }
                val b = MaterialAlertDialogBuilder(a).setTitle("Delete folder \"${f.name}\"?")
                if (inside.isEmpty()) b.setPositiveButton("Delete") { _, _ -> drop(true) }
                else b.setMessage("It has ${inside.size} note${if (inside.size == 1) "" else "s"}. Keep them (they move out of the folder) or delete them too?")
                    .setPositiveButton("Keep the notes") { _, _ -> drop(true) }
                    .setNeutralButton("Delete notes too") { _, _ -> drop(false) }
                b.setNegativeButton("Cancel", null).show()
            }
            true
        }
        m.show()
    }

    /** Hold a note: hide or unhide it, move it into or out of a folder. */
    private fun noteMenu(n: Note, anchor: View) {
        val today = LocalDate.now()
        val m = PopupMenu(a, anchor, Gravity.END)
        val autoHidden = !n.hidden && n.hiddenNow(today)
        if (!autoHidden) m.menu.add(0, 1, 0, if (n.hidden) "Unhide" else "Hide")
        if (autoHidden) m.menu.add(0, 4, 0, "Unhide (remove the past pin)")
        m.menu.add(0, 2, 0, "Move to folder…")
        if (n.folder.isNotEmpty()) m.menu.add(0, 3, 0, "Take out of folder")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> n.hidden = !n.hidden
                3 -> n.folder = ""
                4 -> { n.pin = null; n.hidden = false }
                2 -> {
                    val folders = d.folders.filter { f -> f.section == sectionOf(n) }.sortedBy { f -> f.name.lowercase(Locale.ENGLISH) }
                    if (folders.isEmpty()) {
                        a.toast("No folders here yet: tap \"+ New folder\" first.")
                        return@setOnMenuItemClickListener true
                    }
                    MaterialAlertDialogBuilder(a).setTitle("Move to").setItems(folders.map { f -> f.name }.toTypedArray()) { _, i ->
                        n.folder = folders[i].id
                        n.lastModified = nowMs()
                        a.store.save()
                        a.render()
                    }.show()
                    return@setOnMenuItemClickListener true
                }
            }
            n.lastModified = nowMs()
            a.store.save()
            a.render()
            true
        }
        m.show()
    }

    // ---------------- One note (tab 7) ----------------

    private var ed: Note? = null
    private var edNew = false
    private var edHash = ""
    private var editorFrom = 6
    private lateinit var checklist: LinearLayout
    private lateinit var options: LinearLayout
    private lateinit var photosBox: LinearLayout
    private var textInput: EditText? = null

    private fun newNote() {
        val n = Note(section = mode(), folder = folderOpen ?: "")
        startEditing(n, true)
    }

    /** Opens a note from anywhere (Notes, Today, a workout). */
    fun open(n: Note) = startEditing(n, false)

    private fun startEditing(n: Note, isNew: Boolean) {
        ed = n
        edNew = isNew
        edHash = n.toJson().toString()
        editorFrom = if (a.tab >= 5) 6 else a.tab
        a.go(7)
    }

    /** Back from the editor: to Notes, or to the screen it was opened from. */
    fun backTarget(): Int = editorFrom

    fun renderEditor() {
        val n = ed ?: run { a.tab = 6; render(); return }
        val name = SECTIONS.firstOrNull { it.first == n.section }?.second ?: "Note"
        a.content.addView(a.small(if (editorFrom == 6) "‹ Notes" else "‹ Back") { a.closeNote() })
        a.label(if (n.developer) "Developer note" else "$name note", 26f, bold = true).setPadding(dp(4), 0, 0, dp(4))

        val cd = a.card()
        val title = EditText(a)
        title.hint = when {
            n.developer -> "What is it? e.g. Rest timer too quiet"
            n.section == "gym" -> "Title, e.g. Leg press setup"
            else -> "Title"
        }
        title.textSize = 20f
        title.typeface = Fonts.manrope(a, 700)
        title.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        title.setTextColor(c(R.color.text_primary))
        title.setHintTextColor(c(R.color.text_secondary))
        title.background = null
        title.setText(n.title)
        cd.addView(title)
        title.addTextChangedListener(watch { n.title = it.trim() })

        val text = EditText(a)
        text.hint = if (n.developer) "Details: what happens, what you expected, where" else "Write anything"
        text.textSize = 16f
        text.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        text.minLines = 4
        text.gravity = Gravity.TOP or Gravity.START
        text.setTextColor(c(R.color.text_primary))
        text.setHintTextColor(c(R.color.text_secondary))
        text.background = GradientDrawable().apply { setColor(c(R.color.field)); cornerRadius = dp(14).toFloat() }
        text.setPadding(dp(14), dp(12), dp(14), dp(12))
        text.setText(n.text)
        cd.addView(text, a.full(8))
        textInput = text
        // Bullets: the button, "- " or "* " at the start of a line; Enter continues, Enter on an empty bullet ends.
        text.addTextChangedListener(BulletWatcher(text))
        text.addTextChangedListener(watch { n.text = it.trimEnd() })
        val bullet = a.chip("●  Bullet") { toggleBullet(text) }
        a.styleChip(bullet, false)
        cd.addView(bullet, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // Photos: Productivity and Gym notes. Kept on this device only.
        photosBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        if (!n.developer) a.card().addView(photosBox)
        renderPhotos()

        val cl = a.card()
        a.label("Checklist", 15f, bold = true, parent = cl)
        checklist = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        cl.addView(checklist)
        renderChecklist()
        addItemRow(cl)

        options = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        a.card().addView(options)
        renderOptions()

        val ac = a.card()
        ac.addView(a.button("Done") { a.closeNote() }, a.full(0))
        if (!edNew) ac.addView(a.button("Delete note", primary = false) {
            MaterialAlertDialogBuilder(a).setMessage("Delete this note?")
                .setPositiveButton("Delete") { _, _ ->
                    NotePhotos.deleteAll(a, n.id)
                    d.notes.remove(n)
                    a.store.save()
                    ed = null
                    a.go(editorFrom)
                }
                .setNegativeButton("Cancel", null).show()
        }, a.full())
        if (edNew) title.requestFocus()
    }

    private fun watch(f: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = f(s?.toString() ?: "")
    }

    private fun toggleBullet(t: EditText) {
        val e = t.text
        val pos = t.selectionStart.coerceAtLeast(0)
        val start = e.toString().lastIndexOf('\n', pos - 1).let { if (it < 0) 0 else it + 1 }
        if (e.toString().startsWith(BULLET, start)) e.delete(start, start + BULLET.length) else e.insert(start, BULLET)
        t.requestFocus()
    }

    private fun renderChecklist() {
        val n = ed ?: return
        checklist.removeAllViews()
        for (item in n.items) {
            val r = a.row(checklist)
            val cb = MaterialCheckBox(a)
            cb.isChecked = item.done
            cb.text = item.text
            cb.textSize = 15f
            cb.setTextColor(c(R.color.text_primary))
            fun strike() {
                cb.paintFlags = if (item.done) cb.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else cb.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            strike()
            cb.setOnCheckedChangeListener { _, on -> item.done = on; strike() }
            r.addView(cb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(a.small("✕") { n.items.remove(item); renderChecklist() })
        }
    }

    private fun addItemRow(parent: LinearLayout) {
        val r = a.row(parent)
        val input = EditText(a)
        input.hint = "Add an item"
        input.textSize = 15f
        input.isSingleLine = true
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setTextColor(c(R.color.text_primary))
        input.setHintTextColor(c(R.color.text_secondary))
        r.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun add() {
            val t = input.text.toString().trim()
            if (t.isEmpty()) return
            ed?.items?.add(CheckItem(newId(), t, false))
            input.setText("")
            renderChecklist()
        }
        r.addView(a.small("＋ Add") { add() })
        input.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { add(); true } else false }
    }

    private fun choices(parent: LinearLayout, title: String, items: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
        a.label(title, 13f, secondary = true, parent = parent).setPadding(0, dp(10), 0, dp(6))
        val r = LinearLayout(a)
        val hs = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(r) }
        parent.addView(hs)
        items.forEachIndexed { i, (label, on) ->
            val v = a.chip(label) { onPick(i); renderOptions() }
            a.styleChip(v, on)
            r.addView(v)
        }
    }

    private fun renderOptions() {
        val n = ed ?: return
        options.removeAllViews()
        if (n.developer) {
            choices(options, "Type", TYPES.map { (k, name) -> name to (n.type == k) }) { n.type = TYPES[it].first }
            choices(options, "Status", listOf("Open" to n.open, "Done" to !n.open)) {
                if (it == 0) { n.open = true; n.doneIn = "" }
                else {
                    // Remembered for What's new: the version this was solved in.
                    if (n.open) n.doneIn = appVersion(a)
                    n.open = false
                }
            }
            a.label("Open notes go into \"Copy for Claude\". Mark a note Done once an update has it.", 12f, secondary = true, parent = options)
                .setPadding(0, dp(10), 0, 0)
            return
        }
        val today = LocalDate.now()
        val pin = n.pin?.let { LocalDate.parse(it) }
        val tomorrow = today.plusDays(1)
        val other = pin != null && pin != today && pin != tomorrow
        choices(options, "Pin to a day", listOf("No day" to (pin == null), "Today" to (pin == today), "Tomorrow" to (pin == tomorrow),
            (if (other) pin!!.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) else "Pick a date") to other)) {
            when (it) {
                0 -> n.pin = null
                1 -> n.pin = today.toString()
                2 -> n.pin = tomorrow.toString()
                else -> {
                    val start = pin ?: today
                    android.app.DatePickerDialog(a, { _, y, m, day -> n.pin = LocalDate.of(y, m + 1, day).toString(); renderOptions() },
                        start.year, start.monthValue - 1, start.dayOfMonth).show()
                }
            }
        }
        a.label("A pinned note shows on Today on that day. Once the day is over it goes to Hidden by itself.", 12f, secondary = true, parent = options)
            .setPadding(0, dp(8), 0, 0)
        if (n.section == "gym") {
            val names = d.programExercises()
            choices(options, "Linked exercise", listOf("None" to n.exercise.isBlank()) +
                names.map { it to it.equals(n.exercise, ignoreCase = true) }) { i -> n.exercise = if (i == 0) "" else names[i - 1] }
            a.label("A linked note shows as a small card at the top of that exercise every time it comes up in a workout.", 12f,
                secondary = true, parent = options).setPadding(0, dp(8), 0, 0)
        }
    }

    // ---------------- Photos ----------------

    private fun renderPhotos() {
        val n = ed ?: return
        photosBox.removeAllViews()
        if (n.developer) return
        a.label("Photos", 15f, bold = true, parent = photosBox)
        a.label("Shrunk to about 200 KB. They stay on this device only (not in backups).", 12f, secondary = true, parent = photosBox)
        val files = NotePhotos.list(a, n.id)
        var r: LinearLayout? = null
        files.forEachIndexed { i, f ->
            if (i % 3 == 0) r = a.row(photosBox).apply { setPadding(0, dp(8), 0, 0) }
            val iv = object : ImageView(a) { override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w) }
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageBitmap(NotePhotos.thumb(f, dp(200)))
            iv.setOnClickListener { showPhoto(f) }
            r!!.addView(iv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        if (files.size % 3 != 0) repeat(3 - files.size % 3) { r!!.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f)) }
        val br = a.row(photosBox)
        br.setPadding(0, dp(8), 0, 0)
        br.addView(a.button("Take a photo", primary = false) { takePhoto() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        br.addView(a.button("From gallery", primary = false) {
            val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            try { a.startActivityForResult(i, REQ_NOTE_GALLERY) } catch (e: Exception) { a.toast("No gallery app found.") }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
    }

    private fun takePhoto() {
        val uri = PhotoProvider.newShot(a)
        val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("photo", uri)
        try { a.startActivityForResult(i, REQ_NOTE_CAMERA) } catch (e: Exception) { a.toast("No camera app found.") }
    }

    fun onPhotoResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val n = ed ?: return
        if (resultCode != android.app.Activity.RESULT_OK) return
        val sources = mutableListOf<Uri>()
        if (requestCode == REQ_NOTE_CAMERA) sources.add(Uri.fromFile(PhotoProvider.shotFile(a)))
        else {
            val clip = data?.clipData
            if (clip != null) for (k in 0 until clip.itemCount) sources.add(clip.getItemAt(k).uri)
            else data?.data?.let { sources.add(it) }
        }
        if (sources.isEmpty()) return
        a.toast("Adding photo…")
        Thread {
            var added = 0
            for (u in sources) {
                val ok = NotePhotos.store(a, n.id) {
                    if (u.scheme == "file") java.io.FileInputStream(u.path ?: "") else a.contentResolver.openInputStream(u)
                }
                if (ok) added++
            }
            a.runOnUiThread {
                if (added == 0) a.toast("Couldn't read that photo.")
                // A photo is a change: a new note with only a photo is kept.
                n.lastModified = nowMs()
                if (a.tab == 7 && ed === n) renderPhotos()
            }
        }.start()
    }

    private fun showPhoto(f: File) {
        val iv = ImageView(a)
        iv.adjustViewBounds = true
        iv.setImageBitmap(NotePhotos.thumb(f, a.resources.displayMetrics.widthPixels))
        MaterialAlertDialogBuilder(a).setView(iv)
            .setPositiveButton("Close", null)
            .setNeutralButton("Delete photo") { _, _ -> f.delete(); renderPhotos() }
            .show()
    }

    /** Keeps what was typed (called when leaving the editor and when the app goes to the background). */
    fun saveEditor() {
        val n = ed ?: return
        val empty = n.title.isBlank() && n.text.isBlank() && n.items.isEmpty() && NotePhotos.list(a, n.id).isEmpty()
        if (d.notes.none { it === n }) {
            if (empty) return
            d.notes.add(n)
            edNew = false
        }
        val h = n.toJson().toString()
        if (h == edHash) return
        edHash = h
        n.lastModified = nowMs()
        a.store.save()
    }

    fun closeEditor() {
        saveEditor()
        ed = null
        textInput = null
    }

    // ---------------- Reflection after a workout ----------------

    /** Two optional questions; anything written is kept as a Gym note pinned to today, tagged Reflection. */
    fun reflect(s: Session) {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0) }
        fun field(q: String, hint: String): EditText {
            a.label(q, 15f, bold = true, parent = box).setPadding(0, dp(10), 0, dp(4))
            val et = EditText(a)
            et.hint = hint
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            et.minLines = 2
            et.setTextColor(c(R.color.text_primary))
            et.setHintTextColor(c(R.color.text_secondary))
            box.addView(et)
            return et
        }
        val good = field("What went well?", "e.g. hit 12 reps on chest press")
        val change = field("What will I change next time?", "e.g. less rest on the rows")
        MaterialAlertDialogBuilder(a)
            .setTitle("Quick reflection")
            .setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                val g = good.text.toString().trim()
                val ch = change.text.toString().trim()
                if (g.isEmpty() && ch.isEmpty()) return@setPositiveButton
                val text = buildString {
                    if (g.isNotEmpty()) append("What went well?\n").append(g)
                    if (ch.isNotEmpty()) { if (isNotEmpty()) append("\n\n"); append("What will I change next time?\n").append(ch) }
                }
                d.notes.add(Note(section = "gym", title = "${programEmoji(s.programName, d.programs.firstOrNull { it.id == s.programId })} ${s.programName} reflection",
                    text = text, pin = s.date, kind = "reflection"))
                a.store.save()
                a.hideKeyboard()
                a.toast("Saved in Notes → Gym")
                a.render()
            }
            .setNegativeButton("Skip", null)
            .show()
    }
}

/** A program's emoji: chosen in the editor, or from its name (Upper → 💪, Lower → 🦵, otherwise 🏋️). */
fun programEmoji(name: String, p: Program?): String {
    p?.emoji?.takeIf { it.isNotBlank() }?.let { return it }
    val n = name.lowercase(Locale.ENGLISH)
    return when {
        "upper" in n -> "💪"
        "lower" in n || "leg" in n -> "🦵"
        else -> "🏋️"
    }
}

// ---------------- Note photos: files in notephotos/, never in the JSON ----------------

object NotePhotos {
    private const val MAX_SIDE = 1280
    private const val MAX_BYTES = 200_000

    private fun dir(ctx: Context): File = File(ctx.filesDir, "notephotos").apply { mkdirs() }

    fun list(ctx: Context, noteId: String): List<File> =
        dir(ctx).listFiles()?.filter { it.name.startsWith(noteId + "_") && it.name.endsWith(".jpg") }?.sortedBy { it.lastModified() } ?: emptyList()

    fun deleteAll(ctx: Context, noteId: String) = list(ctx, noteId).forEach { it.delete() }

    /** Reads a photo, turns it upright, shrinks it to about 200 KB and saves it for the note. */
    fun store(ctx: Context, noteId: String, open: () -> java.io.InputStream?): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) false else {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            var bmp = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            if (bmp == null) false else {
                val turn = try {
                    open()?.use {
                        when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                            6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                        }
                    } ?: 0f
                } catch (e: Exception) { 0f }
                var side = MAX_SIDE
                var bytes: ByteArray
                while (true) {
                    val big = maxOf(bmp!!.width, bmp.height)
                    val scale = if (big > side) side.toFloat() / big else 1f
                    val m = android.graphics.Matrix()
                    m.postScale(scale, scale)
                    m.postRotate(turn)
                    val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    var quality = 80
                    do {
                        val o = java.io.ByteArrayOutputStream()
                        out.compress(Bitmap.CompressFormat.JPEG, quality, o)
                        bytes = o.toByteArray()
                        quality -= 10
                    } while (bytes.size > MAX_BYTES && quality >= 40)
                    if (bytes.size <= MAX_BYTES || side <= 480) break
                    side = side * 3 / 4
                }
                File(dir(ctx), "${noteId}_${UUID.randomUUID()}.jpg").writeBytes(bytes)
                true
            }
        }
    } catch (e: Exception) {
        false
    }

    fun thumb(f: File, size: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Exception) {
        null
    }
}

/**
 * Hands the camera app a file to save its photo into (content://com.alp.compound.photos/shot.jpg),
 * without needing any storage permission.
 */
class PhotoProvider : android.content.ContentProvider() {
    companion object {
        private const val AUTHORITY = "com.alp.compound.photos"

        fun shotFile(ctx: Context): File = File(File(ctx.cacheDir, "camera").also { it.mkdirs() }, "shot.jpg")

        fun newShot(ctx: Context): Uri {
            shotFile(ctx).delete()
            return Uri.parse("content://$AUTHORITY/shot.jpg")
        }
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor? {
        val ctx = context ?: return null
        val f = shotFile(ctx)
        val m = if (mode.contains('w')) android.os.ParcelFileDescriptor.MODE_READ_WRITE or
            android.os.ParcelFileDescriptor.MODE_CREATE or android.os.ParcelFileDescriptor.MODE_TRUNCATE
        else android.os.ParcelFileDescriptor.MODE_READ_ONLY
        return android.os.ParcelFileDescriptor.open(f, m)
    }

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): android.database.Cursor? = null
    override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: android.content.ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

const val BULLET = "● "

/**
 * Bullet lists while typing: "- " or "* " at the start of a line becomes "● "; Enter on a bullet
 * line starts the next bullet; Enter on an empty bullet ends the list.
 */
class BulletWatcher(private val field: EditText) : TextWatcher {
    private var busy = false
    private var at = -1
    private var added = 0

    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
        if (busy) return
        at = start
        added = count
    }

    override fun afterTextChanged(e: Editable?) {
        if (busy || e == null || added != 1 || at < 0 || at >= e.length) return
        busy = true
        try {
            val text = e.toString()
            val ch = text[at]
            val lineStart = text.lastIndexOf('\n', at - 1).let { if (it < 0) 0 else it + 1 }
            if (ch == ' ') {
                val typed = text.substring(lineStart, at + 1)
                if (typed == "- " || typed == "* ") e.replace(lineStart, at + 1, BULLET)
            } else if (ch == '\n') {
                val line = text.substring(lineStart, at)
                if (line.startsWith(BULLET)) {
                    if (line.trim() == BULLET.trim()) e.delete(lineStart, at + 1)
                    else {
                        e.insert(at + 1, BULLET)
                        field.setSelection(at + 1 + BULLET.length)
                    }
                }
            }
        } finally {
            busy = false
            added = 0
        }
    }
}

/** Manrope (copied from Summit, SIL Open Font Licence) at a weight from 200 to 800. */
object Fonts {
    private val cache = HashMap<Int, android.graphics.Typeface>()

    fun manrope(ctx: Context, weight: Int): android.graphics.Typeface = cache.getOrPut(weight) {
        try {
            android.graphics.Typeface.Builder(ctx.assets, "fonts/Manrope.ttf").setFontVariationSettings("'wght' $weight").build()
                ?: android.graphics.Typeface.DEFAULT
        } catch (e: Exception) {
            android.graphics.Typeface.create("sans-serif", if (weight >= 600) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }
}

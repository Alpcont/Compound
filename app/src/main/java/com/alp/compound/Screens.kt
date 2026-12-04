package com.alp.compound

import android.app.Dialog
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

// 0.6: full-screen moments (What's new, finish celebration, weekly review, badges).

/** A full-screen page over the app with one button at the bottom that closes it. */
fun MainActivity.fullScreen(buttonText: String, onClose: () -> Unit = {}, build: (LinearLayout, Dialog) -> Unit): Dialog {
    val dlg = Dialog(this, R.style.AppTheme)
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.setBackgroundColor(c(R.color.bg))
    root.fitsSystemWindows = true
    val sv = ScrollView(this)
    val body = LinearLayout(this)
    body.orientation = LinearLayout.VERTICAL
    body.setPadding(dp(20), dp(24), dp(20), dp(24))
    if (resources.configuration.screenWidthDp > 760) {
        val side = (resources.displayMetrics.widthPixels - dp(720)) / 2
        body.setPadding(side, dp(24), side, dp(24))
    }
    sv.addView(body)
    root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    val bar = LinearLayout(this)
    bar.setPadding(dp(20), dp(8), dp(20), dp(16))
    bar.addView(button(buttonText) { dlg.dismiss() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(bar)
    dlg.setContentView(root)
    dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    dlg.setOnDismissListener { onClose() }
    build(body, dlg)
    dlg.show()
    return dlg
}

// ---------------- What's new ----------------

/** Every Compound version and what changed in it, newest first. */
val CHANGELOG: List<Pair<String, List<String>>> = listOf(
    "0.6.0" to listOf(
        "Settings (⚙️ top right): backup, import, CSV, weight and protein targets, Sunday reminder, reflection, animations",
        "Notes (📝 top right): Productivity, Gym and Developer notes with search, folders, Hide, checklists, bullets, photos and pins",
        "Gym notes linked to an exercise show at the top of it in every workout; a short reflection after Finish",
        "Copy for Claude and What's new for developer notes",
        "Workout progress bar with session timer, bouncy ticks, PB confetti and a full-screen finish celebration",
        "Warm-up and stretching rows with 5-minute timers",
        "Body journey bar, compound volume curve, emojis, muscle icons, rolling numbers, Manrope font",
        "Atomic Habits card with your own lines, badges, Sunday weekly review, plateau spotter",
        "Protein counter with ring, home-screen widget"
    ),
    "0.5.0" to listOf(
        "Material 3 redesign with a bottom bar: Today, Habits, Body, Progress, Plan",
        "Big screen titles, stat tiles, tonal hero cards and less text; light and dark mode"
    ),
    "0.4.0" to listOf(
        "Notes per exercise and per workout, shown next time",
        "\"+2.5 kg\" hint with Apply when every set hit the top of the rep range",
        "Rest timer bar with a vibrating notification, even with the screen off",
        "Habits tab: identity line, streaks, daily checkboxes, the 4 laws",
        "Reminders: weigh-in, training day, checkboxes, 3 missed days",
        "Developer notes with Export for Claude"
    ),
    "0.3.0" to listOf(
        "PB marks and new PBs on Finish; swap days within a week",
        "Strength charts (estimated 1RM, volume) and cardio minutes",
        "Cardio log with RPE and distance; waist log; progress photos",
        "Whole-kg milestones, a too-fast-loss warning, CSV export",
        "Fix: imports no longer duplicate programs"
    ),
    "0.2.0" to listOf(
        "Calendar home (week and month) with done, partial, missed and rest",
        "Weekly plan where missed workouts shift forward",
        "Weekly counter, consistency % and history chart"
    ),
    "0.1.0" to listOf(
        "Workout checklist with kg and reps filled in from last time",
        "Daily weight with a 7-day average chart",
        "Program editor and JSON backup / import (0.1.1: pasted imports fixed)"
    )
)

fun showWhatsNew(a: MainActivity, fresh: Boolean, onClose: () -> Unit = {}) {
    val current = appVersion(a)
    a.fullScreen("Close", onClose) { body, _ ->
        a.label(if (fresh) "What's new in $current" else "What's new", 30f, bold = true, parent = body)
        for ((version, changes) in CHANGELOG) {
            val head = a.label("Compound $version" + (if (version == current) "  ·  installed" else ""), 20f, bold = true, parent = body)
            head.setPadding(0, a.dp(22), 0, a.dp(4))
            if (version == current) head.setTextColor(a.c(R.color.brand))
            for (ch in changes) a.label("•  $ch", 15f, parent = body).setPadding(0, a.dp(4), 0, 0)
            val mine = a.d.notes.filter { it.developer && !it.open && it.doneIn == version }.sortedBy { it.created }
            if (mine.isNotEmpty()) {
                val box = a.card(parent = body)
                a.overline("YOUR NOTES SOLVED HERE", box, tonal = false)
                for (n in mine) a.label(typeName(n.type) + ":  " + n.headline(), 14f, parent = box).setPadding(0, a.dp(6), 0, 0)
            }
        }
        val older = a.d.notes.filter { it.developer && !it.open && CHANGELOG.none { c -> c.first == it.doneIn } }
        if (older.isNotEmpty()) a.label("${older.size} developer note(s) marked Done without a version.", 13f, secondary = true, parent = body)
            .setPadding(0, a.dp(20), 0, 0)
    }
}

/** Opens What's new once after an update (not on a fresh install). Returns true if it opened. */
fun showWhatsNewOnce(a: MainActivity, onClose: () -> Unit): Boolean {
    val v = appVersion(a)
    if (v.isEmpty() || a.ui.getString("seenVersion", "") == v) return false
    val fresh = a.d.sessions.isEmpty() && a.d.weights.isEmpty()
    a.ui.edit().putString("seenVersion", v).apply()
    if (fresh) return false
    showWhatsNew(a, fresh = true, onClose = onClose)
    return true
}

package com.alp.compound

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// 0.6: Atomic Habits card, badges, plateau spotter, weekly review, protein counter, body journey,
// compound curve and the workout history list.

// ---------------- Atomic Habits lines (paraphrased on purpose) ----------------

val ATOMIC_LINES = listOf(
    "One good session changes almost nothing. Three hundred of them change everything.",
    "Every workout you finish is proof, to yourself, that you're someone who trains.",
    "Don't just chase a number on the scale. Build the routine that makes the number inevitable.",
    "Start with who you want to be. The habits of that person will follow.",
    "A missed day is an accident. Two in a row is the start of a new habit, so protect the second day.",
    "Progress hides for weeks, then shows up all at once. The quiet weeks still count.",
    "Make the cue obvious: pack your gym bag the night before.",
    "Save something you love, like a playlist or a podcast, for the gym only.",
    "On a bad day, shrink the workout instead of skipping it. Ten minutes still keeps the habit alive.",
    "Get good at showing up before you get good at the details.",
    "Cut the friction: the fewer steps between you and the first set, the more often you'll do it.",
    "Reward the habit right away: a ticked box, a full bar, a longer streak.",
    "What you track, you tend to repeat. Keep the chain going.",
    "Spend time around people who train. Their normal becomes yours.",
    "You won't always feel motivated. A fixed time and place carries you through the days you don't."
)

@SuppressLint("ClickableViewAccessibility")
fun MainActivity.renderAtomicCard() {
    val lines: List<Pair<String, OwnLine?>> = ATOMIC_LINES.map { it to null } + d.ownLines.map { it.text to it }
    val today = LocalDate.now()
    // A different line each day; the arrows move from there.
    if (ui.getString("atomicDay", "") != today.toString()) {
        ui.edit().putString("atomicDay", today.toString()).putInt("atomicIdx", (today.toEpochDay() % lines.size).toInt()).apply()
    }
    var idx = ui.getInt("atomicIdx", 0).let { ((it % lines.size) + lines.size) % lines.size }
    val cd = card(tonal = true)
    overline("ATOMIC HABITS", cd)
    val text = label("", 19f, bold = true, parent = cd)
    text.setTextColor(c(R.color.on_brand_container))
    text.setPadding(0, dp(6), 0, dp(4))
    text.minLines = 3
    val nav = row(cd)
    val prev = small("←") {}
    nav.addView(prev)
    val count = label("", 14f, bold = true, parent = nav)
    count.setTextColor(c(R.color.on_brand_container))
    count.gravity = Gravity.CENTER
    val next = small("→") {}
    nav.addView(next)
    val mine = label("MINE", 11f, bold = true, parent = nav)
    mine.setTextColor(c(R.color.on_brand))
    mine.background = android.graphics.drawable.GradientDrawable().apply { setColor(c(R.color.brand)); cornerRadius = dp(7).toFloat() }
    mine.setPadding(dp(8), dp(3), dp(8), dp(3))
    nav.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    val edit = small("Edit") {}
    nav.addView(edit)
    fun show(fade: Boolean) {
        val (t, own) = lines[idx]
        text.text = t
        count.text = "${idx + 1} / ${lines.size}"
        mine.visibility = if (own != null) View.VISIBLE else View.GONE
        edit.visibility = if (own != null) View.VISIBLE else View.GONE
        if (fade && animOn()) { text.alpha = 0f; text.animate().alpha(1f).setDuration(220).start() }
    }
    fun move(by: Int) {
        idx = ((idx + by) % lines.size + lines.size) % lines.size
        ui.edit().putInt("atomicIdx", idx).apply()
        show(true)
    }
    prev.setOnClickListener { move(-1) }
    next.setOnClickListener { move(1) }
    edit.setOnClickListener {
        val own = lines[idx].second ?: return@setOnClickListener
        val et = android.widget.EditText(this)
        et.setText(own.text)
        et.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        MaterialAlertDialogBuilder(this).setTitle("Your line").setView(padded(et))
            .setPositiveButton("Save") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) { own.text = t; own.lastModified = nowMs(); store.save(); render() }
            }
            .setNeutralButton("Delete") { _, _ -> d.ownLines.remove(own); store.save(); render() }
            .setNegativeButton("Cancel", null).show()
    }
    // Swipe left or right to move between lines.
    val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            val dx = e2.x - (e1?.x ?: e2.x)
            if (abs(dx) < dp(50) || abs(vx) < abs(vy)) return false
            move(if (dx < 0) 1 else -1)
            return true
        }
    })
    text.setOnTouchListener { _, ev -> gd.onTouchEvent(ev) }
    show(false)
    val credit = label("Ideas from Atomic Habits by James Clear, in my own words", 11f, parent = cd)
    credit.setTextColor(c(R.color.on_brand_container))
    credit.alpha = 0.75f
    credit.setPadding(0, dp(4), 0, 0)
    cd.addView(small("+ Add your own") {
        askText("Your own line", "", "e.g. The gym is where I clear my head.", multiLine = true) { t ->
            if (t.isNotBlank()) {
                d.ownLines.add(OwnLine(text = t.trim()))
                ui.edit().putInt("atomicIdx", ATOMIC_LINES.size + d.ownLines.size - 1).apply()
                store.save(); render()
            }
        }
    }.apply { setPadding(0, dp(8), dp(8), 0) })
}

// ---------------- Badges ----------------

class Badge(val id: String, val emoji: String, val title: String, val need: String)

/** Workouts that count: something ticked, and finished (or from an earlier day). */
private fun AppData.countedSessions(today: LocalDate): List<Session> =
    sessions.filter { it.doneCount() > 0 && (it.finished || it.date < today.toString()) }

private fun longestRun(days: Set<String>): Int {
    var best = 0
    for (dd in days) {
        val d0 = LocalDate.parse(dd)
        if (d0.minusDays(1).toString() in days) continue
        var n = 0
        var x = d0
        while (x.toString() in days) { n++; x = x.plusDays(1) }
        best = maxOf(best, n)
    }
    return best
}

/** Complete weeks in a row where no two planned days in a row were missed (and something was done). */
private fun AppData.neverMissTwiceWeeks(today: LocalDate): Int {
    var best = 0
    var run = 0
    var m = mondayOf(LocalDate.parse(planStart))
    while (m.plusDays(6).isBefore(today)) {
        val planned = week(m, today).filter { it.kind == DayKind.WORKOUT || it.kind == DayKind.CARDIO }
        var twice = false
        for (i in 1 until planned.size) if (planned[i].status == DayStatus.MISSED && planned[i - 1].status == DayStatus.MISSED) twice = true
        val did = planned.any { it.status == DayStatus.DONE || it.status == DayStatus.PARTIAL }
        if (!twice && did) { run++; best = maxOf(best, run) } else run = 0
        m = m.plusWeeks(1)
    }
    return best
}

/** Every badge, with whether it's earned. Whole-kg badges go one past the last one reached. */
fun AppData.allBadges(today: LocalDate): List<Pair<Badge, Boolean>> {
    val counted = countedSessions(today)
    val n = counted.size
    val out = mutableListOf<Pair<Badge, Boolean>>()
    out.add(Badge("first_workout", "🎉", "First workout", "Finish your first workout") to (n >= 1))
    out.add(Badge("first_pb", "🏆", "First PB", "Beat a personal best") to counted.any { newPbs(it).isNotEmpty() })
    for (k in listOf(10, 25, 50, 100)) out.add(Badge("w$k", if (k >= 50) "🏅" else "💪", "$k workouts", "Finish $k workouts ($n so far)") to (n >= k))
    out.add(Badge("weeks4", "🔗", "4 weeks, never missed twice", "4 full weeks in a row without missing twice") to (neverMissTwiceWeeks(today) >= 4))
    val lost = crossedMilestones().size
    for (k in 1..maxOf(lost + 1, 1)) {
        out.add(Badge("lost_$k", "⚖️", "$k kg lost", "7-day average $k kg below your start") to (k <= lost))
    }
    val weighRun = longestRun(weights.map { it.date }.toSet())
    out.add(Badge("weigh7", "📈", "7 weigh-ins in a row", "Weigh in 7 days in a row") to (weighRun >= 7))
    out.add(Badge("weigh30", "📊", "30 weigh-ins in a row", "Weigh in 30 days in a row") to (weighRun >= 30))
    val proteinRun = longestRun(protein.keys.filter { proteinOn(it) >= proteinTarget }.toSet())
    out.add(Badge("protein7", "🥩", "Protein week", "Hit your protein target 7 days in a row") to (proteinRun >= 7))
    return out
}

/**
 * Records badges earned since the last check. The first time 0.6 runs, the ones already earned
 * from older data are added quietly with one summary. `quiet` = the caller shows them itself.
 */
fun MainActivity.newBadges(quiet: Boolean): List<Badge> {
    val today = LocalDate.now()
    val fresh = d.allBadges(today).filter { (b, ok) -> ok && b.id !in d.badges }.map { it.first }
    if (!d.badgesSeeded) {
        d.badgesSeeded = true
        fresh.forEach { d.badges[it.id] = today.toString() }
        store.save()
        if (fresh.isNotEmpty()) alert("Badges you already earned",
            fresh.joinToString("\n") { "${it.emoji}  ${it.title}" } + "\n\nThey're on the Habits tab. New ones get their own moment.")
        return emptyList()
    }
    if (fresh.isEmpty()) return emptyList()
    fresh.forEach { d.badges[it.id] = today.toString() }
    store.save()
    // Whole-kg badges are celebrated by the existing milestone message.
    val shown = fresh.filter { !it.id.startsWith("lost_") }
    if (!quiet && shown.isNotEmpty()) badgeMoment(shown)
    return shown
}

private fun MainActivity.badgeMoment(list: List<Badge>) {
    fullScreen("Keep compounding") { body, _ ->
        label("New badge${if (list.size > 1) "s" else ""}!", 30f, bold = true, parent = body).apply { gravity = Gravity.CENTER; setPadding(0, dp(40), 0, 0) }
        var first: View? = null
        for (b in list) {
            val e = label(b.emoji, 72f, parent = body)
            e.gravity = Gravity.CENTER
            e.setPadding(0, dp(24), 0, 0)
            if (first == null) first = e
            if (animOn()) { e.scaleX = 0f; e.scaleY = 0f; e.animate().scaleX(1f).scaleY(1f).setDuration(500).setStartDelay(150)
                .setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start() }
            label(b.title, 22f, bold = true, parent = body).gravity = Gravity.CENTER
            label(b.need, 14f, secondary = true, parent = body).gravity = Gravity.CENTER
        }
        if (animOn()) body.post { ConfettiView.burst(first, body, 70, 1.6f) }
    }
}

/** The badge shelf on the Habits tab: earned ones in colour, locked ones faded with what's needed. */
fun MainActivity.renderBadgeShelf() {
    val all = d.allBadges(LocalDate.now())
    val cd = card()
    label("Badges", 17f, bold = true, parent = cd)
    label("${all.count { it.second }} of ${all.size} earned", 12f, secondary = true, parent = cd)
    val cols = if (resources.configuration.screenWidthDp > 760) 5 else 3
    var r: LinearLayout? = null
    all.forEachIndexed { i, (b, ok) ->
        if (i % cols == 0) r = row(cd).apply { gravity = Gravity.TOP; setPadding(0, dp(10), 0, 0) }
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        cell.gravity = Gravity.CENTER_HORIZONTAL
        cell.setPadding(dp(4), dp(8), dp(4), dp(8))
        cell.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(c(if (ok) R.color.brand_container else R.color.field)); cornerRadius = dp(16).toFloat()
        }
        label(b.emoji, 30f, parent = cell).gravity = Gravity.CENTER
        label(b.title, 12f, bold = true, parent = cell).apply { gravity = Gravity.CENTER; maxLines = 2 }
        if (!ok) label(b.need, 10f, secondary = true, parent = cell).apply { gravity = Gravity.CENTER; maxLines = 3 }
        else d.badges[b.id]?.takeIf { it.isNotEmpty() }?.let {
            label(LocalDate.parse(it).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)), 10f, secondary = true, parent = cell).gravity = Gravity.CENTER
        }
        if (!ok) cell.alpha = 0.45f
        r!!.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    }
    val left = (cols - all.size % cols) % cols
    repeat(left) { r!!.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }) }
}

// ---------------- Plateau spotter ----------------

/** Best estimated 1RM hasn't gone up over the last 3 sessions of this exercise (other than `exclude`). */
fun AppData.plateaued(name: String, exclude: Session? = null): Boolean {
    val hist = sessions.filter { it !== exclude }.mapNotNull { s ->
        s.sets.filter { it.counts() && it.exerciseName.equals(name, ignoreCase = true) }.maxOfOrNull { it.e1rm() }?.let { s.date to it }
    }.sortedBy { it.first }
    if (hist.size < 4) return false
    return hist.takeLast(3).maxOf { it.second } <= hist.dropLast(3).maxOf { it.second } + 1e-9
}

private fun MainActivity.dismissed(): MutableSet<String> = ui.getStringSet("plateauDismissed", emptySet())!!.toMutableSet()

/** A calm hint on an exercise that has stalled, with ideas; dismissable per exercise until it improves. */
fun MainActivity.plateauHint(parent: ViewGroup, name: String) {
    val key = name.lowercase(Locale.ENGLISH)
    val current = d.sessionOn(today)
    if (!d.plateaued(name, current)) {
        if (key in dismissed()) ui.edit().putStringSet("plateauDismissed", dismissed().apply { remove(key) }).apply()
        return
    }
    if (key in dismissed()) return
    val r = row(parent)
    r.setPadding(0, dp(6), 0, dp(2))
    label("🧭 Plateau: est. 1RM hasn't gone up in 3 sessions", 13f, bold = true, parent = r).apply {
        setTextColor(c(R.color.text_secondary)); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }
    r.addView(small("Ideas") { plateauIdeas(name) })
}

private val PLATEAU_IDEAS = listOf(
    "Add 1 rep per set before adding weight",
    "Try a small weight jump (the smallest plate)",
    "Swap to a variation for a few weeks",
    "Take a lighter week (−10%), then build back"
)

fun MainActivity.plateauIdeas(name: String) {
    MaterialAlertDialogBuilder(this)
        .setTitle("$name has levelled off")
        .setMessage("Normal, and fixable. Pick one for the next few sessions:\n\n" + PLATEAU_IDEAS.joinToString("\n") { "• $it" })
        .setPositiveButton("OK", null)
        .setNeutralButton("Dismiss for this exercise") { _, _ ->
            ui.edit().putStringSet("plateauDismissed", dismissed().apply { add(name.lowercase(Locale.ENGLISH)) }).apply()
            render()
        }
        .show()
}

// ---------------- Weekly review ----------------

fun lastFinishedWeek(): LocalDate = mondayOf(LocalDate.now()).minusWeeks(1)

/** The "Your week" card on Sundays. */
fun MainActivity.renderWeekCard() {
    val cd = card(tonal = true)
    overline("SUNDAY", cd)
    label("📅 Your week", 22f, bold = true, parent = cd).setTextColor(c(R.color.on_brand_container))
    label("Workouts, PBs, weight and volume, in one place.", 14f, parent = cd).setTextColor(c(R.color.on_brand_container))
    cd.addView(button("Open your week") { showReview(mondayOf(LocalDate.now())) }, full(10))
}

fun MainActivity.showReview(monday: LocalDate) {
    val now = LocalDate.now()
    val sunday = monday.plusDays(6)
    val from = monday.toString()
    val to = sunday.toString()
    val inWeek = d.sessions.filter { it.date in from..to && it.doneCount() > 0 }
    val prevFrom = monday.minusWeeks(1).toString()
    val prevTo = monday.minusDays(1).toString()
    fullScreen("Keep compounding") { body, _ ->
        val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
        label("Your week", 32f, bold = true, parent = body)
        label("${monday.format(fmt)} – ${sunday.format(fmt)}", 15f, secondary = true, parent = body)

        val ws = d.weekStats(monday, now)
        val planned = d.templateFor(monday).count { it.startsWith("p:") }
        val cardioMin = d.cardio.filter { it.date in from..to }.sumOf { it.minutes }
        val cardioDays = (d.cardioDone.filter { it in from..to }).size
        val minutes = inWeek.mapNotNull { it.minutes() }.sum()
        tiles(body, listOf("${ws.done + ws.partial}/$planned" to "workouts", "$cardioMin" to "cardio min", if (minutes > 0) fmtMinutes(minutes) to "in the gym" else "$cardioDays" to "cardio days"))

        val vol = inWeek.sumOf { it.volume() }
        val prevVol = d.sessions.filter { it.date in prevFrom..prevTo }.sumOf { it.volume() }
        val volLine = if (prevVol > 0) "${if (vol >= prevVol) "+" else "−"}${abs((vol - prevVol) / prevVol * 100).roundToInt()}% vs the week before" else "first week with volume"
        val vc = card(parent = body)
        label("Volume", 17f, bold = true, parent = vc)
        val vt = label("", 26f, bold = true, parent = vc)
        roll(vt, null, vol, from = 0.0) { fmtNum(Math.round(it).toDouble()) + " kg" }
        label(volLine, 14f, secondary = true, parent = vc)

        val wc = card(parent = body)
        label("Weight", 17f, bold = true, parent = wc)
        val a = d.avg7(if (sunday.isAfter(now)) now else sunday)
        val b = d.avg7((if (sunday.isAfter(now)) now else sunday).minusDays(7))
        label(when {
            a != null && b != null -> "7-day average ${fmtKg(a)} kg · ${signed(a - b)} kg vs last week"
            a != null -> "7-day average ${fmtKg(a)} kg"
            else -> "No weigh-ins this week"
        }, 15f, parent = wc)

        val pbs = inWeek.flatMap { d.newPbs(it) }
        val pc = card(parent = body)
        label("🏆 New PBs", 17f, bold = true, parent = pc)
        if (pbs.isEmpty()) label("None this week. Showing up still counts.", 14f, secondary = true, parent = pc)
        else pbs.forEach { label("• $it", 14f, parent = pc).setPadding(0, dp(4), 0, 0) }

        val sc = card(parent = body)
        label("🔥 ${d.planStreak(now)} training days in a row", 17f, bold = true, parent = sc)
        val earned = d.allBadges(now).filter { (bd, ok) -> ok && (d.badges[bd.id] ?: "") in from..to }.map { it.first }
        if (earned.isNotEmpty()) {
            label("Badges earned", 15f, bold = true, parent = sc).setPadding(0, dp(10), 0, 0)
            earned.forEach { label("${it.emoji}  ${it.title}", 14f, parent = sc) }
        }
        val stalled = inWeek.flatMap { s -> s.sets.filter { it.counts() }.map { it.exerciseName } }
            .distinctBy { it.lowercase(Locale.ENGLISH) }.filter { d.plateaued(it) }
        if (stalled.isNotEmpty()) {
            val tc = card(parent = body)
            label("🧭 Levelled off", 17f, bold = true, parent = tc)
            label(stalled.joinToString(", "), 14f, parent = tc)
            label("Ideas: add 1 rep per set, a small weight jump, a variation, or a lighter week (−10%).", 13f, secondary = true, parent = tc)
        }
    }
}

// ---------------- Protein ----------------

fun AppData.proteinOn(date: String): Int = protein[date]?.sum() ?: 0

/** Adds grams; reaching the target ticks every habit with "protein" in its name. */
fun AppData.addProtein(date: String, g: Int): Boolean {
    val before = proteinOn(date)
    protein.getOrPut(date) { mutableListOf() }.add(g)
    val reached = before < proteinTarget && proteinOn(date) >= proteinTarget
    if (reached) habits.filter { it.contains("protein", ignoreCase = true) }.forEach { setHabit(date, it, true) }
    return reached
}

fun MainActivity.renderProtein() {
    val cd = card()
    val r = row(cd)
    val ring = ProteinRing(this)
    ring.grams = d.proteinOn(today)
    ring.target = d.proteinTarget
    r.addView(ring)
    val prev = shownProtein
    shownProtein = ring.grams
    ring.post { ring.animateTo(prev ?: ring.grams, animOn()) }
    val col = LinearLayout(this)
    col.orientation = LinearLayout.VERTICAL
    col.setPadding(dp(16), 0, 0, 0)
    r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    label("Protein", 17f, bold = true, parent = col)
    val left = d.proteinTarget - ring.grams
    label(if (left > 0) "$left g to go today" else "Target reached ✓", 13f, secondary = true, parent = col)
    fun add(g: Int) {
        if (d.addProtein(today, g)) {
            toast("Protein target reached 💪")
            if (animOn()) ConfettiView.burst(ring, content, 30, 1f)
        }
        buzz()
        store.save(); render()
    }
    val b1 = row(col)
    b1.setPadding(0, dp(8), 0, 0)
    b1.addView(button("+20 g", primary = false) { add(20) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    b1.addView(button("+30 g", primary = false) { add(30) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
    val b2 = row(col)
    b2.setPadding(0, dp(6), 0, 0)
    b2.addView(button("+ g", primary = false) {
        val et = numberField("", "grams", decimal = false)
        MaterialAlertDialogBuilder(this).setTitle("Add protein (g)").setView(padded(et))
            .setPositiveButton("Add") { _, _ ->
                val g = et.text.toString().trim().toIntOrNull()
                if (g == null || g !in 1..300) toast("Enter 1–300 g") else add(g)
            }
            .setNegativeButton("Cancel", null).show()
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val undo = button("Undo", primary = false) {
        d.protein[today]?.let { if (it.isNotEmpty()) it.removeAt(it.size - 1) }
        store.save(); render()
    }
    if (d.protein[today].isNullOrEmpty()) undo.isEnabled = false
    b2.addView(undo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
}

// ---------------- Body journey bar ----------------

fun MainActivity.renderJourney(compact: Boolean) {
    val start = d.startWeight() ?: return
    val avg = d.currentAvg() ?: return
    val target = d.weightTarget
    val cd = card()
    cd.setOnClickListener { editWeightTarget() }
    label(if (compact) "⚖️ Body journey" else "Body journey", 17f, bold = true, parent = cd)
    if (target == null || target >= start) {
        val t = label("", 22f, bold = true, parent = cd)
        roll(t, "lost", maxOf(start - avg, 0.0)) { fmtKg(it) + " kg lost since start" }
        if (target != null) label("Your target is above your starting weight (${fmtKg(start)} kg).", 13f, secondary = true, parent = cd)
        cd.addView(button("Set target", primary = false) { editWeightTarget() }, full())
        return
    }
    val bar = JourneyBar(this)
    bar.start = start
    bar.target = target
    bar.current = avg
    bar.compact = compact
    cd.addView(bar, full(10))
    val moved = changed(if (compact) "journeyT" else "journeyB", avg)
    bar.post { bar.animateIn(animOn() && (moved || !journeySeen)) }
    journeySeen = true
    val toGo = maxOf(avg - target, 0.0)
    val pct = (bar.fraction() * 100).roundToInt()
    label("${fmtKg(toGo)} kg to go · $pct% of the way", if (compact) 14f else 17f, bold = true, parent = cd).setPadding(0, dp(6), 0, 0)
    if (!compact) label("From ${fmtKg(start)} to ${fmtKg(target)} kg · 7-day average ${fmtKg(avg)} kg · a dot for every whole kg. Tap to change the target.",
        12f, secondary = true, parent = cd).setPadding(0, dp(4), 0, 0)
}

// ---------------- Compound curve ----------------

fun MainActivity.renderCurve(mini: Boolean) {
    val weeks = d.weeklyVolumes(LocalDate.now())
    if (mini && weeks.size < 2) return
    val cd = card()
    label(if (mini) "📈 Compound curve" else "Compound curve", 17f, bold = true, parent = cd)
    if (weeks.size < 2) {
        label("Your curve appears after your second full week of training: total weekly volume, growing week by week.", 14f, secondary = true, parent = cd)
        return
    }
    val first = weeks.first().second
    val last = weeks.last().second
    val pct = if (first > 0) ((last - first) / first * 100) else 0.0
    val head = label("", if (mini) 18f else 24f, bold = true, parent = cd)
    head.setTextColor(c(R.color.brand))
    roll(head, if (mini) "curveT" else "curveP", pct) { v -> (if (v >= 0) "+" else "−") + "${abs(v).roundToInt()}% vs your first week" }
    val cv = CurveView(this)
    cv.values = weeks.map { it.second }
    cv.mini = mini
    cd.addView(cv, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (mini) 56 else 170)).apply { topMargin = dp(8) })
    if (changed(if (mini) "curveTv" else "curvePv", last) || !curveSeen) cv.animateIn(animOn())
    curveSeen = true
    if (!mini) label("Total kg × reps per week, full weeks only · last week ${fmtNum(Math.round(last).toDouble())} kg", 11f,
        secondary = true, parent = cd).setPadding(0, dp(4), 0, 0)
}

// ---------------- Workout history ----------------

fun MainActivity.renderRecentWorkouts() {
    val list = d.sessions.filter { it.doneCount() > 0 }.sortedWith(compareByDescending<Session> { it.date }.thenByDescending { it.lastModified }).take(12)
    if (list.isEmpty()) return
    val cd = card()
    label("Workout history", 17f, bold = true, parent = cd)
    val now = LocalDate.now()
    for (s in list) {
        val dt = LocalDate.parse(s.date)
        val parts = mutableListOf(pretty(dt))
        s.minutes()?.let { parts.add(fmtMinutes(it)) }
        if (s.warmup) parts.add("✓ Warm-up")
        if (s.stretch) parts.add("✓ Stretching")
        val pbs = d.newPbs(s).size
        val title = "${programEmoji(s.programName, d.programs.firstOrNull { it.id == s.programId })} ${s.programName}" + if (pbs > 0) "  🏆" else ""
        listRow(cd, title, "${s.doneCount()}/${s.sets.size}", parts.joinToString(" · ")) { dayDialog(d.dayInfo(dt, now), now) }
    }
}

/** For one-off animations on the Body and Today screens. */
private var journeySeen = false
private var curveSeen = false
private var shownProteinValue: Int? = null
var MainActivity.shownProtein: Int?
    get() = shownProteinValue
    set(v) { shownProteinValue = v }

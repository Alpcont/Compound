package com.alp.compound

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.content.res.ColorStateList
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val REQ_EXPORT = 1
private const val REQ_IMPORT = 2
private const val REQ_CSV = 3
private const val REQ_PHOTO = 4
private const val REQ_NOTIFY = 5

class MainActivity : AppCompatActivity() {
    lateinit var store: Store
    lateinit var content: LinearLayout
    lateinit var scroll: ScrollView
    private lateinit var nav: BottomNavigationView

    var tab = 0
    private var editingProgramId: String? = null
    private var chartRange = 1
    private var progressExercise: String? = null

    // Bottom bar (max 5 items). Tab 5 = Settings and tab 6 = Notes, opened from the icons at the top right
    // of every main screen; `returnTab` is the tab they go back to.
    var returnTab = 0
    private val navItems = listOf(
        Triple("Today", R.drawable.ic_nav_today, 0), Triple("Habits", R.drawable.ic_nav_habits, 1),
        Triple("Body", R.drawable.ic_nav_body, 2), Triple("Progress", R.drawable.ic_nav_progress, 3),
        Triple("Plan", R.drawable.ic_nav_plan, 4)
    )
    private val ranges = listOf("1W" to 7, "1M" to 30, "3M" to 90, "6M" to 180, "1Y" to 365, "All" to 0)
    val today: String get() = LocalDate.now().toString()
    private val thumbs = HashMap<String, Bitmap>()
    private val worker = Executors.newSingleThreadExecutor()
    private val restHandler = Handler(Looper.getMainLooper())
    val d: AppData get() = store.data

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)
        content = findViewById(R.id.content)
        scroll = findViewById(R.id.scroll)
        nav = findViewById(R.id.nav)
        navItems.forEach { (title, icon, id) -> nav.menu.add(0, id, id, title).setIcon(icon) }
        nav.setOnItemSelectedListener { go(it.itemId); true }
        nav.setOnItemReselectedListener { if (tab >= 5 || editingProgramId != null) go(it.itemId) else scroll.smoothScrollTo(0, 0) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    editingProgramId != null -> { editingProgramId = null; render() }
                    tab == 7 -> closeNote()
                    tab >= 5 -> go(returnTab)
                    tab != 0 -> go(0)
                    else -> finish()
                }
            }
        })
        tab = savedInstanceState?.getInt("tab") ?: 0
        // Tablet / landscape: keep the content a readable width, centered.
        if (resources.configuration.screenWidthDp > 760) {
            content.layoutParams = FrameLayout.LayoutParams(dp(720), WRAP, Gravity.CENTER_HORIZONTAL)
        }
        if (tab == 7) tab = 6
        setupWorkBar()
        render()
        setupRestBar()
        Reminders.scheduleAll(this)
        showWhatsNewOnce(this) {}
    }

    /** The widget opens the app on Today. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getIntExtra("tab", -1) == 0 && ::store.isInitialized) {
            if (tab == 7) notesScreen.closeEditor()
            go(0)
        }
    }

    override fun onResume() {
        super.onResume()
        tickRest()
        if (workSession != null) tickClock()
    }

    override fun onPause() {
        super.onPause()
        if (tab == 7) notesScreen.saveEditor()
        restHandler.removeCallbacksAndMessages(null)
        clock.removeCallbacksAndMessages(null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
    }

    fun render() {
        nav.menu.findItem(if (tab >= 5) returnTab else tab)?.isChecked = true
        content.removeAllViews()
        hideWorkBar()
        when (tab) {
            0 -> renderToday()
            1 -> renderHabits()
            2 -> renderWeight()
            3 -> renderProgress()
            4 -> renderProgram()
            5 -> renderSettings()
            6 -> notesScreen.render()
            else -> notesScreen.renderEditor()
        }
        checkMilestones()
        newBadges(quiet = false)
    }

    fun go(t: Int) {
        // Leaving the note editor any way (bottom bar included) keeps what was typed.
        if (tab == 7 && t != 7) notesScreen.closeEditor()
        if (t >= 5 && tab < 5) returnTab = tab
        tab = t
        editingProgramId = null
        hideKeyboard()
        render()
        scroll.scrollTo(0, 0)
        // A gentle fade and slide when switching screens.
        if (animOn()) {
            content.alpha = 0f
            content.translationY = dp(12).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    // ---------------- 0.6: device settings and the icons at the top ----------------

    val ui by lazy { getSharedPreferences("ui", MODE_PRIVATE) }

    /** The Animations switch in Settings, and the phone's "Remove animations" setting. */
    fun animOn(): Boolean = ui.getBoolean("animations", true) && android.animation.ValueAnimator.areAnimatorsEnabled()

    val notesScreen by lazy { NotesScreen(this) }

    fun openNotes() { if (tab != 6) go(6) }
    fun closeNote() { val back = notesScreen.backTarget(); notesScreen.closeEditor(); go(back) }
    fun openSettings() { if (tab != 5) go(5) }

    /** ⚙️ or 📝 at the top right; `dot` marks open developer notes. */
    private fun topIcon(emoji: String, dot: Boolean, desc: String, onClick: () -> Unit): View {
        val f = FrameLayout(this)
        val t = TextView(this)
        t.text = emoji
        t.textSize = 22f
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        t.contentDescription = desc
        f.addView(t)
        if (dot) {
            val v = View(this)
            v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE5533D.toInt()) }
            f.addView(v, FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(8), dp(6), 0) })
        }
        f.setOnClickListener { onClick() }
        return f
    }

    // ---------------- Home ----------------

    private fun renderToday() {
        val now = LocalDate.now()
        header("Today", now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)))
        val week = d.week(mondayOf(now), now)
        renderCalendar(week, now)

        val info = week.first { it.date == now }
        val yesterday = d.dayInfo(now.minusDays(1), now)
        if (yesterday.status == DayStatus.MISSED && info.status != DayStatus.DONE && info.status != DayStatus.PARTIAL) {
            notice("Yesterday was missed. Never miss twice — today gets you back on track.")
        }
        val (run, current) = longestRun(week, now)
        if (run >= 4 && current) {
            notice("$run workout days in a row. Recovery matters in a deficit — tap a day to make it a rest day.")
        }

        val s = d.sessionOn(today)
        if (s != null) renderSession(s) else renderPlanned(info)

        renderPinnedNotes()
        if (now.dayOfWeek == java.time.DayOfWeek.SUNDAY) renderWeekCard()
        renderProtein()
        renderHabitChecks(compact = true)
        renderJourney(compact = true)
        renderCurve(mini = true)
        renderWeekSummary(week, now)
        renderHistory(now)

        if (d.weightOn(today) == null) {
            val cd = card()
            val r = row(cd)
            label("⚖️  Weight not logged yet", 15f, bold = true, parent = r).layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            r.addView(button("Log", primary = false) { go(2) })
        }
    }

    /** Productivity and Gym notes pinned to today. */
    private fun renderPinnedNotes() {
        val pinned = d.notes.filter { !it.developer && !it.hidden && it.pin == today }.sortedBy { it.created }
        if (pinned.isEmpty()) return
        val cd = card()
        label("📌 Pinned for today", 17f, bold = true, parent = cd)
        for (n in pinned) listRow(cd, n.headline(), "›", if (n.section == "gym") "Gym" else "Productivity", accent = true) { notesScreen.open(n) }
    }

    fun notice(text: String) {
        val cd = card(tonal = true)
        label(text, 14f, bold = true, parent = cd).setTextColor(c(R.color.on_brand_container))
    }

    private fun renderPlanned(info: DayInfo) {
        when (info.kind) {
            DayKind.WORKOUT -> {
                val p = d.programs.firstOrNull { it.id == info.programId } ?: return
                val caption = if (info.shifted) "TODAY · MOVED FROM A MISSED DAY" else "TODAY'S WORKOUT"
                renderStart(p, caption) { cd ->
                    cd.addView(button("Rest today instead", primary = false) { makeRestToday() }, full())
                }
            }
            DayKind.CARDIO -> {
                val cd = card(tonal = true)
                overline(if (info.shifted) "TODAY · MOVED FROM A MISSED DAY" else "TODAY'S CARDIO", cd)
                label("🏃 Cardio", 26f, bold = true, parent = cd).setTextColor(c(R.color.on_brand_container))
                label("${d.cardioOptions.joinToString(" · ")} · 20–30 min", 14f, parent = cd).setTextColor(c(R.color.on_brand_container))
                if (info.status == DayStatus.DONE) {
                    label("Done ✓", 16f, bold = true, parent = cd).setTextColor(c(R.color.brand))
                    d.cardioOn(today).forEach { label(it.text(), 14f, parent = cd) }
                    cd.addView(button("Undo", primary = false) { d.clearCardio(today); store.save(); render() }, full())
                } else {
                    cd.addView(button("Log cardio") { cardioDialog(today) }, full(12))
                    cd.addView(button("Rest today instead", primary = false) { makeRestToday() }, full())
                }
            }
            else -> {
                val cd = card(tonal = true)
                overline("TODAY", cd)
                label("😴 Rest day", 26f, bold = true, parent = cd).setTextColor(c(R.color.on_brand_container))
                if (today in d.restDays) {
                    label("Your planned workout moved to the next day.", 14f, parent = cd)
                    cd.addView(button("Undo rest day", primary = false) { d.restDays.remove(today); store.save(); render() }, full())
                } else {
                    label("Recovery is part of the plan. A walk still helps.", 14f, parent = cd).setTextColor(c(R.color.on_brand_container))
                }
                if (today !in d.cardioDone) {
                    cd.addView(button("I did cardio today", primary = false) { cardioDialog(today) }, full())
                } else {
                    d.cardioOn(today).forEach { label("Cardio done ✓ " + it.text(), 14f, parent = cd) }
                }
                val p = d.nextProgram() ?: return
                renderStart(p, "TRAIN ANYWAY?", tonal = false) {}
            }
        }
    }

    private fun makeRestToday() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Rest today?")
            .setMessage("Today's plan moves to the next day. A rest day you choose isn't counted as missed.")
            .setPositiveButton("Rest today") { _, _ ->
                if (today !in d.restDays) d.restDays.add(today)
                store.save(); render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderStart(initial: Program, caption: String, tonal: Boolean = true, extra: (LinearLayout) -> Unit) {
        var chosen: Program = initial
        val cd = card(tonal = tonal)
        val ink = c(if (tonal) R.color.on_brand_container else R.color.text_primary)
        overline(caption, cd)
        val title = label("${programEmoji(initial.name, initial)} ${initial.name}", 26f, bold = true, parent = cd).apply { setTextColor(ink) }
        val sub = label("", 14f, parent = cd).apply { setTextColor(ink) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        cd.addView(list)
        fun showList(p: Program) {
            list.removeAllViews()
            sub.text = "${p.exercises.size} exercises · ${p.exercises.sumOf { it.sets }} sets"
            p.exercises.forEach { e ->
                val r = row(list)
                r.setPadding(0, dp(3), 0, dp(3))
                exerciseTitle(r, e.name, e.muscle, 14f, ink)
                label("${e.sets}×${if (e.repMin == e.repMax) "${e.repMin}" else "${e.repMin}–${e.repMax}"}", 14f, bold = true, parent = r).setTextColor(ink)
            }
        }
        showList(initial)

        label("Or choose", 12f, secondary = true, parent = cd).setPadding(0, dp(14), 0, dp(6))
        val chips = LinearLayout(this)
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(chips)
        cd.addView(hs)
        val chipViews = mutableListOf<TextView>()
        fun styleChips() = chipViews.forEachIndexed { i, v -> styleChip(v, d.programs[i].id == chosen.id) }
        d.programs.forEach { p ->
            val v = chip(p.name) {
                chosen = p
                title.text = "${programEmoji(p.name, p)} ${p.name}"
                showList(p)
                styleChips()
            }
            chipViews.add(v)
            chips.addView(v)
        }
        styleChips()

        cd.addView(button("Start workout") {
            d.startSession(chosen, today)
            store.save()
            render()
        }, full(12))
        extra(cd)
    }

    // ---------------- Calendar ----------------

    private var showMonth = false
    private var shownMonth: YearMonth = YearMonth.now()
    private val missColor = 0xFFC0503A.toInt()
    private val palette = listOf(0xFF4C7BD9, 0xFFE08A3C, 0xFF8A63D2, 0xFFD0574E, 0xFF3AA6A6, 0xFFB58B2A).map { it.toInt() }

    private fun renderCalendar(week: List<DayInfo>, now: LocalDate) {
        val cd = card()
        val head = row(cd)
        val titleText = if (showMonth) shownMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)) else "This week"
        label(titleText, 17f, bold = true, parent = head).layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        if (showMonth) {
            head.addView(small("‹") { shownMonth = shownMonth.minusMonths(1); render() })
            head.addView(small("›") { shownMonth = shownMonth.plusMonths(1); render() })
        }
        head.addView(small(if (showMonth) "Week" else "Month") {
            showMonth = !showMonth
            shownMonth = YearMonth.from(now)
            render()
        })

        if (!showMonth) {
            val r = row(cd)
            week.forEach { r.addView(dayCell(it, now, letter = true), cellLp()) }
        } else {
            val letters = row(cd)
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                val t = label(it, 12f, secondary = true, parent = letters)
                t.gravity = Gravity.CENTER
                t.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            }
            var monday = mondayOf(shownMonth.atDay(1))
            while (!monday.isAfter(shownMonth.atEndOfMonth())) {
                val r = row(cd)
                d.week(monday, now).forEach { di ->
                    if (YearMonth.from(di.date) == shownMonth) r.addView(dayCell(di, now, letter = false), cellLp())
                    else r.addView(View(this), cellLp())
                }
                monday = monday.plusWeeks(1)
            }
        }
        label("✓ done   ◐ partial   ✕ missed   😴 rest   💪 upper   🦵 lower   🏃 cardio", 11f, secondary = true, parent = cd)
            .setPadding(0, dp(8), 0, 0)
    }

    private fun cellLp() = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) }

    private fun kindColor(di: DayInfo): Int = when (di.kind) {
        DayKind.WORKOUT -> {
            val i = d.programs.indexOfFirst { it.id == di.programId }
            if (i < 0) c(R.color.text_secondary) else palette[i % palette.size]
        }
        DayKind.CARDIO -> c(R.color.brand)
        else -> c(R.color.text_secondary)
    }

    private fun shortName(name: String): String =
        name.split(" ").filter { it.isNotEmpty() }.joinToString("") { it.take(1) }.take(3).uppercase(Locale.ENGLISH)

    private fun dayCell(di: DayInfo, now: LocalDate, letter: Boolean): View {
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER_HORIZONTAL
        v.setPadding(0, dp(6), 0, dp(6))
        val col = kindColor(di)
        val filled = di.status == DayStatus.DONE
        val white = 0xFFFFFFFF.toInt()
        if (letter) {
            val t = label(di.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), 11f, parent = v)
            t.setTextColor(if (filled) white else c(R.color.text_secondary))
            t.gravity = Gravity.CENTER
        }
        val num = label(di.date.dayOfMonth.toString(), 15f, bold = di.date == now, parent = v)
        num.setTextColor(if (filled) white else c(R.color.text_primary))
        num.gravity = Gravity.CENTER
        val markText = when (di.status) {
            DayStatus.DONE -> "✓"
            DayStatus.PARTIAL -> "◐"
            DayStatus.MISSED -> "✕"
            DayStatus.REST -> "😴"
            DayStatus.NONE -> " "
            DayStatus.TODAY, DayStatus.UPCOMING -> when (di.kind) {
                DayKind.CARDIO -> "🏃"
                DayKind.WORKOUT -> programEmoji(di.label, d.programs.firstOrNull { it.id == di.programId })
                else -> "😴"
            }
        }
        val mark = label(markText, 12f, bold = true, parent = v)
        mark.setTextColor(when {
            filled -> white
            di.status == DayStatus.MISSED -> missColor
            else -> col
        })
        mark.gravity = Gravity.CENTER

        val bg = GradientDrawable()
        bg.cornerRadius = dp(10).toFloat()
        when (di.status) {
            DayStatus.DONE -> bg.setColor(col)
            DayStatus.PARTIAL, DayStatus.UPCOMING, DayStatus.TODAY -> bg.setStroke(dp(1), col)
            DayStatus.MISSED -> bg.setStroke(dp(1), missColor)
            else -> {}
        }
        if (di.date == now) {
            val ring = when {
                filled -> c(R.color.text_primary)
                di.kind == DayKind.REST || di.kind == DayKind.NONE -> c(R.color.brand)
                else -> col
            }
            bg.setStroke(dp(3), ring)
        }
        v.background = bg
        if (di.status != DayStatus.NONE) v.setOnClickListener { dayDialog(di, now) }
        return v
    }

    /** A day with a logged workout or done cardio is fixed: it can't be swapped. */
    private fun logged(date: LocalDate): Boolean {
        val ds = date.toString()
        return ds in d.cardioDone || d.sessions.any { it.date == ds && it.doneCount() > 0 }
    }

    private fun canSwap(date: LocalDate, now: LocalDate) = !date.isBefore(now) && !logged(date)

    fun dayDialog(di: DayInfo, now: LocalDate) {
        val ds = di.date.toString()
        val lines = mutableListOf<String>()
        val s = di.session
        when {
            s != null -> {
                val vol = s.sets.filter { it.done }.sumOf { (it.weight ?: 0.0) * (it.reps ?: 0) }
                lines.add("${programEmoji(s.programName, d.programs.firstOrNull { it.id == s.programId })} ${s.programName}: ${s.doneCount()} of ${s.sets.size} sets (${s.donePct()}%)")
                lines.add("Volume: ${fmtNum(vol)} kg")
                s.minutes()?.let { lines.add("Duration: ${fmtMinutes(it)}") }
                val warm = listOfNotNull(if (s.warmup) "✓ Warm-up" else null, if (s.stretch) "✓ Stretching" else null)
                if (warm.isNotEmpty()) lines.add(warm.joinToString("  "))
                val pbs = d.newPbs(s)
                if (pbs.isNotEmpty()) lines.add("🏆 " + pbs.joinToString("\n🏆 "))
                lines.add(if (di.status == DayStatus.DONE) "Counts as done." else "Under $DONE_PCT% of the plan, so it counts as partial.")
            }
            di.kind == DayKind.CARDIO -> {
                val entries = d.cardioOn(ds)
                when {
                    entries.isNotEmpty() -> entries.forEach { lines.add("Cardio: " + it.text()) }
                    ds in d.cardioDone -> lines.add("Cardio (no details logged)")
                    else -> lines.add("Cardio: ${d.cardioOptions.joinToString(", ")}, 20–30 min")
                }
                lines.add(when (di.status) {
                    DayStatus.DONE -> "Done ✓"
                    DayStatus.MISSED -> "Missed"
                    else -> "Planned"
                })
            }
            di.kind == DayKind.WORKOUT -> {
                lines.add(if (di.status == DayStatus.MISSED) "${di.label} was planned and missed." else "Planned: ${di.label}")
                d.programs.firstOrNull { it.id == di.programId }?.exercises?.forEach { lines.add("• ${it.name} — ${it.target()}") }
            }
            else -> lines.add(if (ds in d.restDays) "Rest day (set by you)." else "Rest day.")
        }
        if (di.shifted && di.status != DayStatus.MISSED) lines.add("\nMoved here from a missed day.")
        val swapped = d.isSwapped(di.date)
        if (swapped) lines.add("\nSwapped: this day's plan traded places with another day this week.")

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(24), 0) }
        label(lines.joinToString("\n"), 15f, parent = box)
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(pretty(di.date))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("OK", null)
            .create()
        fun action(text: String, f: () -> Unit) = box.addView(button(text, primary = false) { dlg.dismiss(); f() }, full())
        val future = !di.date.isBefore(now)
        when {
            future && ds in d.restDays ->
                action("Undo rest day") { d.restDays.remove(ds); store.save(); render() }
            future && s == null && (di.kind == DayKind.WORKOUT || di.kind == DayKind.CARDIO) && di.status != DayStatus.DONE ->
                action("Make rest day") { d.restDays.add(ds); store.save(); render() }
            !future && di.kind == DayKind.CARDIO && di.status == DayStatus.MISSED ->
                action("Log cardio") { cardioDialog(ds) }
            !future && di.kind == DayKind.CARDIO && di.status == DayStatus.DONE ->
                action("Undo cardio") { d.clearCardio(ds); store.save(); render() }
        }
        if (canSwap(di.date, now)) action("Swap with…") { swapDialog(di.date, now) }
        if (swapped && canSwap(di.date, now)) action("Undo swap") { d.undoSwap(di.date); store.save(); render() }
        dlg.show()
    }

    private fun swapDialog(date: LocalDate, now: LocalDate) {
        val others = d.week(mondayOf(date), now).filter { it.date != date && canSwap(it.date, now) }
        if (others.isEmpty()) { alert("Nothing to swap with", "Only today and later days of this week without a logged workout or cardio can be swapped."); return }
        val names = others.map { "${pretty(it.date)} — ${if (it.kind == DayKind.REST || it.kind == DayKind.NONE) "Rest" else it.label}" }
        MaterialAlertDialogBuilder(this)
            .setTitle("Swap ${pretty(date)} with…")
            .setItems(names.toTypedArray()) { _, i ->
                d.addSwap(date, others[i].date)
                store.save()
                render()
                toast("Swapped for this week only")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun cardioDialog(date: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0) }
        fun choices(title: String, options: List<String>, start: String): () -> String {
            label(title, 12f, secondary = true, parent = box).setPadding(0, dp(8), 0, dp(4))
            var chosen = start
            val r = LinearLayout(this)
            val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }
            box.addView(hs)
            val views = mutableListOf<TextView>()
            fun style() = views.forEachIndexed { i, v -> styleChip(v, options[i] == chosen) }
            options.forEach { o -> views.add(chip(o) { chosen = o; style() }.also { r.addView(it) }) }
            style()
            return { chosen }
        }
        fun field(title: String, value: String, hint: String, decimal: Boolean): EditText {
            label(title, 12f, secondary = true, parent = box).setPadding(0, dp(12), 0, 0)
            val et = numberField(value, hint, decimal)
            et.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            box.addView(et, full(0))
            return et
        }
        val types = d.cardioOptions.ifEmpty { mutableListOf("Cardio") }
        val last = d.cardio.lastOrNull()
        val type = choices("Type", types, last?.type?.takeIf { it in types } ?: types[0])
        val min = field("Minutes", (last?.minutes ?: 25).toString(), "minutes", decimal = false)
        val rpe = choices("Effort (RPE 1 = very easy, 10 = all-out)", (1..10).map { it.toString() }, (last?.rpe ?: 5).toString())
        val km = field("Distance in km (optional)", "", "e.g. 3.2", decimal = true)
        MaterialAlertDialogBuilder(this)
            .setTitle("Log cardio · " + pretty(LocalDate.parse(date)))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                val m = min.text.toString().trim().toIntOrNull()
                val kmText = km.text.toString().trim()
                val dist = if (kmText.isEmpty()) null else parseNum(kmText)
                when {
                    m == null || m !in 1..600 -> toast("Minutes must be 1–600, nothing saved")
                    kmText.isNotEmpty() && (dist == null || dist < 0 || dist > 300) -> toast("Distance isn't valid, nothing saved")
                    else -> { d.logCardio(date, type(), m, rpe().toInt(), dist); store.save(); hideKeyboard(); render() }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderWeekSummary(week: List<DayInfo>, now: LocalDate) {
        val tpl = d.template()
        val gymPlanned = tpl.count { it.startsWith("p:") }
        val cardioPlanned = tpl.count { it == "cardio" }
        val workouts = week.filter { it.kind == DayKind.WORKOUT }
        val done = workouts.count { it.status == DayStatus.DONE }
        val partial = workouts.count { it.status == DayStatus.PARTIAL }
        val missed = workouts.count { it.status == DayStatus.MISSED }
        val cardio = week.count { it.date.toString() in d.cardioDone }

        val cd = card()
        label("This week", 17f, bold = true, parent = cd)
        val extra = listOfNotNull(
            if (partial > 0) "$partial partial" else null,
            if (missed > 0) "$missed missed" else null
        )
        if (extra.isNotEmpty()) label(extra.joinToString(" · "), 13f, secondary = true, parent = cd)
        val avg = d.avg7(now)
        val prev = d.avg7(now.minusDays(7))
        val t = mutableListOf("$done/$gymPlanned" to "gym")
        if (cardioPlanned > 0) t.add("$cardio/$cardioPlanned" to "cardio")
        if (avg != null) t.add(fmtKg(avg) to if (prev != null) "kg avg · ${signed(avg - prev)}" else "kg avg")
        tiles(cd, t)
    }

    private fun renderHistory(now: LocalDate) {
        val weeks = d.allWeeks(now)
        if (weeks.isEmpty()) return
        val cd = card()
        label("Consistency", 17f, bold = true, parent = cd)
        fun pct(v: Int?) = if (v == null) "—" else "$v%"
        tiles(cd, listOf(pct(consistency(weeks.takeLast(4))) to "last 4 weeks", pct(consistency(weeks)) to "all time"))

        val shown = weeks.takeLast(8)
        val planned = d.template().count { it.startsWith("p:") }
        val max = maxOf(planned, shown.maxOf { it.done }, 1)
        val bars = LinearLayout(this)
        cd.addView(bars, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        val fmt = DateTimeFormatter.ofPattern("d/M", Locale.ENGLISH)
        for (w in shown) {
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            label("${w.done}", 12f, parent = col).gravity = Gravity.CENTER
            val bar = View(this)
            bar.background = GradientDrawable().apply { setColor(c(R.color.brand)); cornerRadius = dp(4).toFloat() }
            col.addView(bar, LinearLayout.LayoutParams(dp(18), maxOf(dp(2), dp(90) * w.done / max)))
            label(w.monday.format(fmt), 10f, secondary = true, parent = col).gravity = Gravity.CENTER
            bars.addView(col, LinearLayout.LayoutParams(0, dp(130), 1f))
        }
        label("Gym days per week", 11f, secondary = true, parent = cd)
    }

    private fun renderSession(s: Session) {
        val program = d.programs.firstOrNull { it.id == s.programId }
        overline(if (s.finished) "FINISHED ✓" else "IN PROGRESS", content).setPadding(0, dp(16), 0, 0)
        label("${programEmoji(s.programName, program)} ${s.programName}", 28f, bold = true)
        val summary = label("", 14f, secondary = true)
        fun updateProgress(animate: Boolean = true) {
            summary.text = "${s.doneCount()} of ${s.sets.size} sets · ${s.donePct()}%" + (s.minutes()?.let { " · ${fmtMinutes(it)}" } ?: "")
            showWorkBar(s, animate)
        }
        d.lastWorkoutNote(s)?.let { noteLine("Last ${s.programName}: $it", content) }

        // Warm-up and stretching: tick lines before the first exercise (not counted as sets).
        if ((program?.warmup ?: true) || s.warmup || s.stretch) {
            val wc = card()
            fun warmRow(text: String, timerName: String, get: () -> Boolean, set: (Boolean) -> Unit) {
                val r = row(wc)
                val cb = MaterialCheckBox(this)
                cb.text = text
                cb.textSize = 15f
                cb.setTextColor(c(R.color.text_primary))
                cb.isChecked = get()
                cb.setOnCheckedChangeListener { _, on ->
                    set(on)
                    if (on) { markStart(s); bounce(cb); buzz() }
                    touch(s); updateProgress()
                }
                r.addView(cb, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (!s.finished) r.addView(small("▶ 5:00") { startRest(300, timerName) })
            }
            warmRow("🔥 Warm-up · 5 min", "Warm-up", { s.warmup }, { s.warmup = it })
            warmRow("🧘 Stretching · 5 min", "Stretching", { s.stretch }, { s.stretch = it })
        }

        for ((exId, sets) in s.sets.groupBy { it.exerciseId }) {
            val ex = program?.exercises?.firstOrNull { it.id == exId }
            val name = sets[0].exerciseName
            val cd = card()
            exerciseTitle(cd, name, ex?.muscle ?: d.programs.flatMap { it.exercises }.firstOrNull { it.name.equals(name, ignoreCase = true) }?.muscle ?: "", 17f)
            if (ex != null) label(ex.target(), 13f, secondary = true, parent = cd)
            // Gym notes linked to this exercise: permanent cues, every time it comes up.
            for (n in d.cuesFor(name)) {
                val cue = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                cue.background = GradientDrawable().apply { setColor(c(R.color.brand_container)); cornerRadius = dp(12).toFloat() }
                cue.setPadding(dp(12), dp(8), dp(12), dp(8))
                label("📌 " + n.headline(), 14f, bold = true, parent = cue).setTextColor(c(R.color.on_brand_container))
                val more = (if (n.title.isBlank()) n.text.substringAfter('\n', "") else n.text).trim()
                if (more.isNotEmpty()) label(more, 13f, parent = cue).apply { setTextColor(c(R.color.on_brand_container)); maxLines = 3 }
                cue.setOnClickListener { notesScreen.open(n) }
                cd.addView(cue, full(6))
            }
            if (!s.finished) plateauHint(cd, name)
            d.lastExerciseNote(name, s)?.let { noteLine("Last time: $it", cd) }
            val hint = ex?.let { d.overloadHint(it, s) }
            if (ex != null && hint != null && !s.finished && sets.none { (it.weight ?: 0.0) >= hint }) {
                val hr = row(cd)
                label("↑ Last time every set hit ${ex.repMax} reps — try ${fmtNum(hint)} kg", 13f, bold = true, parent = hr).apply {
                    setTextColor(c(R.color.brand))
                    layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
                }
                hr.addView(small("Apply") {
                    sets.filter { !it.done }.forEach { it.weight = hint }
                    touch(s); render()
                })
            }
            val restSec = ex?.restSec ?: d.programs.flatMap { it.exercises }.firstOrNull { it.name.equals(name, ignoreCase = true) }?.restSec ?: 90
            val rec = d.recordBefore(name, s)
            for (set in sets) {
                val r = row(cd)
                r.setPadding(0, dp(4), 0, dp(4))
                label("Set ${set.setIndex + 1}", 14f, secondary = true, parent = r).minWidth = dp(52)
                val w = numberField(set.weight?.let { fmtNum(it) } ?: "", "kg", decimal = true)
                r.addView(w, LinearLayout.LayoutParams(0, WRAP, 1f))
                label("×", 15f, secondary = true, parent = r).setPadding(dp(8), 0, dp(8), 0)
                val rp = numberField(set.reps?.toString() ?: "", "reps", decimal = false)
                r.addView(rp, LinearLayout.LayoutParams(0, WRAP, 1f))
                // "🏆 PB" shows when this ticked set beats the best est. 1RM or heaviest weight from earlier workouts.
                val pb = label("🏆", 15f, bold = true, parent = r)
                pb.setPadding(dp(6), 0, 0, 0)
                pb.contentDescription = "Personal best"
                fun refreshPb() { pb.visibility = if (set.isPb(rec)) View.VISIBLE else View.INVISIBLE }
                refreshPb()
                val cb = MaterialCheckBox(this)
                cb.isChecked = set.done
                r.addView(cb)
                w.afterChange { set.weight = parseNum(it); touch(s); refreshPb() }
                rp.afterChange { set.reps = it.trim().toIntOrNull(); touch(s); refreshPb() }
                cb.setOnCheckedChangeListener { _, on ->
                    set.done = on
                    if (on) markStart(s)
                    touch(s); updateProgress(); refreshPb()
                    if (on) {
                        bounce(cb)
                        buzz()
                        if (set.isPb(rec) && animOn()) {
                            pb.scaleX = 0f; pb.scaleY = 0f
                            pb.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                            ConfettiView.burst(r, content, 22, 0.8f)
                        }
                    }
                    if (on && !s.finished && restSec > 0) startRest(restSec)
                }
            }
            val note = EditText(this)
            note.setText(s.exNotes[name] ?: "")
            note.hint = "Note for next time (e.g. seat 4)"
            note.textSize = 14f
            note.setTextColor(c(R.color.text_primary))
            note.setHintTextColor(c(R.color.text_secondary))
            note.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            cd.addView(note, full(4))
            note.afterChange { t ->
                if (t.isBlank()) s.exNotes.remove(name) else s.exNotes[name] = t.trim()
                touch(s)
            }
        }

        val actions = card()
        label("Workout note (shown next ${s.programName})", 12f, secondary = true, parent = actions)
        val wn = EditText(this)
        wn.setText(s.note)
        wn.hint = "e.g. felt strong, gym busy"
        wn.setTextColor(c(R.color.text_primary))
        wn.setHintTextColor(c(R.color.text_secondary))
        wn.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        actions.addView(wn, full(0))
        wn.afterChange { s.note = it.trim(); touch(s) }
        if (!s.finished) {
            actions.addView(button("Finish workout") { finishWorkout(s) }, full())
        } else {
            actions.addView(button("Reopen workout", primary = false) {
                s.finished = false; touch(s); render()
            }, full())
        }
        actions.addView(button("Discard workout", primary = false) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Discard this workout?")
                .setMessage("Everything logged in today's ${s.programName} will be deleted.")
                .setPositiveButton("Discard") { _, _ -> d.sessions.remove(s); store.save(); render() }
                .setNegativeButton("Cancel", null)
                .show()
        }, full())
        updateProgress(animate = false)
    }

    /** The session timer starts at the first tick (warm-up included); only the start time is stored. */
    private fun markStart(s: Session) { if (s.startedAt <= 0L) s.startedAt = nowMs() }

    /** A small bounce on a tick box. */
    fun bounce(v: View) {
        if (!animOn()) return
        v.animate().cancel()
        v.scaleX = 0.8f; v.scaleY = 0.8f
        v.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(4f)).start()
    }

    /** A short vibration. */
    fun buzz() {
        try {
            val vib = getSystemService(android.os.Vibrator::class.java) ?: return
            vib.vibrate(android.os.VibrationEffect.createOneShot(18, 120))
        } catch (e: Exception) {}
    }

    /** Exercise name with its muscle-group icon. */
    fun exerciseTitle(parent: ViewGroup, name: String, muscle: String, size: Float, color: Int? = null): TextView {
        val r = row(parent)
        val iv = ImageView(this)
        iv.setImageResource(muscleIcon(muscleOf(name, muscle)))
        iv.setColorFilter(color ?: c(R.color.brand))
        iv.contentDescription = MUSCLES.firstOrNull { it.first == muscleOf(name, muscle) }?.second
        r.addView(iv, LinearLayout.LayoutParams(dp(if (size >= 16f) 22 else 18), dp(if (size >= 16f) 22 else 18)).apply { marginEnd = dp(10) })
        val t = label(name, size, bold = size >= 16f, parent = r)
        t.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        color?.let { t.setTextColor(it) }
        return t
    }

    // ---------------- Workout progress bar (stays at the top while scrolling) ----------------

    private lateinit var workBar: LinearLayout
    private lateinit var workText: TextView
    private lateinit var workTime: TextView
    private lateinit var workProg: com.google.android.material.progressindicator.LinearProgressIndicator
    private var workSession: Session? = null
    private val clock = Handler(Looper.getMainLooper())

    private fun setupWorkBar() {
        val root = findViewById<View>(R.id.restBar).parent as LinearLayout
        workBar = LinearLayout(this)
        workBar.orientation = LinearLayout.VERTICAL
        workBar.setBackgroundColor(c(R.color.tab_bar))
        workBar.setPadding(dp(20), dp(10), dp(20), dp(12))
        workBar.visibility = View.GONE
        val r = row(workBar)
        workText = label("", 16f, bold = true, parent = r)
        workText.typeface = Fonts.manrope(this, 800)
        workText.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        workTime = label("", 15f, bold = true, parent = r)
        workTime.typeface = Fonts.manrope(this, 700)
        workProg = com.google.android.material.progressindicator.LinearProgressIndicator(this)
        workProg.max = 1000
        workProg.trackThickness = dp(10)
        workProg.trackCornerRadius = dp(5)
        workProg.trackColor = c(R.color.field)
        workBar.addView(workProg, full(8))
        root.addView(workBar, 1)
    }

    private fun showWorkBar(s: Session, animate: Boolean) {
        if (tab != 0 || s.finished) { hideWorkBar(); return }
        workSession = s
        workBar.visibility = View.VISIBLE
        val total = s.sets.size
        val done = s.doneCount()
        workText.text = "$done / $total sets"
        val frac = if (total == 0) 0f else done.toFloat() / total
        // The colour warms from green to amber as the bar fills.
        workProg.setIndicatorColor(mixColor(c(R.color.brand), 0xFFF08A24.toInt(), frac * frac))
        workProg.setProgressCompat((frac * 1000).toInt(), animate && animOn())
        tickClock()
    }

    private fun hideWorkBar() {
        workSession = null
        if (::workBar.isInitialized) workBar.visibility = View.GONE
        clock.removeCallbacksAndMessages(null)
    }

    private fun tickClock() {
        clock.removeCallbacksAndMessages(null)
        val s = workSession ?: return
        if (s.startedAt <= 0) { workTime.text = "⏱ 0:00"; return }
        val sec = ((nowMs() - s.startedAt) / 1000).coerceAtLeast(0)
        workTime.text = if (sec >= 3600) String.format(Locale.US, "⏱ %d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
        else String.format(Locale.US, "⏱ %d:%02d", sec / 60, sec % 60)
        clock.postDelayed({ tickClock() }, 1000)
    }

    private fun noteLine(text: String, parent: ViewGroup) {
        label("📝 $text", 14f, parent = parent).apply { setTextColor(c(R.color.brand)); setPadding(0, dp(4), 0, dp(4)) }
    }

    // ---------------- Rest timer ----------------

    private fun setupRestBar() {
        findViewById<View>(R.id.restSkip).setOnClickListener { stopRest() }
        findViewById<View>(R.id.restPlus).setOnClickListener { adjustRest(15) }
        findViewById<View>(R.id.restMinus).setOnClickListener { adjustRest(-15) }
    }

    private fun startRest(sec: Int, kind: String = "Rest") {
        askNotificationPermission()
        Reminders.startRest(this, sec, kind)
        tickRest()
    }

    private fun adjustRest(by: Int) {
        val left = ((Reminders.restEnd(this) - System.currentTimeMillis()) / 1000).toInt() + by
        if (left <= 0) stopRest() else { Reminders.startRest(this, left, Reminders.restKind(this)); tickRest() }
    }

    private fun stopRest() {
        Reminders.cancelRest(this)
        tickRest()
    }

    private fun tickRest() {
        restHandler.removeCallbacksAndMessages(null)
        val bar = findViewById<View>(R.id.restBar)
        val left = Reminders.restEnd(this) - System.currentTimeMillis()
        if (left <= 0) { bar.visibility = View.GONE; return }
        bar.visibility = View.VISIBLE
        val sec = ((left + 999) / 1000).toInt()
        findViewById<TextView>(R.id.restText).text = String.format(Locale.US, "%s  %d:%02d", Reminders.restKind(this), sec / 60, sec % 60)
        restHandler.postDelayed({ tickRest() }, 250)
    }

    private fun askNotificationPermission() {
        if (!Reminders.canNotify(this) && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFY)
        }
    }

    // ---------------- Habits ----------------

    private fun renderHabitChecks(compact: Boolean) {
        val cd = card()
        val head = row(cd)
        label(if (compact) "Today's habits" else "Today's checkboxes", 17f, bold = true, parent = head)
            .layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        if (!compact) head.addView(small("Edit list") { editHabits() })
        if (d.habits.isEmpty()) {
            label("No habits yet. Add some on the Habits tab.", 14f, parent = cd)
            return
        }
        val status = label("", 13f, secondary = true, parent = cd)
        fun update() {
            val n = d.habitsDoneOn(today).size
            val streak = daysInARow(LocalDate.now()) { d.allHabitsDone(it) }
            status.text = "$n of ${d.habits.size} done" + if (streak > 0) " · all ticked $streak day(s) in a row" else ""
        }
        update()
        for (h in d.habits) {
            val cb = MaterialCheckBox(this)
            cb.text = h
            cb.textSize = 15f
            cb.setTextColor(c(R.color.text_primary))
            cb.isChecked = h in d.habitsDoneOn(today)
            cb.setOnCheckedChangeListener { _, on -> d.setHabit(today, h, on); store.save(); update() }
            cd.addView(cb)
        }
    }

    private fun editHabits() {
        askText("Daily checkboxes", d.habits.joinToString("\n"), "One habit per line", multiLine = true) { text ->
            val list = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            d.habits.clear(); d.habits.addAll(list)
            store.save(); render()
        }
    }

    private fun renderHabits() {
        header("Habits")
        val now = LocalDate.now()
        renderAtomicCard()

        val ic = card(tonal = true)
        overline("WHO I'M BECOMING", ic)
        label(d.identity, 21f, bold = true, parent = ic).apply { setTypeface(null, Typeface.BOLD_ITALIC); setTextColor(c(R.color.on_brand_container)) }
        ic.addView(small("Edit") {
            askText("Identity", d.identity, "I'm someone who…") { t ->
                if (t.isNotBlank()) { d.identity = t.trim(); store.save(); render() }
            }
        })

        val sc = card()
        label("Streaks", 17f, bold = true, parent = sc)
        val nums = mutableListOf(d.planStreak(now) to "training days", daysInARow(now) { d.weightOn(it) != null } to "weigh-ins")
        if (d.habits.isNotEmpty()) nums.add(daysInARow(now) { d.allHabitsDone(it) } to "all boxes")
        val tv = tiles(sc, nums.map { "🔥 ${it.first}" to it.second })
        nums.forEachIndexed { i, (n, cap) -> roll(tv[i], "streak_$cap", n.toDouble()) { "🔥 ${Math.round(it)}" } }
        val (missed, _) = d.missedRun(now)
        if (missed >= 2) label("$missed planned days missed in a row. Never miss twice — do something small today.", 14f, bold = true, parent = sc)
            .setTextColor(c(R.color.brand))
        label("In a row. Rest days don't break it.", 11f, secondary = true, parent = sc).setPadding(0, dp(6), 0, 0)

        renderHabitChecks(compact = false)
        renderBadgeShelf()

        val lc = card()
        label("The 4 laws, applied", 17f, bold = true, parent = lc)
        listOf(
            "1. Make it obvious" to "Home shows today's workout as soon as you open the app. Pack the gym bag the night before.",
            "2. Make it attractive" to "Save a favourite podcast or playlist for the gym only.",
            "3. Make it easy" to "Just show up. A partial workout counts, and missed days shift forward instead of piling up.",
            "4. Make it satisfying" to "Tick every set, chase PBs, watch the 7-day average and the milestones. Never miss twice."
        ).forEach { (h, t) ->
            label(h, 15f, bold = true, parent = lc).setPadding(0, dp(8), 0, 0)
            label(t, 14f, parent = lc)
        }

        renderReminderSettings()
    }

    private fun renderReminderSettings() {
        val cd = card()
        label("Reminders", 17f, bold = true, parent = cd)
        label("Only sent when still needed.", 12f, secondary = true, parent = cd)
        for (r in Reminder.values()) if (r != Reminder.REVIEW) reminderRow(cd, r)
        label("Not arriving? App info → Battery → Unrestricted.", 12f, secondary = true, parent = cd).setPadding(0, dp(8), 0, 0)
        cd.addView(button("Open app info", primary = false) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }, full())
        if (!Reminders.canNotify(this)) {
            label("Notifications are off for Compound, so reminders can't show.", 13f, bold = true, parent = cd).setPadding(0, dp(8), 0, 0)
            cd.addView(button("Allow notifications") { askNotificationPermission() }, full())
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIFY && (tab == 1 || tab == 5)) render()
    }

    fun touch(s: Session) {
        s.lastModified = nowMs()
        store.save()
    }

    private fun finishWorkout(s: Session) {
        hideKeyboard()
        if (s.doneCount() == 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Nothing ticked yet")
                .setMessage("Finish ${s.programName} anyway? It won't count as a workout.")
                .setPositiveButton("Finish") { _, _ -> celebrate(s) }
                .setNegativeButton("Keep going", null)
                .show()
        } else celebrate(s)
    }

    /** Finish: a full-screen celebration, then the optional reflection. */
    private fun celebrate(s: Session) {
        s.finished = true
        if (s.startedAt > 0) s.endedAt = nowMs()
        touch(s)
        stopRest()
        val earned = newBadges(quiet = true)
        render()
        val program = d.programs.firstOrNull { it.id == s.programId }
        fullScreen("Keep compounding", onClose = {
            if (d.reflectionOn && s.doneCount() > 0) notesScreen.reflect(s)
        }) { body, dlg ->
            val e = label(programEmoji(s.programName, program), 64f, parent = body)
            e.gravity = Gravity.CENTER
            e.setPadding(0, dp(24), 0, 0)
            label("Workout done!", 32f, bold = true, parent = body).gravity = Gravity.CENTER
            label("${s.programName} · ${pretty(LocalDate.parse(s.date))}", 15f, secondary = true, parent = body).gravity = Gravity.CENTER
            val done = s.sets.filter { it.done }
            val vt = tiles(body, listOf((s.minutes()?.let { fmtMinutes(it) } ?: "—") to "duration", "0" to "kg lifted",
                "${done.size}/${s.sets.size}" to "sets"))
            roll(vt[1], null, s.volume(), from = 0.0) { fmtNum(Math.round(it).toDouble()) }
            val extras = listOfNotNull(if (s.warmup) "✓ Warm-up" else null, if (s.stretch) "✓ Stretching" else null)
            if (extras.isNotEmpty()) label(extras.joinToString("   "), 14f, secondary = true, parent = body).setPadding(dp(4), dp(10), 0, 0)
            if (s.donePct() < DONE_PCT && done.isNotEmpty()) label("Under $DONE_PCT% of the plan, so it counts as partial. Showing up still counts.", 14f, parent = body)
                .setPadding(dp(4), dp(10), 0, 0)
            val pbs = d.newPbs(s)
            if (pbs.isNotEmpty()) {
                val pc = card(tonal = true, parent = body)
                label("🏆 New PBs", 18f, bold = true, parent = pc).setTextColor(c(R.color.on_brand_container))
                pbs.forEach { label("• $it", 14f, parent = pc).apply { setTextColor(c(R.color.on_brand_container)); setPadding(0, dp(4), 0, 0) } }
            }
            val sc = card(parent = body)
            val streak = d.planStreak(LocalDate.now())
            label("🔥 $streak training day${if (streak == 1) "" else "s"} in a row", 18f, bold = true, parent = sc)
            label("Rest days don't break it. Small gains, repeated.", 13f, secondary = true, parent = sc)
            if (earned.isNotEmpty()) {
                val bc = card(parent = body)
                label("Badges earned", 18f, bold = true, parent = bc)
                earned.forEach { b -> label("${b.emoji}  ${b.title}", 15f, parent = bc).setPadding(0, dp(6), 0, 0) }
            }
            if (animOn()) body.post { ConfettiView.burst(e, body, 60, 1.6f) }
        }
    }

    // ---------------- Weight ----------------

    private fun renderWeight() {
        header("Body")

        val cd = card()
        overline("TODAY'S WEIGHT (KG)", cd, tonal = false)
        val r = row(cd)
        val input = numberField(d.weightOn(today)?.let { fmtKg(it.kg) } ?: "", "e.g. 98.4", decimal = true)
        input.textSize = 22f
        input.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        r.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        r.addView(button("Save") {
            val kg = parseNum(input.text.toString())
            if (kg == null || kg < 20 || kg > 400) toast("Enter a weight between 20 and 400 kg")
            else { saveWeight(today, kg); hideKeyboard(); toast("Saved ${fmtKg(kg)} kg") }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        label("Morning, after the toilet, before eating.", 12f, secondary = true, parent = cd).setPadding(0, dp(8), 0, 0)

        val ws = d.weights.sortedBy { it.date }
        if (ws.isEmpty()) { renderWaist(); renderPhotos(); return }
        renderJourney(compact = false)
        val lastDate = LocalDate.parse(ws.last().date)
        val firstDate = LocalDate.parse(ws.first().date)
        val avgNow = d.avg7(lastDate) ?: ws.last().kg

        val sc = card()
        overline("7-DAY AVERAGE", sc, tonal = false)
        val big = row(sc)
        roll(label(fmtKg(avgNow), 40f, bold = true, parent = big), "avg", avgNow) { fmtKg(it) }
        label(" kg", 18f, secondary = true, parent = big)
        d.weeklyRatePct()?.let { label("${signed(it)}% per week", 14f, bold = true, parent = sc).setTextColor(c(R.color.brand)) }
        val ch = mutableListOf<Pair<String, String>>()
        d.avg7(lastDate.minusDays(7))?.let { ch.add(signed(avgNow - it) to "kg · 7 days") }
        d.avg7(lastDate.minusDays(30))?.let { ch.add(signed(avgNow - it) to "kg · 30 days") }
        if (firstDate != lastDate) ch.add(signed(avgNow - ws.first().kg) to "kg since start")
        if (ch.isNotEmpty()) tiles(sc, ch)
        label("${ws.size} days logged · since ${pretty(firstDate)}", 12f, secondary = true, parent = sc).setPadding(0, dp(8), 0, 0)
        val loss = d.lossPerWeekPct2w()
        if (loss != null && loss > SPEED_LIMIT_PCT) {
            notice("Losing ${fmtKg(loss)}% per week over 2 weeks. That fast increases muscle loss — 0.5–1% per week is a common target.")
        }

        val chartCard = card()
        val chips = LinearLayout(this)
        ranges.forEachIndexed { i, (name, _) ->
            val v = chip(name) { chartRange = i; render() }
            styleChip(v, i == chartRange)
            chips.addView(v)
        }
        chartCard.addView(chips)
        val days = ranges[chartRange].second
        val from = if (days == 0) null else lastDate.minusDays(days - 1L)
        val shown = ws.filter { from == null || !LocalDate.parse(it.date).isBefore(from) }
        val chart = WeightChart(this)
        chart.points = shown.map { LocalDate.parse(it.date) to it.kg }
        chart.averages = shown.map { val dt = LocalDate.parse(it.date); dt to (d.avg7(dt) ?: it.kg) }
        chartCard.addView(chart, LinearLayout.LayoutParams(MATCH, dp(240)).apply { topMargin = dp(8) })
        label("Dots: daily · Line: 7-day average", 11f, secondary = true, parent = chartCard)

        renderMilestones()

        val hc = card()
        label("History", 17f, bold = true, parent = hc)
        hc.addView(button("Add a past day", primary = false) { pickPastDay() }, full())
        for (w in ws.reversed()) {
            val dt = LocalDate.parse(w.date)
            val avg = d.avg7(dt)
            listRow(hc, pretty(dt), "${fmtKg(w.kg)} kg", avg?.let { "avg ${fmtKg(it)}" }) { editWeight(w.date) }
        }
        renderWaist()
        renderPhotos()
    }

    private fun saveWeight(date: String, kg: Double) {
        d.setWeight(date, kg)
        store.save()
        render()
    }

    /** Shows the celebration once for whole kg the 7-day average has newly reached; remembers it. */
    private fun checkMilestones() {
        val fresh = d.crossedMilestones().filter { it !in d.milestonesShown }
        if (fresh.isEmpty()) return
        d.milestonesShown.addAll(fresh)
        store.save()
        val start = d.startWeight() ?: return
        val lost = start - (d.currentAvg() ?: return)
        alert("Milestone! 🎉", "Your 7-day average is below ${fresh.min()} kg.\n\n" +
            "Total lost so far: ${fmtKg(lost)} kg since ${fmtKg(start)} kg. Small gains, repeated.")
    }

    private fun renderMilestones() {
        val start = d.startWeight() ?: return
        val avg = d.currentAvg() ?: return
        val reached = d.crossedMilestones()
        val cd = card()
        label("Milestones", 17f, bold = true, parent = cd)
        val next = (reached.minOrNull() ?: Math.ceil(start).toInt()) - 1
        label("Next: $next kg · ${fmtKg(maxOf(avg - next, 0.0))} kg to go", 14f, parent = cd)
        if (reached.isNotEmpty()) label("Reached: " + reached.joinToString(", ") { "$it" } + " kg", 14f, parent = cd)
        label("Each whole kg below your starting weight (${fmtKg(start)} kg), by 7-day average.", 11f, secondary = true, parent = cd)
    }

    private fun renderWaist() {
        val cd = card()
        label("Waist (cm)", 17f, bold = true, parent = cd)
        val r = row(cd)
        val input = numberField(d.waistOn(today)?.let { fmtKg(it.cm) } ?: "", "e.g. 104.5", decimal = true)
        input.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        r.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        r.addView(button("Save") {
            val cm = parseNum(input.text.toString())
            if (cm == null || cm < 40 || cm > 250) toast("Enter a waist between 40 and 250 cm")
            else { d.setWaist(today, cm); store.save(); hideKeyboard(); render(); toast("Saved ${fmtKg(cm)} cm") }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        label("At the navel, relaxed. Once a week.", 12f, secondary = true, parent = cd)
            .setPadding(0, dp(6), 0, 0)
        val ws = d.waists
        ws.lastOrNull()?.let { lastW ->
            val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(lastW.date), LocalDate.now())
            if (days >= 7) label("It's been $days days since your last waist measurement — a good day for one.", 14f, parent = cd)
                .apply { setTextColor(c(R.color.brand)); setPadding(0, dp(6), 0, 0) }
        }
        if (ws.size >= 2) {
            val diff = ws.last().cm - ws.first().cm
            label("Since start (${pretty(LocalDate.parse(ws.first().date))}): ${signed(diff)} cm", 14f, parent = cd).setPadding(0, dp(6), 0, 0)
        }
        if (ws.isNotEmpty()) {
            val chart = WeightChart(this)
            chart.points = ws.map { LocalDate.parse(it.date) to it.cm }
            chart.averages = chart.points
            cd.addView(chart, LinearLayout.LayoutParams(MATCH, dp(180)).apply { topMargin = dp(8) })
        }
        for (w in ws.reversed()) {
            listRow(cd, pretty(LocalDate.parse(w.date)), "${fmtKg(w.cm)} cm", null) { editWaist(w) }
        }
    }

    private fun editWaist(w: WaistEntry) {
        val et = numberField(fmtKg(w.cm), "cm", decimal = true)
        MaterialAlertDialogBuilder(this)
            .setTitle(pretty(LocalDate.parse(w.date)))
            .setView(padded(et))
            .setPositiveButton("Save") { _, _ ->
                val cm = parseNum(et.text.toString())
                if (cm == null || cm < 40 || cm > 250) toast("Enter a waist between 40 and 250 cm")
                else { d.setWaist(w.date, cm); store.save(); render() }
            }
            .setNeutralButton("Delete") { _, _ -> d.waists.remove(w); store.save(); render() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- Progress photos (private, never exported) ----------------

    private fun photoDir(): File = File(filesDir, "photos").apply { mkdirs() }

    private fun photos(): List<File> =
        photoDir().listFiles()?.filter { it.name.endsWith(".jpg") }?.sortedBy { it.name } ?: emptyList()

    private fun photoDate(f: File): LocalDate = try { LocalDate.parse(f.name.take(10)) } catch (e: Exception) { LocalDate.now() }

    private fun renderPhotos() {
        val cd = card()
        label("Progress photos", 17f, bold = true, parent = cd)
        label("Optional, once a month: same light, same pose. Photos stay on this device only and are never in backups or CSV.",
            12f, secondary = true, parent = cd)
        cd.addView(button("Add photo from gallery", primary = false) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            startActivityForResult(i, REQ_PHOTO)
        }, full())
        val list = photos()
        if (list.isEmpty()) return
        val cols = if (resources.configuration.screenWidthDp > 760) 4 else 3
        var r: LinearLayout? = null
        list.forEachIndexed { i, f ->
            if (i % cols == 0) r = row(cd).apply { gravity = Gravity.TOP; setPadding(0, dp(8), 0, 0) }
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(3), 0, dp(3), 0) }
            val iv = object : ImageView(this) {
                override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
            }
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setBackgroundColor(c(R.color.bg))
            cell.addView(iv, LinearLayout.LayoutParams(MATCH, WRAP))
            label(photoDate(f).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)), 11f, secondary = true, parent = cell)
                .gravity = Gravity.CENTER
            cell.setOnClickListener { viewPhoto(f) }
            r!!.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
            val cached = thumbs[f.name]
            if (cached != null) iv.setImageBitmap(cached)
            else worker.execute {
                val b = loadBitmap(f, 360) ?: return@execute
                runOnUiThread { thumbs[f.name] = b; iv.setImageBitmap(b) }
            }
        }
        // Keep the last row's cells the same width as the others.
        repeat((cols - list.size % cols) % cols) { r!!.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
    }

    /** Decodes a photo at about `px` pixels on its short side, turned upright using its EXIF data. */
    private fun loadBitmap(f: File, px: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= px) sample *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        val deg = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (b == null || deg == 0f) b
        else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
    } catch (e: Exception) { null }

    private fun viewPhoto(f: File) {
        val iv = ImageView(this)
        iv.adjustViewBounds = true
        iv.setImageBitmap(loadBitmap(f, 1400))
        MaterialAlertDialogBuilder(this)
            .setTitle(pretty(photoDate(f)))
            .setView(iv)
            .setPositiveButton("Close", null)
            .setNeutralButton("Delete") { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Delete this photo?")
                    .setMessage("It's only stored in Compound, so it can't be brought back.")
                    .setPositiveButton("Delete") { _, _ -> f.delete(); thumbs.remove(f.name); render() }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .show()
    }

    private fun addPhoto(uri: Uri) {
        toast("Adding photo…")
        worker.execute {
            val ok = try {
                val out = File(photoDir(), "${today}_${nowMs()}.jpg")
                contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(out.path, o)
                if (o.outWidth <= 0) { out.delete(); false } else true
            } catch (e: Exception) { false }
            runOnUiThread { if (ok) render() else alert("Couldn't add photo", "This file couldn't be read as an image.") }
        }
    }

    // ---------------- Progress ----------------

    private fun renderProgress() {
        header("Progress")
        renderCurve(mini = false)
        val rv = card()
        val rh = row(rv)
        label("Weekly review", 17f, bold = true, parent = rh).layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        rh.addView(small("Last week ›") { showReview(lastFinishedWeek()) })
        label("Workouts, cardio, PBs, weight and volume of your last full week.", 13f, secondary = true, parent = rv)
        renderRecentWorkouts()

        val names = d.loggedExercises()
        val oc = card()
        label("Strength", 17f, bold = true, parent = oc)
        if (names.isEmpty()) {
            label("Tick a few sets with kg and reps to see your strength trend.", 14f, parent = oc)
        } else {
            val sel = progressExercise?.let { p -> names.firstOrNull { it.equals(p, ignoreCase = true) } } ?: names[0]
            progressExercise = sel
            val chips = LinearLayout(this)
            val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
            oc.addView(hs, full(8))
            names.forEach { n ->
                val v = chip(n) { progressExercise = n; render() }
                styleChip(v, n == sel)
                chips.addView(v)
            }

            val hist = d.oneRmPerSession(sel)
            label("Estimated 1RM", 15f, bold = true, parent = oc).setPadding(0, dp(12), 0, 0)
            val chart = WeightChart(this)
            chart.points = hist
            chart.averages = rolling7(hist)
            oc.addView(chart, LinearLayout.LayoutParams(MATCH, dp(220)).apply { topMargin = dp(4) })
            label("Best set per workout · Line: 7-day average", 11f, secondary = true, parent = oc)
            val allSets = d.sessions.flatMap { it.sets }.filter { it.counts() && it.exerciseName.equals(sel, ignoreCase = true) }
            if (allSets.isNotEmpty()) {
                label("Best est. 1RM ${fmtKg(allSets.maxOf { it.e1rm() })} kg · heaviest ${fmtNum(allSets.maxOf { it.weight!! })} kg",
                    14f, parent = oc).setPadding(0, dp(6), 0, 0)
            }

            label("Volume per workout", 15f, bold = true, parent = oc).setPadding(0, dp(16), 0, 0)
            val vc = WeightChart(this)
            vc.bars = d.volumePerSession(sel)
            vc.yFmt = { v -> if (v >= 1000) fmtNum(Math.round(v / 100.0) / 10.0) + "k" else fmtNum(Math.round(v).toDouble()) }
            oc.addView(vc, LinearLayout.LayoutParams(MATCH, dp(180)).apply { topMargin = dp(4) })
            label("kg × reps of ticked sets of $sel", 11f, secondary = true, parent = oc)
        }

        val cc = card()
        label("Cardio minutes", 17f, bold = true, parent = cc)
        val perDay = d.cardioMinutesPerDay()
        val cchart = WeightChart(this)
        cchart.bars = perDay
        cchart.averages = cardioAvg7(perDay)
        cchart.yFmt = { fmtNum(Math.round(it).toDouble()) }
        cchart.emptyText = "Log cardio to see minutes here"
        cc.addView(cchart, LinearLayout.LayoutParams(MATCH, dp(180)).apply { topMargin = dp(8) })
        label("Minutes per day · Line: 7-day average", 11f, secondary = true, parent = cc)
        val entries = d.cardio.map { it.date to it.text() } + d.cardioWithoutDetails().map { it to "Cardio · no details" }
        if (entries.isNotEmpty()) {
            label("Recent", 15f, bold = true, parent = cc).setPadding(0, dp(12), 0, 0)
            entries.sortedByDescending { it.first }.take(10).forEach { (date, text) ->
                label("${pretty(LocalDate.parse(date))}   $text", 14f, parent = cc).setPadding(0, dp(4), 0, dp(4))
            }
        }
    }

    private fun pickPastDay() {
        val now = LocalDate.now()
        DatePickerDialog(this, { _, y, m, day ->
            val date = LocalDate.of(y, m + 1, day)
            if (date.isAfter(now)) toast("You can't log a future day") else editWeight(date.toString())
        }, now.year, now.monthValue - 1, now.dayOfMonth).show()
    }

    private fun editWeight(date: String) {
        val existing = d.weightOn(date)
        val et = numberField(existing?.let { fmtKg(it.kg) } ?: "", "kg", decimal = true)
        val b = MaterialAlertDialogBuilder(this)
            .setTitle(pretty(LocalDate.parse(date)))
            .setView(padded(et))
            .setPositiveButton("Save") { _, _ ->
                val kg = parseNum(et.text.toString())
                if (kg == null || kg < 20 || kg > 400) toast("Enter a weight between 20 and 400 kg")
                else saveWeight(date, kg)
            }
            .setNegativeButton("Cancel", null)
        if (existing != null) b.setNeutralButton("Delete") { _, _ ->
            d.weights.remove(existing); store.save(); render()
        }
        b.show()
    }

    // ---------------- Program ----------------

    private fun renderProgram() {
        val editing = editingProgramId?.let { id -> d.programs.firstOrNull { it.id == id } }
        if (editing != null) { renderProgramEditor(editing); return }

        header("Plan")

        d.programs.forEachIndexed { i, p ->
            val cd = card()
            val head = row(cd)
            label("${programEmoji(p.name, p)} ${p.name}", 18f, bold = true, parent = head).layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            if (i > 0) head.addView(small("↑") { move(d.programs, i, -1); store.save(); render() })
            if (i < d.programs.size - 1) head.addView(small("↓") { move(d.programs, i, 1); store.save(); render() })
            head.addView(small("Edit") { editingProgramId = p.id; render(); scroll.scrollTo(0, 0) })
            p.exercises.forEach { label("${it.name} — ${it.target()}", 13f, parent = cd).setPadding(0, dp(3), 0, dp(3)) }
        }

        val wc = card()
        label("Weekly plan", 17f, bold = true, parent = wc)
        label("Missed workouts move to the next free day until Sunday.", 12f, secondary = true, parent = wc)
        val tpl = d.template()
        listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday").forEachIndexed { i, name ->
            listRow(wc, name, d.tokenName(tpl[i]), null, accent = true) { pickPlanDay(i, name) }
        }

        val cc = card()
        label("Cardio", 17f, bold = true, parent = cc)
        label("${d.cardioOptions.joinToString(", ")} · 20–30 min, moderate pace", 14f, parent = cc)

        val ac = card()
        ac.addView(button("Add program", primary = false) {
            askText("New program", "", "Name, e.g. Full Body") { name ->
                if (name.isNotBlank()) {
                    val p = Program(newId(), name.trim(), mutableListOf(), nowMs())
                    d.programs.add(p); store.save(); editingProgramId = p.id; render()
                }
            }
        }, full())
        ac.addView(button("Import program (paste JSON)", primary = false) {
            askText("Paste program JSON", "", "{\"name\": …, \"exercises\": […]}", multiLine = true) { text ->
                try {
                    val list = parseProgramsLoose(text)
                    d.programs.addAll(list); store.save(); render()
                    toast("Added ${list.size} program(s)")
                } catch (e: ImportError) {
                    alert("Can't import", e.message ?: "Unknown problem")
                }
            }
        }, full())
        ac.addView(button("Copy all programs as JSON", primary = false) {
            val arr = org.json.JSONArray().apply { d.programs.forEach { put(it.toJson()) } }
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("Compound programs", arr.toString(2)))
            toast("Copied. Paste it to Claude to review or improve.")
        }, full())
    }

    private fun pickPlanDay(i: Int, dayName: String) {
        val tokens = d.programs.map { "p:" + it.id } + listOf("cardio", "rest")
        val names = tokens.map { d.tokenName(it) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(dayName)
            .setItems(names) { _, which ->
                while (d.weekPlan.size < 7) d.weekPlan.add("rest")
                d.weekPlan[i] = tokens[which]
                store.save()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderProgramEditor(p: Program) {
        label("Editing", 13f, secondary = true)
        val head = row(content)
        label("${programEmoji(p.name, p)} ${p.name}", 26f, bold = true, parent = head).layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        head.addView(small("Rename") {
            askText("Rename program", p.name, "Name") { name ->
                if (name.isNotBlank()) { p.name = name.trim(); changed(p) }
            }
        })

        val oc = card()
        label("Emoji", 13f, secondary = true, parent = oc)
        val er = LinearLayout(this)
        oc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(er) }, full(6))
        val auto = programEmoji(p.name, null)
        (listOf("" to "Auto $auto") + listOf("💪", "🦵", "🏋️", "🔥", "⚡", "🏃", "🧘", "🎯", "🍑", "🦾").map { it to it }).forEach { (v, t) ->
            val ch = chip(t) { p.emoji = v; changed(p) }
            styleChip(ch, p.emoji == v)
            er.addView(ch)
        }
        switchRow(oc, "Warm-up and stretching", "Two tick lines with 5-minute timers at the top of each workout", p.warmup) {
            p.warmup = it; p.lastModified = nowMs(); store.save()
        }

        p.exercises.forEachIndexed { i, e ->
            val cd = card()
            val r = row(cd)
            exerciseTitle(r, e.name, e.muscle, 16f)
            if (i > 0) r.addView(small("↑") { move(p.exercises, i, -1); changed(p) })
            if (i < p.exercises.size - 1) r.addView(small("↓") { move(p.exercises, i, 1); changed(p) })
            r.addView(small("✕") {
                MaterialAlertDialogBuilder(this).setTitle("Remove ${e.name}?")
                    .setPositiveButton("Remove") { _, _ -> p.exercises.remove(e); changed(p) }
                    .setNegativeButton("Cancel", null).show()
            })
            label(e.target(), 13f, secondary = true, parent = cd)
            cd.setOnClickListener { exerciseDialog(p, e) }
        }

        val ac = card()
        ac.addView(button("Add exercise", primary = false) { exerciseDialog(p, null) }, full())
        ac.addView(button("Done") { editingProgramId = null; render(); scroll.scrollTo(0, 0) }, full())
        ac.addView(button("Delete program", primary = false) {
            MaterialAlertDialogBuilder(this).setTitle("Delete ${p.name}?")
                .setMessage("Past workouts stay in your history.")
                .setPositiveButton("Delete") { _, _ ->
                    d.programs.remove(p); editingProgramId = null; store.save(); render()
                }
                .setNegativeButton("Cancel", null).show()
        }, full())
    }

    private fun changed(p: Program) {
        p.lastModified = nowMs()
        store.save()
        render()
    }

    private fun <T> move(list: MutableList<T>, i: Int, by: Int) {
        val j = i + by
        if (j < 0 || j >= list.size) return
        val tmp = list[i]; list[i] = list[j]; list[j] = tmp
    }

    private fun exerciseDialog(p: Program, e: Exercise?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0) }
        fun field(title: String, value: String, numeric: Boolean): EditText {
            label(title, 12f, secondary = true, parent = box).setPadding(0, dp(8), 0, 0)
            val et = if (numeric) numberField(value, "", decimal = false) else EditText(this).apply {
                setText(value); isSingleLine = true; setTextColor(c(R.color.text_primary))
            }
            et.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            box.addView(et, full(0))
            return et
        }
        val name = field("Name", e?.name ?: "", false)
        val sets = field("Sets", (e?.sets ?: 3).toString(), true)
        val min = field("Min reps", (e?.repMin ?: 8).toString(), true)
        val max = field("Max reps", (e?.repMax ?: 12).toString(), true)
        val rest = field("Rest (seconds)", (e?.restSec ?: 90).toString(), true)
        val note = field("Note (optional, e.g. per leg)", e?.note ?: "", false)
        // Muscle group for the icon: Auto guesses it from the name.
        label("Muscle group (icon)", 12f, secondary = true, parent = box).setPadding(0, dp(12), 0, dp(4))
        var muscle = e?.muscle ?: ""
        val mr = LinearLayout(this)
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(mr) })
        val mViews = mutableListOf<TextView>()
        val mKeys = listOf("") + MUSCLES.map { it.first }
        fun styleM() = mViews.forEachIndexed { i, v -> styleChip(v, mKeys[i] == muscle) }
        (listOf("Auto") + MUSCLES.map { it.second }).forEachIndexed { i, t ->
            mViews.add(chip(t) { muscle = mKeys[i]; styleM() }.also { mr.addView(it) })
        }
        styleM()
        val sv = ScrollView(this).apply { addView(box) }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (e == null) "Add exercise" else "Edit exercise")
            .setView(sv)
            .setPositiveButton("Save") { _, _ ->
                val n = name.text.toString().trim()
                val s = sets.text.toString().toIntOrNull()
                val lo = min.text.toString().toIntOrNull()
                val hi = max.text.toString().toIntOrNull()
                val r = rest.text.toString().toIntOrNull()
                when {
                    n.isEmpty() -> toast("Name is empty, nothing saved")
                    s == null || s !in 1..20 -> toast("Sets must be 1–20, nothing saved")
                    lo == null || hi == null || lo < 1 || hi < lo || hi > 100 -> toast("Rep range isn't valid, nothing saved")
                    r == null || r !in 0..900 -> toast("Rest must be 0–900 seconds, nothing saved")
                    else -> {
                        val nt = note.text.toString().trim()
                        if (e == null) p.exercises.add(Exercise(newId(), n, s, lo, hi, r, nt, muscle))
                        else { e.name = n; e.sets = s; e.repMin = lo; e.repMax = hi; e.restSec = r; e.note = nt; e.muscle = muscle }
                        changed(p)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- Data ----------------

    private fun renderSettings() {
        subHeader("Settings")

        val tc = card()
        label("Targets", 17f, bold = true, parent = tc)
        listRow(tc, "Weight target", d.weightTarget?.let { "${fmtKg(it)} kg" } ?: "Not set", "For the body journey bar", accent = true) { editWeightTarget() }
        listRow(tc, "Protein target", "${d.proteinTarget} g", "Per day, for the protein ring", accent = true) { editProteinTarget() }

        val rc = card()
        label("Sunday review", 17f, bold = true, parent = rc)
        reminderRow(rc, Reminder.REVIEW)
        label("A nudge on Sundays to look at your week.", 12f, secondary = true, parent = rc)

        val wc = card()
        label("Workout", 17f, bold = true, parent = wc)
        switchRow(wc, "Reflection after a workout", "Two optional questions after Finish, saved as a Gym note", d.reflectionOn) {
            d.reflectionOn = it; store.save()
        }

        val lc = card()
        label("Look", 17f, bold = true, parent = lc)
        switchRow(lc, "Animations", "Also off when the phone's \"Remove animations\" is on", ui.getBoolean("animations", true)) {
            ui.edit().putBoolean("animations", it).apply()
        }

        val cd = card()
        label("Backup", 17f, bold = true, parent = cd)
        label("On this device: ${d.weights.size} weight entries, ${d.sessions.size} workouts, ${d.cardio.size} cardio, " +
            "${d.waists.size} waist, ${d.programs.size} programs, ${d.notes.size} notes.",
            14f, parent = cd)
        cd.addView(button("Save backup file") {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "compound-backup-$today.json")
            startActivityForResult(i, REQ_EXPORT)
        }, full())
        cd.addView(button("Share backup (Quick Share, Claude…)", primary = false) {
            val i = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, store.json())
            try {
                startActivity(Intent.createChooser(i, "Share backup"))
            } catch (e: Exception) {
                toast("Too large to share as text. Use Save backup file instead.")
            }
        }, full())

        cd.addView(button("Export CSV for analysis", primary = false) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_CSV)
        }, full())
        label("CSV files into a folder you pick. Progress photos and note photos stay on this device only: " +
            "they are never in the backup or the CSV files.", 11f, secondary = true, parent = cd)

        val ic = card()
        label("Import", 17f, bold = true, parent = ic)
        label("Checked first; a safety copy is saved before every import.", 12f, secondary = true, parent = ic)
        ic.addView(button("Import backup file") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
            startActivityForResult(i, REQ_IMPORT)
        }, full())
        ic.addView(button("Import pasted text", primary = false) {
            askText("Paste backup JSON", "", "{\"app\": \"Compound\", …}", multiLine = true) { startImport(it) }
        }, full())
        store.latestBackup()?.let { f ->
            ic.addView(button("Undo last import", primary = false) {
                MaterialAlertDialogBuilder(this).setTitle("Undo last import?")
                    .setMessage("Your data goes back to how it was right before the last import.")
                    .setPositiveButton("Undo") { _, _ ->
                        try { store.restore(f); render(); toast("Restored") }
                        catch (e: Exception) { alert("Couldn't restore", e.message ?: "Unknown problem") }
                    }
                    .setNegativeButton("Cancel", null).show()
            }, full())
        }
        label("Backup format: JSON, schemaVersion $SCHEMA_VERSION.", 12f, secondary = true).setPadding(0, dp(12), 0, 0)
    }

    /** Weight target for the journey bar; also opened by tapping the bar. */
    fun editWeightTarget() {
        val et = numberField(d.weightTarget?.let { fmtKg(it) } ?: "", "kg, e.g. 85", decimal = true)
        val b = MaterialAlertDialogBuilder(this)
            .setTitle("Weight target")
            .setView(padded(et))
            .setPositiveButton("Save") { _, _ ->
                val kg = parseNum(et.text.toString())
                if (kg == null || kg < 20 || kg > 400) toast("Enter a weight between 20 and 400 kg")
                else { d.weightTarget = kg; store.save(); render() }
            }
            .setNegativeButton("Cancel", null)
        if (d.weightTarget != null) b.setNeutralButton("Clear") { _, _ -> d.weightTarget = null; store.save(); render() }
        b.show()
    }

    fun editProteinTarget() {
        val et = numberField(d.proteinTarget.toString(), "grams", decimal = false)
        MaterialAlertDialogBuilder(this)
            .setTitle("Protein target (g per day)")
            .setView(padded(et))
            .setPositiveButton("Save") { _, _ ->
                val g = et.text.toString().trim().toIntOrNull()
                if (g == null || g !in 10..500) toast("Enter 10–500 g")
                else { d.proteinTarget = g; store.save(); render() }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun switchRow(parent: ViewGroup, title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) {
        val rw = row(parent)
        rw.setPadding(0, dp(6), 0, dp(6))
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rw.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        label(title, 15f, parent = left)
        if (sub != null) label(sub, 12f, secondary = true, parent = left)
        val sw = MaterialSwitch(this)
        sw.isChecked = on
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        rw.addView(sw)
    }

    private fun reminderRow(parent: ViewGroup, r: Reminder) {
        val rw = row(parent)
        rw.setPadding(0, dp(6), 0, dp(6))
        label(r.title, 15f, parent = rw).layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        val time = String.format(Locale.US, "%02d:%02d", Reminders.hour(this, r), Reminders.minute(this, r))
        rw.addView(small(time) {
            TimePickerDialog(this, { _, h, m -> Reminders.set(this, r, Reminders.isOn(this, r), h, m); render() },
                Reminders.hour(this, r), Reminders.minute(this, r), true).show()
        })
        val sw = MaterialSwitch(this)
        sw.isChecked = Reminders.isOn(this, r)
        sw.setOnCheckedChangeListener { _, on ->
            if (on) askNotificationPermission()
            Reminders.set(this, r, on)
        }
        rw.addView(sw)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_NOTE_CAMERA || requestCode == REQ_NOTE_GALLERY) { notesScreen.onPhotoResult(requestCode, resultCode, data); return }
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        try {
            when (requestCode) {
                REQ_EXPORT -> {
                    val out = contentResolver.openOutputStream(uri) ?: throw Exception("Can't open the file")
                    out.use { it.write(store.json().toByteArray()) }
                    toast("Backup saved")
                }
                REQ_CSV -> {
                    val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                    val folder = DocumentsContract.createDocument(contentResolver, root, DocumentsContract.Document.MIME_TYPE_DIR, "compound-$today")
                        ?: throw Exception("Can't create a folder there")
                    for ((name, text) in store.data.csvFiles()) {
                        val f = DocumentsContract.createDocument(contentResolver, folder, "text/csv", name)
                            ?: throw Exception("Can't create $name")
                        (contentResolver.openOutputStream(f) ?: throw Exception("Can't open $name")).use { it.write(text.toByteArray()) }
                    }
                    alert("CSV saved", "${store.data.csvFiles().size} files saved in the folder compound-$today.")
                }
                REQ_PHOTO -> addPhoto(uri)
                REQ_IMPORT -> {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw Exception("Can't open the file")
                    startImport(text)
                }
            }
        } catch (e: Exception) {
            alert("Something went wrong", e.message ?: "Unknown problem")
        }
    }

    private fun startImport(text: String) {
        val file = try {
            parseData(text)
        } catch (e: ImportError) {
            alert("Can't import", e.message ?: "Unknown problem"); return
        } catch (e: Exception) {
            alert("Can't import", "This file couldn't be read."); return
        }
        // A device with no logs yet (e.g. a fresh tablet install) only has the starting program,
        // so the backup replaces it instead of adding a second copy of every workout.
        if (store.data.sessions.isEmpty() && store.data.weights.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Import this backup?")
                .setMessage("This device has no logs yet, so its data will be replaced by the backup " +
                    "(${file.weights.size} weight entries, ${file.sessions.size} workouts, ${file.programs.size} programs).")
                .setPositiveButton("Import") { _, _ ->
                    try {
                        store.safetyBackup()
                        store.data = file
                        store.data.dedupePrograms()
                        store.save()
                        render()
                        toast("Imported")
                    } catch (e: Exception) {
                        alert("Import failed", e.message ?: "Unknown problem")
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        val plan = merge(store.data, file, null)
        if (plan.added == 0 && plan.changed == 0) {
            alert("Backup is valid", "Everything in this backup is already on this device, so nothing needed to change.")
            return
        }
        var msg = "New entries: ${plan.added}\nDifferent from this device: ${plan.changed}\nAlready the same: ${plan.same}"
        if (plan.firstDate != null) msg += "\nDates in file: ${plan.firstDate} → ${plan.lastDate}"
        MaterialAlertDialogBuilder(this)
            .setTitle("Import this backup?")
            .setMessage(msg)
            .setPositiveButton("Import") { _, _ ->
                if (plan.changed == 0) doImport(file, MergeMode.NEWER) else askConflict(file, plan.changed)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askConflict(file: AppData, count: Int) {
        val options = arrayOf("Keep the newer version (recommended)", "Keep this device's version", "Use the file's version")
        val modes = arrayOf(MergeMode.NEWER, MergeMode.DEVICE, MergeMode.FILE)
        MaterialAlertDialogBuilder(this)
            .setTitle("$count entries differ. Which should win?")
            .setItems(options) { _, which -> doImport(file, modes[which]) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun doImport(file: AppData, mode: MergeMode) {
        try {
            store.safetyBackup()
            val plan = merge(store.data, file, mode)
            store.data.dedupePrograms()
            store.save()
            render()
            toast("Imported (${plan.added} new, ${plan.changed} compared)")
        } catch (e: Exception) {
            alert("Import failed", "${e.message}\n\nUse \"Undo last import\" if anything looks wrong.")
        }
    }

    // ---------------- Small view helpers ----------------

    fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    fun c(id: Int): Int = getColor(id)

    fun label(
        s: String, size: Float = 15f, bold: Boolean = false, secondary: Boolean = false,
        parent: ViewGroup = content
    ): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(c(if (secondary) R.color.text_secondary else R.color.text_primary))
        if (bold) t.typeface = if (size >= 17f) Fonts.manrope(this, if (size >= 24f) 800 else 700)
            else Typeface.create("sans-serif-medium", Typeface.NORMAL)
        if (size >= 24f) t.letterSpacing = -0.01f
        parent.addView(t)
        return t
    }

    /** Big screen title with an optional subtitle. */
    fun header(title: String, subtitle: String? = null) {
        if (subtitle != null) label(subtitle, 14f, secondary = true).setPadding(dp(4), dp(4), 0, 0)
        val r = row(content)
        label(title, 32f, bold = true, parent = r).apply {
            setPadding(dp(4), 0, 0, dp(4))
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        }
        r.addView(topIcon("📝", d.notes.any { it.developer && it.open }, "Notes") { openNotes() })
        r.addView(topIcon("⚙️", false, "Settings") { openSettings() })
    }

    /** Title of a screen opened from the top icons, with a way back. */
    fun subHeader(title: String, back: String = "‹ Back", onBack: () -> Unit = { go(returnTab) }) {
        content.addView(small(back) { onBack() })
        label(title, 32f, bold = true).setPadding(dp(4), 0, 0, dp(4))
    }

    /** Small caps line above a card's main text. */
    fun overline(text: String, parent: ViewGroup, tonal: Boolean = true): TextView {
        val t = label(text, 11f, bold = true, parent = parent)
        t.letterSpacing = 0.08f
        t.setTextColor(c(if (tonal && parent != content) R.color.brand else R.color.text_secondary))
        return t
    }

    /** Rounded card; `tonal` = tinted with the brand color, for the most important card on a screen. */
    fun card(tonal: Boolean = false, parent: ViewGroup = content): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(20), dp(18), dp(20), dp(18))
        l.background = GradientDrawable().apply {
            setColor(c(if (tonal) R.color.brand_container else R.color.surface))
            cornerRadius = dp(24).toFloat()
        }
        parent.addView(l, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        return l
    }

    /** A row of small stat tiles: big value + caption. */
    fun tiles(parent: ViewGroup, items: List<Pair<String, String>>): List<TextView> {
        val values = mutableListOf<TextView>()
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        parent.addView(r, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        items.forEachIndexed { i, (value, caption) ->
            val tl = LinearLayout(this)
            tl.orientation = LinearLayout.VERTICAL
            tl.setPadding(dp(12), dp(10), dp(12), dp(10))
            tl.background = GradientDrawable().apply { setColor(c(R.color.field)); cornerRadius = dp(16).toFloat() }
            values.add(label(value, 20f, bold = true, parent = tl).apply { maxLines = 1 })
            label(caption, 12f, secondary = true, parent = tl).maxLines = 1
            r.addView(tl, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        return values
    }

    private val shownNumbers = HashMap<String, Double>()

    /** Rolling numbers: counts from the last value shown under `key` (or `from`) to `value`. */
    fun roll(tv: TextView, key: String?, value: Double, from: Double? = null, fmt: (Double) -> String) {
        val start = from ?: key?.let { shownNumbers[it] }
        key?.let { shownNumbers[it] = value }
        if (start == null || start == value || !animOn()) { tv.text = fmt(value); return }
        tv.text = fmt(start)
        android.animation.ValueAnimator.ofFloat(start.toFloat(), value.toFloat()).apply {
            duration = 800
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { tv.text = fmt((it.animatedValue as Float).toDouble()) }
            start()
        }
    }

    /** True the first time a value is shown or when it changed since (for one-off animations). */
    fun changed(key: String, value: Double): Boolean {
        val old = shownNumbers[key]
        shownNumbers[key] = value
        return old != null && old != value
    }

    /** A tappable list row: title on the left, value on the right, optional small line under the title. */
    fun listRow(parent: ViewGroup, title: String, value: String, sub: String?, accent: Boolean = false, onClick: () -> Unit) {
        val r = row(parent)
        r.setPadding(0, dp(10), 0, dp(10))
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        r.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        label(title, 15f, parent = left)
        if (sub != null) label(sub, 12f, secondary = true, parent = left)
        if (value.isNotEmpty()) label(value, 15f, bold = true, parent = r).setTextColor(c(if (accent) R.color.brand else R.color.text_primary))
        r.setOnClickListener { onClick() }
        parent.addView(View(this).apply { setBackgroundColor(c(R.color.outline)) }, LinearLayout.LayoutParams(MATCH, 1))
    }

    fun row(parent: ViewGroup): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        parent.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
        return r
    }

    fun full(top: Int = 8) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

    /** Material 3 button: filled (primary) or tonal (secondary). */
    fun button(s: String, primary: Boolean = true, onClick: () -> Unit): Button {
        val b = MaterialButton(this)
        b.text = s
        b.isAllCaps = false
        b.textSize = 15f
        b.minHeight = dp(52)
        b.cornerRadius = dp(26)
        b.insetTop = 0
        b.insetBottom = 0
        if (!primary) {
            b.backgroundTintList = ColorStateList.valueOf(c(R.color.field))
            b.setTextColor(c(R.color.brand))
        }
        b.setOnClickListener { onClick() }
        return b
    }

    fun small(s: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = 15f
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.setTextColor(c(R.color.brand))
        t.setPadding(dp(12), dp(10), dp(8), dp(10))
        t.setOnClickListener { onClick() }
        return t
    }

    fun chip(s: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = 14f
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.setPadding(dp(16), dp(9), dp(16), dp(9))
        t.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) }
        t.setOnClickListener { onClick() }
        return t
    }

    fun styleChip(t: TextView, selected: Boolean) {
        t.setTextColor(c(if (selected) R.color.on_brand else R.color.text_primary))
        t.background = GradientDrawable().apply {
            setColor(c(if (selected) R.color.brand else R.color.field))
            cornerRadius = dp(12).toFloat()
        }
    }

    fun numberField(value: String, hint: String, decimal: Boolean): EditText {
        val et = EditText(this)
        et.setText(value)
        et.hint = hint
        et.isSingleLine = true
        et.gravity = Gravity.CENTER
        et.textSize = 17f
        et.setTextColor(c(R.color.text_primary))
        et.setHintTextColor(c(R.color.text_secondary))
        et.background = GradientDrawable().apply { setColor(c(R.color.field)); cornerRadius = dp(12).toFloat() }
        et.setPadding(dp(12), dp(10), dp(12), dp(10))
        et.inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        else InputType.TYPE_CLASS_NUMBER
        return et
    }

    fun EditText.afterChange(f: (String) -> Unit) {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = f(s?.toString() ?: "")
        })
    }

    fun padded(v: View): View {
        val f = FrameLayout(this)
        f.setPadding(dp(24), dp(12), dp(24), 0)
        f.addView(v)
        return f
    }

    fun askText(title: String, initial: String, hint: String, multiLine: Boolean = false, onOk: (String) -> Unit) {
        val et = EditText(this)
        et.setText(initial)
        et.hint = hint
        et.setTextColor(c(R.color.text_primary))
        if (multiLine) {
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            et.minLines = 4
            et.maxLines = 10
            et.gravity = Gravity.TOP or Gravity.START
        } else {
            et.isSingleLine = true
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(padded(et))
            .setPositiveButton("OK") { _, _ -> onOk(et.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun alert(title: String, msg: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    fun hideKeyboard() {
        val v = currentFocus ?: return
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    fun pretty(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH))

    fun signed(v: Double): String = String.format(Locale.US, "%+.1f", v).replace("-", "−")
}

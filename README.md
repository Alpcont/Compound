# Compound

A personal Android gym tracker built around one idea: small gains, repeated, add up. It holds my
4-day upper/lower program, lets me tick off each set during a workout (weight and reps are filled in
from last time), logs my body weight once a day with a 7-day moving average chart, and exports or
imports everything as one JSON file for backups, moving data to my tablet, or sending to Claude for analysis.

**Download the newest version:** https://github.com/Alpcont/compound/releases/latest/download/Compound.apk

## Phone setup
- Open the link above on the phone, download `Compound.apk`, and allow "Install unknown apps" for your browser or Files app when asked.
- New versions install over the old one; your data is kept.
- Reminders and the rest / warm-up timers need notifications: allow them when asked. On Samsung, if they don't arrive, open Habits → Reminders → Open app info → Battery → **Unrestricted**.
- Make a backup now and then: ⚙️ (top right) → **Save backup file**. Data lives only on the device. Progress photos and note photos are never in the backup.
- To see your data on the tablet: Save backup file (or Share → Quick Share) on the phone, then ⚙️ → **Import** on the tablet.
- **Widget:** long-press an empty spot on the home screen → Widgets → Compound → drag it onto the screen. Hold it and drag the corners to resize. It shows today's plan, your 🔥 streak and the protein ring, follows light/dark mode, and opens Compound on Today when tapped.

## What's new in 0.6.0
- **Settings** (⚙️ top right of every main screen): backup, share, import (preview, conflict choice, safety copy, undo), CSV export, weight target, protein target, Sunday review reminder, post-workout reflection on/off, Animations on/off (also off when the phone's "Remove animations" is on).
- **Notes** (📝 top right, with a dot when developer notes are open): Productivity / Gym / Developer, search over all notes, + New note. Text, checklists, bullets (● button, or "- " / "* "; Enter continues), photos from camera or gallery (shrunk to about 200 KB, kept on the device only), pin to a day (shows on Today that day; past pins go to Hidden by themselves). Folders in every list (hold a folder to rename/delete; hold a note → Move to folder / Take out of folder / Hide). Gym notes can be linked to an exercise and then show as a card at the top of it in every workout. Developer notes have type (Bug / Idea / Change), status (Open / Done), filter chips and **Copy for Claude** (copies one prompt with the version and data line; also Share). **What's new** lists every version and the notes solved in it, and opens once after each update. Old developer notes became Developer → Idea → Open.
- **Workout:** a progress bar that stays at the top ("12 / 20 sets", warms from green to amber) with the session timer (starts at the first tick, saved with the workout). Ticks bounce and buzz; a PB set gets 🏆 and a little confetti. **Warm-up** and **Stretching** tick lines with a ▶ 5:00 timer (notification at the end); on per program (switch in the program editor), not counted as sets. **Finish** opens a full-screen celebration (duration, kg lifted, sets, PBs old → new, streak, badges), then an optional two-question reflection saved as a Gym note.
- **Looks:** Manrope font for titles and numbers, emojis (💪 upper, 🦵 lower, 🏃 cardio, 😴 rest, 🔥 streaks, 🏆 PBs; each program's emoji can be changed), muscle-group icons next to exercises (guessed from the name, changeable in the exercise editor), rolling numbers and a gentle fade between tabs.
- **Body journey bar** (Body and Today): start → target with the 7-day average sliding along, a dot for every whole kg, "x kg to go · y% of the way". Tap it to set the target.
- **Compound curve** (Progress and Today): total weekly volume of full weeks as a smooth area chart, "+X% vs your first week".
- **Habits:** Atomic Habits card (15 lines in my own words plus your own, ← → or swipe, a new line each day), **badges** shelf (first workout, first PB, 10/25/50/100 workouts, 4 weeks never missing twice, every whole kg lost, 7 and 30 weigh-ins in a row, protein target 7 days in a row) with a full-screen moment when one is earned.
- **Sunday review:** a "Your week" card on Sundays (and Progress → Weekly review any day): workouts vs plan, cardio minutes, PBs, weight change, volume vs last week, streak, badges, plateaus. Optional Sunday reminder (20:00).
- **Plateau spotter:** a calm hint when an exercise's best estimated 1RM hasn't gone up in its last 3 sessions, with ideas; dismiss per exercise.
- **Protein counter** on Today: a ring toward your target with +20 g, +30 g, + g and Undo. Reaching the target ticks any habit with "protein" in its name.
- **Widget** for the home screen (see Phone setup).
- **Workout history** on Progress (duration, ✓ Warm-up ✓ Stretching, 🏆 PBs). CSV export adds sessions.csv (duration, warm-up) and protein.csv.
- Backups: everything new (notes, folders, badges, protein, timer, warm-up ticks, targets, your own lines) is in the JSON backup; older backups still import.

## Earlier versions (0.1–0.5)
- **Look (0.5):** Material 3 design with a bottom bar (Today, Habits, Body, Progress, Plan), big screen titles, stat tiles and less text. Light and dark mode.
- **Home:** calendar (week strip, or month view) showing each day's plan and status: done (70%+ of sets), partial, missed, rest. Today's workout comes from the weekly plan; missed workouts shift forward, filling rest days first. Tap a day to make it a rest day or **swap it with another day** this week (today or later, nothing logged yet; undo any time). Weekly counter (gym and cardio), "never miss twice" and 4-days-in-a-row warnings, consistency % and a weekly history chart.
- **Workout:** one row per set with kg, reps and a tick box (filled in from last time). A **PB** mark appears on a ticked set that beats your best estimated 1RM or heaviest weight for that exercise; Finish lists the new PBs (old → new).
- **Habits (Phase 4):** your identity line ("I'm someone who never misses twice"), streaks (planned training days not missed, weigh-ins, all checkboxes ticked), daily checkboxes (protein, steps, water, sleep — editable; also on Home), the 4 laws of Atomic Habits applied to this plan, and reminder settings.
- **Reminders (Phase 4):** morning weigh-in, workout/cardio day, daily checkboxes, and a nudge after 3 planned days missed in a row. Each can be turned on/off and timed, and only arrives if still needed.
- **Workout extras (Phase 4):** a note per exercise and per workout, shown next time; a "+2.5 kg" hint (with Apply) when last time every set hit the top of the rep range; a rest timer that starts when you tick a set (bar at the top with −15s / +15s / Skip, plus a vibrating notification when rest is over, even with the screen off).
- **Weight:** daily log, 7-day average, change vs 7 and 30 days ago and since the start, **weekly rate** (% of body weight), chart with 1W / 1M / 3M / 6M / 1Y / All, editable history. A celebration once for each whole kg the 7-day average drops below your starting weight. A calm warning if you lose more than 1% of body weight per week over 2 weeks.
- **Waist and photos:** weekly waist log (cm) with chart and a reminder after 7 days; optional progress photos in a grid, stored only inside the app and never exported.
- **Progress:** pick an exercise to see estimated 1RM per workout (kg × (1 + reps ÷ 30)) with a 7-day average line, and volume per workout. Cardio minutes per day with a 7-day average line.
- **Cardio:** log type (treadmill, bike, elliptical), minutes, effort (RPE 1–10) and optional distance from Home or the calendar.
- **Program:** weekly plan (which workout, cardio or rest on each weekday), edit programs and exercises, reorder them, paste a program as JSON, copy all programs as JSON.
- **Data (now in ⚙️ Settings):** save/share a full JSON backup, import a file or pasted text (checked first, preview, choose which version wins on conflicts, automatic safety copy, undo last import). Programs with the same name on both devices are treated as one, so imports don't duplicate them. **Export CSV for analysis:** weights.csv, sets.csv, cardio.csv and waist.csv into a folder you pick. (Developer notes moved to 📝 Notes in 0.6.)

## Ideas for later
- Phase 5: tablet dashboard layout, then sync between phone and tablet (notes and note photos included).
- A second widget size with the week strip.
- Badges for cardio minutes and for PB streaks.
- Let the plateau spotter suggest a specific next weight.
- Share the CSV files straight from the share sheet (needs a small file-sharing component).
- Choose a photo's date by hand (now it's the day you add it).

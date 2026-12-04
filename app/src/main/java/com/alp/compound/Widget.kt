package com.alp.compound

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import java.time.LocalDate

/**
 * 0.6: home-screen widget (resizable, light and dark): today's plan with its emoji (or 😴 Rest),
 * the 🔥 streak and the protein ring. Tapping it opens Compound on Today.
 */
class CompoundWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) mgr.updateAppWidget(id, views(ctx))
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: android.os.Bundle?) {
        mgr.updateAppWidget(id, views(ctx))
    }

    companion object {
        private val handler = Handler(Looper.getMainLooper())

        /** Redraws all Compound widgets, at most once every second or so (saves come in bursts). */
        fun refresh(ctx: Context) {
            val app = ctx.applicationContext
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                try {
                    val mgr = AppWidgetManager.getInstance(app)
                    val ids = mgr.getAppWidgetIds(ComponentName(app, CompoundWidget::class.java))
                    if (ids.isNotEmpty()) for (id in ids) mgr.updateAppWidget(id, views(app))
                } catch (e: Exception) {}
            }, 1200)
        }

        private fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            try {
                val d = peekData(ctx) ?: defaultData()
                val today = LocalDate.now()
                val ds = today.toString()
                val di = d.dayInfo(today, today)
                val plan = when (di.kind) {
                    DayKind.WORKOUT -> programEmoji(di.label, d.programs.firstOrNull { it.id == di.programId }) + " " + di.label
                    DayKind.CARDIO -> "🏃 Cardio"
                    else -> "😴 Rest"
                } + if (di.status == DayStatus.DONE || di.status == DayStatus.PARTIAL) "  ✓" else ""
                v.setTextViewText(R.id.w_plan, plan)
                val streak = d.planStreak(today)
                v.setTextViewText(R.id.w_streak, "🔥 $streak training day${if (streak == 1) "" else "s"}")
                v.setImageViewBitmap(R.id.w_ring, ring(ctx, d.proteinOn(ds), d.proteinTarget))
            } catch (e: Exception) {
                v.setTextViewText(R.id.w_plan, "Compound")
            }
            val open = Intent(ctx, MainActivity::class.java).putExtra("tab", 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 20, open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return v
        }

        /** The protein ring as a picture (widgets can't draw by themselves). */
        private fun ring(ctx: Context, grams: Int, target: Int): Bitmap {
            val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val size = 220
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val brand = if (night) 0xFF7FD6A6.toInt() else 0xFF2E7D5B.toInt()
            val frac = if (target <= 0) 0f else grams.toFloat() / target
            drawRing(c, size / 2f, size / 2f, size / 2f - 20f, 22f, frac,
                if (night) 0xFF242B27.toInt() else 0xFFE1E9E3.toInt(),
                if (frac >= 1f) mixColor(brand, 0xFFF2B33D.toInt(), 0.5f) else brand,
                "$grams", if (night) 0xFFE2E8E4.toInt() else 0xFF191F1C.toInt(), 54f,
                "of $target g", if (night) 0xFF9BA6A0.toInt() else 0xFF5E6863.toInt())
            return b
        }
    }
}

package com.andrex.expensetracker

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

class MoxieWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MoxieWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch {
                updateWidgets(context, manager, ids)
            }
        }

        private fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val db = ExpenseDatabase.getInstance(context)
            val balance = db.ledgerMetaDao().getMetaBlocking()?.totalBalance ?: 0.0
            val todayKey = toDateKey(System.currentTimeMillis())
            val todaySpent = db.expenseDao().getAllBlocking()
                .filter { !it.isIncome && toDateKey(it.timestamp) == todayKey }
                .sumOf { it.amount }

            val balText = when {
                balance > 0.005 -> String.format(Locale.US, "₱%,.2f", balance)
                balance < -0.005 -> String.format(Locale.US, "-₱%,.2f", -balance)
                else -> "₱0.00"
            }
            val balColor = if (balance < -0.005) Color.parseColor("#EF4444") else Color.parseColor("#22C55E")
            val spentText = String.format(Locale.US, "Today: -₱%,.2f", todaySpent)

            val launchFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val openAppIntent = PendingIntent.getActivity(
                context, 10, Intent(context, MainActivity::class.java).apply { flags = launchFlags },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val addExpenseIntent = PendingIntent.getActivity(
                context, 11, Intent(context, MainActivity::class.java).apply { action = ACTION_ADD_EXPENSE; flags = launchFlags },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val addCashIntent = PendingIntent.getActivity(
                context, 12, Intent(context, MainActivity::class.java).apply { action = ACTION_ADD_CASH; flags = launchFlags },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_moxie_ledger).apply {
                    setTextViewText(R.id.widget_balance, balText)
                    setTextColor(R.id.widget_balance, balColor)
                    setTextViewText(R.id.widget_today_spent, spentText)
                    setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                    setOnClickPendingIntent(R.id.widget_btn_expense, addExpenseIntent)
                    setOnClickPendingIntent(R.id.widget_btn_cash, addCashIntent)
                }
                manager.updateAppWidget(id, views)
            }
        }
    }
}

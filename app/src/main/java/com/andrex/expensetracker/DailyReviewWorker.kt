package com.andrex.expensetracker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

class DailyReviewWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val db = ExpenseDatabase.getInstance(applicationContext)
        val meta = LedgerMaintenance.initializeAndProcessDue(applicationContext, prefs, db)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return Result.success()
        }

        val expenses = db.expenseDao().getAllBlocking().map { it.toExpenseLog() }
        val balance = meta.totalBalance
        val todayKey = toDateKey(System.currentTimeMillis())
        val todayLogs = expenses.filter { toDateKey(it.timestamp) == todayKey }
        val todaySpent = todayLogs.filter { !it.isIncome }.sumOf { it.amount }
        val todayAdded = todayLogs.filter { it.isIncome }.sumOf { it.amount }

        val balanceText = if (balance < -0.005) {
            String.format(Locale.US, "-₱%,.2f", -balance)
        } else {
            String.format(Locale.US, "₱%,.2f", balance)
        }
        val message = String.format(
            Locale.US,
            "Spent today: -₱%,.2f | Added: +₱%,.2f | Balance: %s",
            todaySpent, todayAdded, balanceText
        )

        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "daily_10pm_review"
        manager.createNotificationChannel(
            NotificationChannel(channelId, "10 PM Expense Review", NotificationManager.IMPORTANCE_DEFAULT)
        )

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_stat_ledger)
            .setContentTitle("10:00 PM Daily Money Review")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching { manager.notify(1001, notification) }
        return Result.success()
    }

    companion object {
        fun schedule10PMReview(context: Context) {
            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 22)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            val initialDelay = target.timeInMillis - now.timeInMillis
            val workRequest = PeriodicWorkRequestBuilder<DailyReviewWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "Daily10PMReview",
                ExistingPeriodicWorkPolicy.KEEP,
                workRequest
            )
        }
    }
}

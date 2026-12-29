package com.example.cryptorubterminal

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MarketWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val periodic = PeriodicWorkRequestBuilder<MarketUpdateWorker>(30, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "crypto-rub-refresh", ExistingPeriodicWorkPolicy.UPDATE, periodic
        )

        val once = OneTimeWorkRequestBuilder<MarketUpdateWorker>()
            .setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueue(once)

        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.market_widget)
            views.setTextViewText(R.id.status, "ПОДКЛЮЧЕНИЕ")
            manager.updateAppWidget(id, views)
        }
    }

    override fun onEnabled(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        onUpdate(context, manager, manager.getAppWidgetIds(
            android.content.ComponentName(context, MarketWidgetProvider::class.java)
        ))
    }
}

package com.example.cryptorubterminal

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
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
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.market_widget)
            views.setTextViewText(R.id.status, "CRYPTO RUB TERMINAL · ONLINE")
            views.setTextViewText(R.id.updated, "Загружаем котировки и графики…")
            manager.updateAppWidget(id, views)
        }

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
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueue(once)
    }

    override fun onEnabled(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, MarketWidgetProvider::class.java)
        onUpdate(context, manager, manager.getAppWidgetIds(component))
    }
}

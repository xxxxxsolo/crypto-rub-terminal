package com.example.cryptorubterminal

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MarketWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MarketWidgetProvider::class.java))
            ids.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.market_widget)
                views.setTextViewText(R.id.status, "ОБНОВЛЯЕМ ДАННЫЕ…")
                views.setTextViewText(R.id.updated, "Запрошено вручную")
                attachRefreshClick(context, views)
                manager.updateAppWidget(id, views)
            }
            enqueueOneTime(context)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.market_widget)
            views.setTextViewText(R.id.status, "ПОДКЛЮЧЕНИЕ К РЫНКУ…")
            views.setTextViewText(R.id.updated, "Загружаем котировки и графики")
            attachRefreshClick(context, views)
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
        enqueueOneTime(context)
    }

    override fun onEnabled(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, MarketWidgetProvider::class.java)
        onUpdate(context, manager, manager.getAppWidgetIds(component))
    }

    private fun enqueueOneTime(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val once = OneTimeWorkRequestBuilder<MarketUpdateWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueue(once)
    }

    companion object {
        const val ACTION_REFRESH = "com.example.cryptorubterminal.ACTION_REFRESH"

        fun attachRefreshClick(context: Context, views: RemoteViews) {
            val intent = Intent(context, MarketWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val pending = PendingIntent.getBroadcast(
                context, 7101, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.refresh_button, pending)
        }
    }
}

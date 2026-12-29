package com.example.cryptorubterminal

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.widget.RemoteViews
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class MarketUpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    private data class Coin(val id: String, val key: String, val label: String)
    private val coins = listOf(
        Coin("bitcoin", "btc", "BTC"), Coin("ethereum", "eth", "ETH"),
        Coin("binancecoin", "bnb", "BNB"), Coin("solana", "sol", "SOL"),
        Coin("ripple", "xrp", "XRP")
    )

    override fun doWork(): Result {
        return try {
            val ids = coins.joinToString(",") { it.id }
            val simple = getJson(
                "https://api.coingecko.com/api/v3/simple/price?ids=$ids&vs_currencies=usd&include_24hr_change=true"
            )
            val fx = getJson("https://api.frankfurter.app/latest?from=USD&to=RUB,EUR")
            val usdRub = fx.getJSONObject("rates").getDouble("RUB")
            val usdEur = fx.getJSONObject("rates").getDouble("EUR")
            val eurRub = usdRub / usdEur

            val manager = AppWidgetManager.getInstance(applicationContext)
            val component = ComponentName(applicationContext, MarketWidgetProvider::class.java)
            val widgetIds = manager.getAppWidgetIds(component)

            for (widgetId in widgetIds) {
                val views = RemoteViews(applicationContext.packageName, R.layout.market_widget)
                for (coin in coins) {
                    val item = simple.getJSONObject(coin.id)
                    val price = item.getDouble("usd")
                    val change = item.optDouble("usd_24h_change", 0.0)
                    val priceId = resource("${coin.key}_price")
                    val changeId = resource("${coin.key}_change")
                    val chartId = resource("${coin.key}_chart")
                    views.setTextViewText(priceId, "$" + String.format(Locale.US, "%,.2f", price))
                    views.setTextViewText(changeId, String.format(Locale.US, "%+.2f%%", change))
                    views.setTextColor(changeId, if (change >= 0) Color.rgb(22, 184, 121) else Color.rgb(239, 83, 80))

                    try {
                        val history = getJson(
                            "https://api.coingecko.com/api/v3/coins/${coin.id}/market_chart?vs_currency=usd&days=30"
                        )
                        val points = history.getJSONArray("prices")
                        val values = ArrayList<Double>()
                        for (i in 0 until points.length()) values.add(points.getJSONArray(i).getDouble(1))
                        views.setImageViewBitmap(chartId, sparkline(values, change >= 0))
                    } catch (_: Exception) {
                        views.setImageViewBitmap(chartId, sparkline(listOf(price * .97, price * .99, price), change >= 0))
                    }
                }
                views.setTextViewText(R.id.usdrub, String.format(Locale.US, "%.2f ₽", usdRub))
                views.setTextViewText(R.id.eurrub, String.format(Locale.US, "%.2f ₽", eurRub))
                val stamp = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date())
                views.setTextViewText(R.id.updated, "Обновлено: $stamp · графики 30 дней")
                views.setTextViewText(R.id.status, "ONLINE")
                views.setTextColor(R.id.status, Color.rgb(22, 184, 121))
                manager.updateAppWidget(widgetId, views)
            }
            Result.success()
        } catch (_: Exception) {
            val manager = AppWidgetManager.getInstance(applicationContext)
            val ids = manager.getAppWidgetIds(ComponentName(applicationContext, MarketWidgetProvider::class.java))
            ids.forEach { id ->
                val views = RemoteViews(applicationContext.packageName, R.layout.market_widget)
                views.setTextViewText(R.id.status, "НЕТ СВЯЗИ")
                views.setTextViewText(R.id.updated, "Не удалось обновить. Повторим позже.")
                manager.updateAppWidget(id, views)
            }
            Result.retry()
        }
    }

    private fun resource(name: String): Int =
        applicationContext.resources.getIdentifier(name, "id", applicationContext.packageName)

    private fun getJson(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        connection.setRequestProperty("User-Agent", "CryptoRubTerminal/1.0")
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("HTTP $code: $body")
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun sparkline(values: List<Double>, positive: Boolean): Bitmap {
        val width = 300
        val height = 100
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (positive) Color.rgb(22, 184, 121) else Color.rgb(239, 83, 80)
            strokeWidth = 6f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (values.size < 2) return bitmap
        val low = values.minOrNull() ?: 0.0
        val high = values.maxOrNull() ?: 1.0
        val span = max(high - low, 0.000001)
        val path = Path()
        values.forEachIndexed { index, value ->
            val x = index.toFloat() / (values.size - 1) * (width - 12) + 6
            val y = height - 8 - ((value - low) / span).toFloat() * (height - 16)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
        return bitmap
    }
}

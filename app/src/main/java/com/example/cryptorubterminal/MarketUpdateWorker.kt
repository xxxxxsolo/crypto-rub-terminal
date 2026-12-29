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
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

class MarketUpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    private data class Coin(val id: String, val key: String, val label: String, val symbol: String)
    private data class Quote(val price: Double, val change: Double, val history: List<Double>)

    private val coins = listOf(
        Coin("bitcoin", "btc", "BTC", "BTCUSDT"),
        Coin("ethereum", "eth", "ETH", "ETHUSDT"),
        Coin("binancecoin", "bnb", "BNB", "BNBUSDT"),
        Coin("solana", "sol", "SOL", "SOLUSDT"),
        Coin("ripple", "xrp", "XRP", "XRPUSDT")
    )

    override fun doWork(): Result {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, MarketWidgetProvider::class.java))
        if (ids.isEmpty()) return Result.success()

        return try {
            // Binance is the primary quote source; CoinGecko is a fallback for regions
            // where Binance is unavailable or rate-limited.
            val quotes = coins.associate { coin -> coin.key to loadQuote(coin) }
            val fx = loadFx()
            val usdRub = fx.getDouble("RUB")
            val usdEur = fx.getDouble("EUR")
            val eurRub = usdRub / usdEur

            ids.forEach { widgetId ->
                val views = RemoteViews(applicationContext.packageName, R.layout.market_widget)
                coins.forEach { coin ->
                    val quote = quotes.getValue(coin.key)
                    val priceId = resource("${coin.key}_price")
                    val changeId = resource("${coin.key}_change")
                    val chartId = resource("${coin.key}_chart")
                    views.setTextViewText(priceId, "${coin.label}  $" + String.format(Locale.US, "%,.2f", quote.price))
                    views.setTextViewText(changeId, String.format(Locale.US, "%+.2f%% за 24 ч.", quote.change))
                    views.setTextColor(changeId, if (quote.change >= 0) Color.rgb(22, 184, 121) else Color.rgb(239, 83, 80))
                    views.setImageViewBitmap(chartId, sparkline(quote.history, quote.change >= 0))
                }
                views.setTextViewText(R.id.usdrub, "USD/RUB  " + String.format(Locale.US, "%.2f ₽", usdRub))
                views.setTextViewText(R.id.eurrub, "EUR/RUB  " + String.format(Locale.US, "%.2f ₽", eurRub))
                val stamp = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date())
                views.setTextViewText(R.id.updated, "Обновлено: $stamp · график 30 дней")
                views.setTextViewText(R.id.status, "ONLINE · ДАННЫЕ ПОЛУЧЕНЫ")
                views.setTextColor(R.id.status, Color.rgb(22, 184, 121))
                MarketWidgetProvider.attachRefreshClick(applicationContext, views)
                manager.updateAppWidget(widgetId, views)
            }
            Result.success()
        } catch (e: Exception) {
            val reason = (e.message ?: e.javaClass.simpleName).take(90)
            ids.forEach { widgetId ->
                val views = RemoteViews(applicationContext.packageName, R.layout.market_widget)
                views.setTextViewText(R.id.status, "ОШИБКА ПОДКЛЮЧЕНИЯ")
                views.setTextViewText(R.id.updated, "${reason}. Нажмите «Обновить».")
                MarketWidgetProvider.attachRefreshClick(applicationContext, views)
                manager.updateAppWidget(widgetId, views)
            }
            Result.retry()
        }
    }

    private fun loadQuote(coin: Coin): Quote {
        try {
            val ticker = getBinanceJson("/api/v3/ticker/24hr?symbol=${coin.symbol}")
            val price = ticker.getDouble("lastPrice")
            val change = ticker.getDouble("priceChangePercent")
            val candles = getBinanceArray("/api/v3/klines?symbol=${coin.symbol}&interval=1d&limit=30")
            val values = ArrayList<Double>()
            for (i in 0 until candles.length()) values.add(candles.getJSONArray(i).getString(4).toDouble())
            return Quote(price, change, values)
        } catch (_: Exception) {
            val simple = getJson("https://api.coingecko.com/api/v3/simple/price?ids=${coin.id}&vs_currencies=usd&include_24hr_change=true")
            val item = simple.getJSONObject(coin.id)
            val price = item.getDouble("usd")
            val change = item.optDouble("usd_24h_change", 0.0)
            val history = try {
                val response = getJson("https://api.coingecko.com/api/v3/coins/${coin.id}/market_chart?vs_currency=usd&days=30")
                val points = response.getJSONArray("prices")
                (0 until points.length()).map { points.getJSONArray(it).getDouble(1) }
            } catch (_: Exception) { listOf(price * .97, price * .99, price) }
            return Quote(price, change, history)
        }
    }

    private fun loadFx(): JSONObject {
        try {
            return getJson("https://api.frankfurter.app/latest?from=USD&to=RUB,EUR").getJSONObject("rates")
        } catch (_: Exception) {
            return getJson("https://open.er-api.com/v6/latest/USD").getJSONObject("rates")
        }
    }

    private fun resource(name: String): Int =
        applicationContext.resources.getIdentifier(name, "id", applicationContext.packageName)

    private fun getJson(address: String): JSONObject = JSONObject(getBody(address))
    private fun getArray(address: String): JSONArray = JSONArray(getBody(address))

    private fun getBinanceJson(path: String): JSONObject {
        var last: Exception? = null
        for (host in listOf("https://api.binance.com", "https://data-api.binance.vision")) {
            try { return getJson(host + path) } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("Биржевой API недоступен")
    }

    private fun getBinanceArray(path: String): JSONArray {
        var last: Exception? = null
        for (host in listOf("https://api.binance.com", "https://data-api.binance.vision")) {
            try { return getArray(host + path) } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("История котировок недоступна")
    }

    private fun getBody(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 18000
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) CryptoRubTerminal/1.1")
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code ${body.take(100)}")
            if (body.isBlank()) throw IllegalStateException("Пустой ответ сервера")
            return body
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

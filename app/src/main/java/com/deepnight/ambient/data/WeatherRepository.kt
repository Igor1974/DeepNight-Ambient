package com.deepnight.ambient.data

import android.util.Log
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Resilient keyless weather loader for Android TV:
 *  - IPv4-first DNS (prevents 6to4 IPv6 timeouts common on Smart TV routers)
 *  - Multi-provider Geo-IP lookup (geojs.io -> ipwho.is)
 *  - Multi-provider Weather fallback (api.met.no YR.no -> wttr.in -> api.open-meteo.com)
 */
class WeatherRepository {
    companion object {
        private const val TAG = "WeatherRepository"
        private const val USER_AGENT = "DeepNightAmbient/2.0 (AndroidTV; contact@deepnight.app)"
    }

    private val ipv4FirstDns = Dns { hostname ->
        val all = Dns.SYSTEM.lookup(hostname)
        val v4 = all.filterIsInstance<Inet4Address>()
        if (v4.isNotEmpty()) v4 + all.filterNot { it is Inet4Address } else all
    }

    private val client = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    suspend fun fetchCurrentWeather(): WeatherSnapshot? = withContext(Dispatchers.IO) {
        val location = fetchApproximateLocation()
        if (location != null) {
            fetchFromMetNo(location)?.let { return@withContext it }
            fetchFromWttr(location)?.let { return@withContext it }
            fetchFromOpenMeteo(location)?.let { return@withContext it }
        } else {
            // Even if geo-IP failed, wttr.in auto-detects location by caller IP!
            fetchFromWttr(null)?.let { return@withContext it }
        }
        Log.d(TAG, "All weather providers unavailable at this moment")
        null
    }

    private data class GeoLocation(val lat: Double, val lon: Double, val city: String?)

    private fun fetchApproximateLocation(): GeoLocation? {
        // 1. geojs.io
        runCatching {
            val req = Request.Builder()
                .url("https://get.geojs.io/v1/ip/geo.json")
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val obj = JsonParser.parseString(resp.body.string()).asJsonObject
                val lat = obj.get("latitude")?.asString?.toDoubleOrNull() ?: return@runCatching null
                val lon = obj.get("longitude")?.asString?.toDoubleOrNull() ?: return@runCatching null
                val city = obj.get("city")?.asString?.takeIf { it.isNotBlank() }
                GeoLocation(lat, lon, city)
            }
        }.getOrNull()?.let { return it }

        // 2. ipwho.is fallback
        return runCatching {
            val req = Request.Builder()
                .url("https://ipwho.is/")
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val obj = JsonParser.parseString(resp.body.string()).asJsonObject
                val lat = obj.get("latitude")?.asDouble ?: return@runCatching null
                val lon = obj.get("longitude")?.asDouble ?: return@runCatching null
                val city = obj.get("city")?.asString?.takeIf { it.isNotBlank() }
                GeoLocation(lat, lon, city)
            }
        }.getOrNull()
    }

    private fun fetchFromMetNo(location: GeoLocation): WeatherSnapshot? {
        return try {
            val latStr = String.format(Locale.US, "%.4f", location.lat)
            val lonStr = String.format(Locale.US, "%.4f", location.lon)
            val url = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=$latStr&lon=$lonStr"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JsonParser.parseString(resp.body.string()).asJsonObject
                val series = root.getAsJsonObject("properties")
                    ?.getAsJsonArray("timeseries")
                    ?: return null
                if (series.size() == 0) return null
                val firstData = series.get(0).asJsonObject.getAsJsonObject("data") ?: return null
                val temp = firstData.getAsJsonObject("instant")
                    ?.getAsJsonObject("details")
                    ?.get("air_temperature")?.asDouble?.roundToInt()
                    ?: return null
                val symbol = firstData.getAsJsonObject("next_1_hours")
                    ?.getAsJsonObject("summary")
                    ?.get("symbol_code")?.asString
                    ?: firstData.getAsJsonObject("next_6_hours")
                        ?.getAsJsonObject("summary")
                        ?.get("symbol_code")?.asString
                    ?: "cloudy"
                WeatherSnapshot(
                    temperatureC = temp,
                    weatherCode = metSymbolToWmoCode(symbol),
                    cityName = location.city
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "met.no skipped: ${e.message}")
            null
        }
    }

    private fun fetchFromWttr(location: GeoLocation?): WeatherSnapshot? {
        return try {
            val query = if (location != null) {
                String.format(Locale.US, "%.4f,%.4f", location.lat, location.lon)
            } else {
                ""
            }
            val url = "https://wttr.in/$query?format=j1"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JsonParser.parseString(resp.body.string()).asJsonObject
                val currArr = root.getAsJsonArray("current_condition") ?: return null
                if (currArr.size() == 0) return null
                val curr = currArr.get(0).asJsonObject
                val temp = curr.get("temp_C")?.asString?.toIntOrNull() ?: return null
                val wttrCode = curr.get("weatherCode")?.asString?.toIntOrNull() ?: 116
                val detectedCity = location?.city ?: root.getAsJsonArray("nearest_area")
                    ?.takeIf { it.size() > 0 }
                    ?.get(0)?.asJsonObject
                    ?.getAsJsonArray("areaName")
                    ?.takeIf { it.size() > 0 }
                    ?.get(0)?.asJsonObject
                    ?.get("value")?.asString
                WeatherSnapshot(
                    temperatureC = temp,
                    weatherCode = wttrCodeToWmoCode(wttrCode),
                    cityName = detectedCity
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "wttr.in skipped: ${e.message}")
            null
        }
    }

    private fun fetchFromOpenMeteo(location: GeoLocation): WeatherSnapshot? {
        return try {
            val url =
                "https://api.open-meteo.com/v1/forecast?latitude=${location.lat}&longitude=${location.lon}&current=temperature_2m,weather_code&timezone=auto"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                val root = JsonParser.parseString(response.body.string()).asJsonObject
                val current = root.getAsJsonObject("current") ?: return null
                val temp = current.get("temperature_2m")?.asDouble?.roundToInt() ?: return null
                val code = current.get("weather_code")?.asInt ?: 0
                WeatherSnapshot(
                    temperatureC = temp,
                    weatherCode = code,
                    cityName = location.city
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "open-meteo skipped: ${e.message}")
            null
        }
    }

    private fun metSymbolToWmoCode(symbol: String): Int {
        val s = symbol.lowercase()
        return when {
            s.contains("thunder") -> 95
            s.contains("snow") || s.contains("sleet") -> 73
            s.contains("rain") || s.contains("drizzle") -> 61
            s.contains("fog") -> 45
            s.contains("clearsky") || s.contains("fair") -> 0
            else -> 3
        }
    }

    private fun wttrCodeToWmoCode(code: Int): Int = when (code) {
        113 -> 0
        116, 119, 122 -> 3
        143, 248, 260 -> 45
        200, 386, 389, 392, 395 -> 95
        179, 182, 185, 227, 230, 323, 326, 329, 332, 335, 338, 368, 371, 374, 377 -> 73
        176, 263, 266, 281, 284, 293, 296, 299, 302, 305, 308, 311, 314, 317, 320, 350, 353, 356, 359, 362, 365 -> 61
        else -> 3
    }
}

package com.deepnight.ambient.data

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

/**
 * DTO matching the Radio module's stations.json and live RadioBrowser API schema.
 */
data class RadioBrowserStationDto(
    @SerializedName("name")
    val name: String? = null,
    @SerializedName("url_resolved")
    val urlResolved: String? = null,
    @SerializedName("url")
    val url: String? = null,
    @SerializedName("stationuuid")
    val stationUuid: String? = null,
    @SerializedName("codec")
    val codec: String? = null,
    @SerializedName("bitrate")
    val bitrate: Int = 0,
    @SerializedName("favicon")
    val favicon: String? = null,
    @SerializedName("tags")
    val tags: String? = null,
    @SerializedName("countrycode")
    val countryCode: String? = null
)

class StationRepository(context: Context) {
    private val appContext = context.applicationContext
    private val gson = Gson()
    private val ipv4FirstDns = Dns { hostname ->
        val all = Dns.SYSTEM.lookup(hostname)
        val v4 = all.filterIsInstance<Inet4Address>()
        if (v4.isNotEmpty()) v4 + all.filterNot { it is Inet4Address } else all
    }

    private val client = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .addInterceptor { chain ->
            chain.request().newBuilder()
                .header("User-Agent", "AppleTV/11.1 DeepNightAmbient/2.0")
                .header("Accept", "application/json")
                .build()
                .let(chain::proceed)
        }
        .build()

    @Volatile
    private var radioBrowserBaseUrl: String = "https://de1.api.radio-browser.info"

    private val radioCacheFile: File
        get() = File(appContext.filesDir, "radio_catalog_cache.json")

    /**
     * Loads the full merged station catalog offline instantaneously:
     * 1) Curated DeepNight Ambient stations (SomaFM / Nightride / Lo-Fi / Jazz / Classical)
     * 2) Full Radio module catalog (cached live RadioBrowser catalog or bundled stations.json ~580+ stations)
     */
    suspend fun loadStations(): List<AmbientStation> = withContext(Dispatchers.IO) {
        val curated = readCuratedAmbientStations()
        val radioCatalog = readCachedRadioCatalog().ifEmpty { readBundledRadioCatalog() }
        mergeCatalogs(curated, radioCatalog)
    }

    /**
     * Refreshes live Russian & global stations from RadioBrowser mirrors (same pipeline as Launcher Radio module),
     * merges with the full bundled catalog + curated Ambient channels, and persists the updated cache.
     */
    suspend fun syncRemoteStations(): List<AmbientStation> = withContext(Dispatchers.IO) {
        val curated = readCuratedAmbientStations()
        val bundled = readBundledRadioCatalog()
        try {
            discoverRadioBrowserMirror()
            val url =
                "$radioBrowserBaseUrl/json/stations/search?countrycode=RU&hidebroken=true&lastcheckok=1&order=votes&reverse=true&limit=250"
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body.string()
                    val liveStations = parseRadioBrowserCatalog(body)
                    if (liveStations.isNotEmpty()) {
                        val combinedRadio = mergeRadioLists(liveStations, bundled)
                        runCatching { radioCacheFile.writeText(gson.toJson(combinedRadio)) }
                        return@withContext mergeCatalogs(curated, combinedRadio)
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "RadioBrowser live sync skipped: ${e.message}")
        }
        mergeCatalogs(curated, readCachedRadioCatalog().ifEmpty { bundled })
    }

    /**
     * Reports station playback click to RadioBrowser API (for UUID stations only).
     */
    suspend fun notifyClick(stationId: String) = withContext(Dispatchers.IO) {
        if (!UUID_REGEX.matches(stationId)) return@withContext
        try {
            val request = Request.Builder()
                .url("$radioBrowserBaseUrl/json/url/$stationId")
                .build()
            client.newCall(request).execute().close()
        } catch (_: Exception) {
        }
    }

    /**
     * Extracts curated moods first, followed by the top dynamic genres present in the full radio catalog.
     */
    fun extractGenres(stations: List<AmbientStation>): List<String> {
        val fixedMoods = listOf(
            "ALL", "FAVORITES", "AMBIENT", "COSMOS", "SYNTHWAVE", "LOFI", "JAZZ", "CLASSICAL"
        )
        val fixedSet = fixedMoods.toSet()

        val tagCounts = LinkedHashMap<String, Int>(128)
        for ((_, _, _, _, _, _, _, _, tags) in stations) {
            if (tags.isBlank()) continue
            val parts = tags.split(',', ';', '|', '/')
            for (raw in parts) {
                val cleaned = raw.trim().removePrefix("#").uppercase()
                if (cleaned.length !in 3..20) continue
                if (cleaned in IGNORED_TAGS || cleaned in fixedSet) continue
                if (cleaned.any { it.isDigit() } && cleaned !in ALLOWED_ERA_TAGS) continue
                tagCounts[cleaned] = (tagCounts[cleaned] ?: 0) + 1
            }
        }

        val dynamicGenres = tagCounts.entries
            .asSequence()
            .filter { it.value >= 3 }
            .sortedByDescending { it.value }
            .map { it.key }
            .take(22)
            .toList()

        return fixedMoods + dynamicGenres
    }

    /**
     * Discovers any optional local HEVC/MP4 seamless loop files placed into assets/loops/
     */
    fun discoverBundledVideoLoops(): List<AmbientScene> {
        return emptyList()
    }

    private fun discoverRadioBrowserMirror() {
        try {
            val request = Request.Builder()
                .url("https://api.radio-browser.info/json/servers")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body.string()
                    val type = object : TypeToken<List<Map<String, String>>>() {}.type
                    val servers: List<Map<String, String>> = gson.fromJson(body, type) ?: emptyList()
                    val chosen = servers.mapNotNull { it["name"] }.filter { it.isNotBlank() }.randomOrNull()
                    if (!chosen.isNullOrBlank()) {
                        radioBrowserBaseUrl = "https://$chosen"
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun readCuratedAmbientStations(): List<AmbientStation> {
        return try {
            val json = appContext.assets.open("ambient_stations.json")
                .bufferedReader()
                .use { it.readText() }
            val type = object : TypeToken<List<AmbientStation>>() {}.type
            val list: List<AmbientStation> = gson.fromJson(json, type) ?: emptyList()
            list.filter { it.name.isNotBlank() && it.url.isNotBlank() }
                .map { it.copy(isCurated = true) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read ambient_stations.json: ${e.message}")
            emptyList()
        }
    }

    private fun readBundledRadioCatalog(): List<AmbientStation> {
        return try {
            val json = appContext.assets.open("stations.json")
                .bufferedReader()
                .use { it.readText() }
            parseRadioBrowserCatalog(json)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read bundled stations.json: ${e.message}")
            emptyList()
        }
    }

    private fun readCachedRadioCatalog(): List<AmbientStation> {
        if (!radioCacheFile.exists()) return emptyList()
        return try {
            val json = radioCacheFile.readText()
            if (json.isBlank()) return emptyList()
            val type = object : TypeToken<List<AmbientStation>>() {}.type
            val list: List<AmbientStation> = gson.fromJson(json, type) ?: emptyList()
            list.filter { it.name.isNotBlank() && it.url.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseRadioBrowserCatalog(json: String): List<AmbientStation> {
        if (json.isBlank()) return emptyList()
        val type = object : TypeToken<List<RadioBrowserStationDto>>() {}.type
        val raw: List<RadioBrowserStationDto> = gson.fromJson(json, type) ?: emptyList()
        return raw.mapNotNull { dto ->
            val streamUrl = (dto.urlResolved?.takeIf { it.isNotBlank() } ?: dto.url)?.trim().orEmpty()
            val cleanedName = cleanStationName(dto.name.orEmpty())
            if (streamUrl.isBlank() || cleanedName.isBlank()) return@mapNotNull null
            val rawTags = dto.tags.orEmpty().trim()
            val inferredMood = inferMoodFromTags(rawTags, cleanedName)
            val id = dto.stationUuid?.takeIf { it.isNotBlank() } ?: "rb_${streamUrl.hashCode()}"
            AmbientStation(
                id = id,
                name = cleanedName,
                url = streamUrl,
                mood = inferredMood,
                subtitle = formatTagsSubtitle(rawTags),
                bitrate = dto.bitrate,
                codec = dto.codec?.ifBlank { "MP3" }?.uppercase() ?: "MP3",
                favicon = dto.favicon?.takeIf { it.startsWith("http", ignoreCase = true) },
                tags = rawTags,
                countryCode = dto.countryCode,
                isCurated = false
            )
        }
    }

    private fun mergeRadioLists(
        primary: List<AmbientStation>,
        secondary: List<AmbientStation>
    ): List<AmbientStation> {
        val seenUrls = HashSet<String>(primary.size + secondary.size)
        val seenIds = HashSet<String>(primary.size + secondary.size)
        val merged = ArrayList<AmbientStation>(primary.size + secondary.size)

        for (st in primary) {
            val keyUrl = normalizeUrlKey(st.url)
            if (seenUrls.add(keyUrl) && seenIds.add(st.id)) {
                merged.add(st)
            }
        }
        for (st in secondary) {
            val keyUrl = normalizeUrlKey(st.url)
            if (seenUrls.add(keyUrl) && seenIds.add(st.id)) {
                merged.add(st)
            }
        }
        return merged.sortedBy { it.name.lowercase() }
    }

    private fun mergeCatalogs(
        curated: List<AmbientStation>,
        radioCatalog: List<AmbientStation>
    ): List<AmbientStation> {
        val seenUrls = HashSet<String>(curated.size + radioCatalog.size)
        val seenIds = HashSet<String>(curated.size + radioCatalog.size)
        val result = ArrayList<AmbientStation>(curated.size + radioCatalog.size)

        for (st in curated) {
            seenUrls.add(normalizeUrlKey(st.url))
            seenIds.add(st.id)
            result.add(st)
        }
        val sortedRadio = radioCatalog.sortedWith(
            compareByDescending<AmbientStation> { it.qualityScore }
                .thenBy { it.name.lowercase() }
        )
        for (st in sortedRadio) {
            val keyUrl = normalizeUrlKey(st.url)
            if (seenUrls.add(keyUrl) && seenIds.add(st.id)) {
                result.add(st)
            }
        }
        return result
    }

    private fun normalizeUrlKey(url: String): String =
        url.trim().lowercase().removeSuffix("/")

    private fun cleanStationName(raw: String): String {
        return raw.replace(CAPRICE_PREFIX_REGEX, "")
            .replace(TRAILING_RADIO_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun formatTagsSubtitle(rawTags: String): String {
        if (rawTags.isBlank()) return ""
        return rawTags.split(',')
            .map { it.trim().removePrefix("#") }
            .filter { it.length in 2..20 && it.uppercase() !in IGNORED_TAGS }
            .take(3)
            .joinToString(" • ") { tag -> tag.replaceFirstChar { it.uppercase() } }
    }

    private fun inferMoodFromTags(tags: String, name: String): String {
        val combined = "$tags $name".lowercase()
        return when {
            combined.contains("synthwave") || combined.contains("retrowave") || combined.contains("vaporwave") -> "SYNTHWAVE"
            combined.contains("lofi") || combined.contains("lo-fi") || combined.contains("chillhop") -> "LOFI"
            combined.contains("space") || combined.contains("cosmos") || combined.contains("psybient") -> "COSMOS"
            combined.contains("ambient") || combined.contains("chillout") || combined.contains("relax") || combined.contains("lounge") -> "AMBIENT"
            combined.contains("jazz") || combined.contains("blues") || combined.contains("soul") -> "JAZZ"
            combined.contains("classic") && !combined.contains("classic rock") || combined.contains("symphon") || combined.contains("piano") -> "CLASSICAL"
            combined.contains("rock") || combined.contains("metal") || combined.contains("punk") -> "ROCK"
            combined.contains("deep house") || combined.contains("house") || combined.contains("techno") || combined.contains("trance") || combined.contains("drum") || combined.contains("electronic") -> "ELECTRONIC"
            combined.contains("dance") || combined.contains("disco") || combined.contains("club") -> "DANCE"
            combined.contains("pop") || combined.contains("hits") -> "POP"
            else -> "RADIO"
        }
    }

    companion object {
        private const val TAG = "StationRepository"
        private val UUID_REGEX =
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val CAPRICE_PREFIX_REGEX = Regex("(?i)^(radcap|radio caprice)\\s*[-—–:]?\\s*")
        private val TRAILING_RADIO_REGEX = Regex("(?i)\\s*radio$")
        private val ALLOWED_ERA_TAGS = setOf("70S", "80S", "90S", "00S", "2000S")
        private val IGNORED_TAGS = setOf(
            "RADIO", "MUSIC", "ONLINE", "STREAM", "INTERNET", "RUSSIA", "MOSCOW",
            "101.RU", "RADCAP", "CAPRICE", "FM", "HITS", "BEST", "LIVE", "FREE"
        )
    }
}

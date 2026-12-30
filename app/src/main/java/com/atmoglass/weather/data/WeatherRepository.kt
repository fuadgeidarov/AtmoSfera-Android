package com.atmoglass.weather.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URLEncoder
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

class WeatherPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("atmoglass_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        const val MAX_SAVED_CITIES = 10

        val DEFAULT_CITIES = listOf(
            SavedCity("Актау", "Мангистауская обл.", "Казахстан", 43.6500, 51.1667),
            SavedCity("Курык", "Мангистауская обл.", "Казахстан", 43.1803, 51.6812),
            SavedCity("Алматы", "Алматы", "Казахстан", 43.2389, 76.8897),
            SavedCity("Астана", "Астана", "Казахстан", 51.1694, 71.4491)
        )

        val PRESET_CITIES = listOf(
            SavedCity("Курык", "Мангистауская обл.", "Казахстан", 43.1803, 51.6812),
            SavedCity("Актау", "Мангистауская обл.", "Казахстан", 43.6500, 51.1667),
            SavedCity("Алматы", "Алматы", "Казахстан", 43.2389, 76.8897),
            SavedCity("Астана", "Астана", "Казахстан", 51.1694, 71.4491),
            SavedCity("Шымкент", "Шымкент", "Казахстан", 42.3417, 69.5901),
            SavedCity("Караганда", "Карагандинская обл.", "Казахстан", 49.8047, 73.1094),
            SavedCity("Москва", "Москва", "Россия", 55.7558, 37.6173),
            SavedCity("Санкт-Петербург", "Санкт-Петербург", "Россия", 59.9343, 30.3351)
        )
    }

    fun getSavedCities(): List<SavedCity> {
        val raw = prefs.getString("saved_cities_list", null)
        if (raw != null) {
            val parsed = runCatching { json.decodeFromString<List<SavedCity>>(raw) }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        // Migrate legacy single selected city if present
        val legacyRaw = prefs.getString("selected_city", null)
        if (legacyRaw != null) {
            val legacy = runCatching { json.decodeFromString<SavedCity>(legacyRaw) }.getOrNull()
            if (legacy != null) {
                val merged = (listOf(legacy) + DEFAULT_CITIES).distinctBy { it.stableKey() }.take(3)
                saveSavedCities(merged)
                return merged
            }
        }
        saveSavedCities(DEFAULT_CITIES)
        return DEFAULT_CITIES
    }

    fun saveSavedCities(cities: List<SavedCity>) {
        val safe = cities.ifEmpty { DEFAULT_CITIES }.take(MAX_SAVED_CITIES)
        prefs.edit().putString("saved_cities_list", json.encodeToString(safe)).apply()
    }

    fun getSelectedCityIndex(): Int {
        val list = getSavedCities()
        return prefs.getInt("selected_city_index", 0).coerceIn(0, list.lastIndex)
    }

    fun saveSelectedCityIndex(index: Int) {
        val list = getSavedCities()
        prefs.edit().putInt("selected_city_index", index.coerceIn(0, list.lastIndex)).apply()
    }

    fun getSelectedCity(): SavedCity {
        val list = getSavedCities()
        return list[getSelectedCityIndex()]
    }

    fun getSelectedModel(): WeatherModelOption {
        val name = prefs.getString("weather_model", WeatherModelOption.BEST_MATCH.name)
        return WeatherModelOption.entries.find { it.name == name } ?: WeatherModelOption.BEST_MATCH
    }

    fun saveSelectedModel(model: WeatherModelOption) {
        prefs.edit().putString("weather_model", model.name).apply()
    }

    fun getCachedSnapshot(): WeatherSnapshot? {
        val raw = prefs.getString("cached_snapshot", null) ?: return null
        return runCatching { json.decodeFromString<WeatherSnapshot>(raw) }.getOrNull()
    }

    fun saveCachedSnapshot(snapshot: WeatherSnapshot) {
        prefs.edit().putString("cached_snapshot", json.encodeToString(snapshot)).apply()
    }

    fun getAllCachedSnapshots(): Map<String, WeatherSnapshot> {
        val raw = prefs.getString("cached_snapshots_map", null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, WeatherSnapshot>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveCitySnapshot(cityKey: String, snapshot: WeatherSnapshot, isActiveCity: Boolean) {
        val current = getAllCachedSnapshots().toMutableMap()
        current[cityKey] = snapshot
        val editor = prefs.edit().putString("cached_snapshots_map", json.encodeToString(current))
        if (isActiveCity) {
            editor.putString("cached_snapshot", json.encodeToString(snapshot))
        }
        editor.apply()
    }
}

class WeatherRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private fun fetchString(url: String): String? {
        // Security: enforce HTTPS only
        if (!url.startsWith("https://")) return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AtmoGlassWeather/1.1 (Android)")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    suspend fun searchCities(query: String): List<SavedCity> = withContext(Dispatchers.IO) {
        val trimmed = query.trim().take(64)
        if (trimmed.length < 2) return@withContext emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=8&language=ru&format=json"
        val body = fetchString(url) ?: return@withContext emptyList()
        runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val results = root["results"]?.jsonArray ?: return@withContext emptyList()
            results.mapNotNull { elem ->
                val obj = elem.jsonObject
                val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val lat = obj["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lon = obj["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                if (!lat.isFinite() || !lon.isFinite()) return@mapNotNull null
                val region = obj["admin1"]?.jsonPrimitive?.content ?: ""
                val country = obj["country"]?.jsonPrimitive?.content ?: ""
                SavedCity(name, region, country, lat, lon)
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchWeather(city: SavedCity, model: WeatherModelOption): Result<WeatherSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                coroutineScope {
                    val forecastDeferred = async { fetchOpenMeteoForecast(city.latitude, city.longitude, model) }
                    val airDeferred = async { fetchOpenMeteoAirQuality(city.latitude, city.longitude) }
                    val kzAirDeferred = async { fetchKazHydrometAirData(city.latitude, city.longitude) }
                    val gammaDeferred = async { fetchBestGeigerReading(city.latitude, city.longitude) }

                    val forecastRoot = forecastDeferred.await()
                        ?: throw IllegalStateException("Не удалось получить данные прогноза погоды. Проверьте интернет.")
                    val airRoot = airDeferred.await()
                    val kzAir = kzAirDeferred.await()
                    val gammaReading = gammaDeferred.await()

                    parseSnapshot(city, model, forecastRoot, airRoot, kzAir, gammaReading)
                }
            }
        }

    private fun fetchOpenMeteoForecast(lat: Double, lon: Double, model: WeatherModelOption): JsonObject? {
        val modelParam = model.apiParam?.let { "&models=$it" } ?: ""
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,rain,snowfall,weather_code,cloud_cover,surface_pressure,wind_speed_10m,wind_direction_10m,wind_gusts_10m,dew_point_2m,shortwave_radiation" +
            "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_sum,precipitation_probability_max,uv_index_max" +
            "&wind_speed_unit=ms&timezone=auto&forecast_days=7$modelParam"
        val body = fetchString(url) ?: return null
        return runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
    }

    private fun fetchOpenMeteoAirQuality(lat: Double, lon: Double): JsonObject? {
        val url = "https://air-quality-api.open-meteo.com/v1/air-quality" +
            "?latitude=$lat&longitude=$lon" +
            "&current=european_aqi,us_aqi,pm10,pm2_5,carbon_monoxide,nitrogen_dioxide,sulphur_dioxide,ozone,dust,uv_index" +
            "&timezone=auto"
        val body = fetchString(url) ?: return null
        return runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
    }

    private data class KzStation(
        val cityEn: String,
        val lat: Double,
        val lon: Double
    )

    private data class KzAirReading(
        val cityEn: String,
        val distanceKm: Double,
        val latestDate: String?,
        val h2s: Double? = null,
        val nh3: Double? = null,
        val pm25: Double? = null,
        val pm10: Double? = null,
        val no2: Double? = null,
        val so2: Double? = null,
        val o3: Double? = null,
        val co: Double? = null
    )

    private data class GammaSensorData(
        val microSvPerHour: Double,
        val distanceKm: Double,
        val capturedAt: String?,
        val source: String,
        val stationName: String?
    )

    companion object {
        @Volatile
        private var cachedSafecastTtJson: String? = null
        @Volatile
        private var cachedSafecastTtAt: Long = 0L

        @Volatile
        private var cachedGmcMapRaw: String? = null
        @Volatile
        private var cachedGmcMapAt: Long = 0L

        @Volatile
        private var cachedKzStations: List<KzStation>? = null
        @Volatile
        private var cachedKzStationsAt: Long = 0L

        private val cachedDailyPollutant = ConcurrentHashMap<String, Pair<Long, Map<String, Pair<String, Double>>>>()
    }

    private fun fetchKzStations(): List<KzStation> {
        val now = System.currentTimeMillis()
        cachedKzStations?.let { if (now - cachedKzStationsAt < 2 * 60 * 60 * 1000L) return it }
        val csv = fetchString("https://raw.githubusercontent.com/qazybekb/AirDatakz-OpenData/main/stations.csv")
            ?: return emptyList()
        val result = mutableListOf<KzStation>()
        csv.lineSequence().drop(1).forEach { line ->
            val parts = line.split(',')
            if (parts.size < 12) return@forEach
            val cityEn = parts[2].trim()
            val country = parts[4].trim()
            val lat = parts[5].trim().toDoubleOrNull() ?: return@forEach
            val lon = parts[6].trim().toDoubleOrNull() ?: return@forEach
            val operator = parts[10].trim()
            val isActive = parts[11].trim().equals("True", ignoreCase = true)
            if (isActive && country == "KZ" && cityEn.isNotBlank() && operator.contains("KazHydroMet", ignoreCase = true)) {
                result.add(KzStation(cityEn, lat, lon))
            }
        }
        if (result.isNotEmpty()) {
            cachedKzStations = result
            cachedKzStationsAt = now
        }
        return result
    }

    private fun fetchGzipCsvLatestByCity(folder: String, pollutantFile: String, defaultCityKey: String?): Map<String, Pair<String, Double>> {
        val cacheKey = "$folder/$pollutantFile"
        val now = System.currentTimeMillis()
        cachedDailyPollutant[cacheKey]?.let { (ts, map) ->
            if (now - ts < 60 * 60 * 1000L) return map
        }

        val url = "https://raw.githubusercontent.com/qazybekb/AirDatakz-OpenData/main/$folder/daily/$pollutantFile.csv.gz"
        if (!url.startsWith("https://")) return emptyMap()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AtmoGlassWeather/1.3 (Android)")
            .build()

        val latestMap = HashMap<String, Pair<String, Double>>()
        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val stream = resp.body?.byteStream() ?: return@use
                BufferedReader(InputStreamReader(GZIPInputStream(stream), Charsets.UTF_8)).use { reader ->
                    val header = reader.readLine()?.split(',') ?: return@use
                    val hasCityCol = header.size >= 3 && header[1].trim().equals("city", ignoreCase = true)
                    var line = reader.readLine()
                    while (line != null) {
                        val cols = line.split(',')
                        if (hasCityCol && cols.size >= 3) {
                            val date = cols[0].trim()
                            val cityKey = cols[1].trim().lowercase(Locale.US)
                            val value = cols[2].trim().toDoubleOrNull()
                            if (value != null && value.isFinite() && value >= 0.0) {
                                val prev = latestMap[cityKey]
                                if (prev == null || date >= prev.first) {
                                    latestMap[cityKey] = date to value
                                }
                            }
                        } else if (!hasCityCol && defaultCityKey != null && cols.size >= 2) {
                            val date = cols[0].trim()
                            val value = cols[1].trim().toDoubleOrNull()
                            if (value != null && value.isFinite() && value >= 0.0) {
                                val key = defaultCityKey.lowercase(Locale.US)
                                val prev = latestMap[key]
                                if (prev == null || date >= prev.first) {
                                    latestMap[key] = date to value
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }
        }

        if (latestMap.isNotEmpty()) {
            cachedDailyPollutant[cacheKey] = now to latestMap
        }
        return latestMap
    }

    private suspend fun fetchKazHydrometAirData(lat: Double, lon: Double): KzAirReading? = coroutineScope {
        // Fast bounding box check for Kazakhstan
        if (lat !in 40.5..55.5 || lon !in 46.5..87.5) return@coroutineScope null

        val stations = fetchKzStations()
        if (stations.isEmpty()) return@coroutineScope null

        val nearest = stations
            .map { st -> st to WeatherCalculators.haversineKm(lat, lon, st.lat, st.lon) }
            .minByOrNull { it.second } ?: return@coroutineScope null

        val (station, distKm) = nearest
        if (distKm > 120.0) return@coroutineScope null

        val cityLower = station.cityEn.lowercase(Locale.US)
        val folder = when (cityLower) {
            "almaty" -> "almaty"
            "astana" -> "astana"
            "karaganda" -> "karaganda"
            else -> "rest_of_kz"
        }
        val defaultKey = if (folder == "rest_of_kz") null else cityLower

        val h2sDef = async { fetchGzipCsvLatestByCity(folder, "h2s", defaultKey)[cityLower] }
        val nh3Def = async { fetchGzipCsvLatestByCity(folder, "nh3", defaultKey)[cityLower] }
        val pm25Def = async { fetchGzipCsvLatestByCity(folder, "pm2_5", defaultKey)[cityLower] }
        val pm10Def = async { fetchGzipCsvLatestByCity(folder, "pm10", defaultKey)[cityLower] }
        val no2Def = async { fetchGzipCsvLatestByCity(folder, "no2", defaultKey)[cityLower] }
        val so2Def = async { fetchGzipCsvLatestByCity(folder, "so2", defaultKey)[cityLower] }
        val o3Def = async { fetchGzipCsvLatestByCity(folder, "o3", defaultKey)[cityLower] }
        val coDef = async { fetchGzipCsvLatestByCity(folder, "co", defaultKey)[cityLower] }

        val minDate = runCatching { LocalDate.now().minusDays(7).toString() }.getOrDefault("2026-01-01")
        fun fresh(pair: Pair<String, Double>?): Pair<String, Double>? =
            pair?.takeIf { it.first >= minDate }

        val h2s = fresh(h2sDef.await())
        val nh3 = fresh(nh3Def.await())
        val pm25 = fresh(pm25Def.await())
        val pm10 = fresh(pm10Def.await())
        val no2 = fresh(no2Def.await())
        val so2 = fresh(so2Def.await())
        val o3 = fresh(o3Def.await())
        val co = fresh(coDef.await())

        val allDates = listOfNotNull(h2s, nh3, pm25, pm10, no2, so2, o3, co).map { it.first }
        if (allDates.isEmpty()) return@coroutineScope null

        KzAirReading(
            cityEn = station.cityEn,
            distanceKm = distKm,
            latestDate = allDates.maxOrNull(),
            h2s = h2s?.second,
            nh3 = nh3?.second,
            pm25 = pm25?.second,
            pm10 = pm10?.second,
            no2 = no2?.second,
            so2 = so2?.second,
            o3 = o3?.second,
            co = co?.second
        )
    }

    private fun fetchBestGeigerReading(lat: Double, lon: Double): GammaSensorData? {
        val candidates = mutableListOf<GammaSensorData>()

        // 1. Live fixed Geiger stations from Safecast Real-Time (tt.safecast.org)
        fetchSafecastRealTimeStation(lat, lon)?.let { candidates.add(it) }

        // 2. Live community Geiger counters from GMCMap
        fetchGmcMapStation(lat, lon)?.let { candidates.add(it) }

        // 3. Fallback: ground-only Safecast measurements within 150 km (aircraft tracks filtered out)
        if (candidates.none { it.distanceKm <= 150.0 }) {
            fetchSafecastGroundMeasurement(lat, lon)?.let { candidates.add(it) }
        }

        // Prefer live stations within 500 km, picking closest
        return candidates
            .filter { it.distanceKm <= 550.0 }
            .minByOrNull { it.distanceKm }
    }

    private fun fetchSafecastRealTimeStation(lat: Double, lon: Double): GammaSensorData? {
        val now = System.currentTimeMillis()
        val body = if (cachedSafecastTtJson != null && now - cachedSafecastTtAt < 30 * 60 * 1000L) {
            cachedSafecastTtJson
        } else {
            fetchString("https://tt.safecast.org/devices")?.also {
                cachedSafecastTtJson = it
                cachedSafecastTtAt = now
            }
        } ?: return null

        return runCatching {
            val arr = json.parseToJsonElement(body).jsonArray
            var best: GammaSensorData? = null
            for (elem in arr) {
                val obj = elem.jsonObject
                val sLat = obj["loc_lat"]?.jsonPrimitive?.doubleOrNull ?: continue
                val sLon = obj["loc_lon"]?.jsonPrimitive?.doubleOrNull ?: continue
                if (!sLat.isFinite() || !sLon.isFinite()) continue

                val dist = WeatherCalculators.haversineKm(lat, lon, sLat, sLon)
                if (dist > 550.0) continue

                val cpm7318 = obj["lnd_7318c"]?.jsonPrimitive?.doubleOrNull
                    ?: obj["lnd_7318u"]?.jsonPrimitive?.doubleOrNull
                val cpm7128 = obj["lnd_7128ec"]?.jsonPrimitive?.doubleOrNull

                val uSv = when {
                    cpm7318 != null && cpm7318.isFinite() && cpm7318 > 1.0 -> cpm7318 / 334.0
                    cpm7128 != null && cpm7128.isFinite() && cpm7128 > 1.0 -> cpm7128 / 100.0
                    else -> continue
                }
                if (uSv <= 0.01 || uSv > 10.0) continue

                val name = obj["loc_name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val country = obj["loc_country"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val stationLabel = listOfNotNull(name, country).joinToString(", ").ifBlank { null }
                val captured = obj["when_captured"]?.jsonPrimitive?.content?.take(10)

                if (best == null || dist < best.distanceKm) {
                    best = GammaSensorData(
                        microSvPerHour = uSv,
                        distanceKm = dist,
                        capturedAt = captured,
                        source = "Safecast Live",
                        stationName = stationLabel
                    )
                }
            }
            best
        }.getOrNull()
    }

    private fun fetchGmcMapStation(lat: Double, lon: Double): GammaSensorData? {
        val now = System.currentTimeMillis()
        val raw = if (cachedGmcMapRaw != null && now - cachedGmcMapAt < 20 * 60 * 1000L) {
            cachedGmcMapRaw
        } else {
            fetchString("https://www.gmcmap.com/ajaxm.asp?lat=$lat&lng=$lon&zoom=5")?.also {
                cachedGmcMapRaw = it
                cachedGmcMapAt = now
            }
        } ?: return null

        return runCatching {
            val trimmed = raw.trim().trimEnd(',')
            val arr = json.parseToJsonElement("[$trimmed]").jsonArray
            var best: GammaSensorData? = null
            for (elem in arr) {
                val item = elem.jsonArray
                if (item.size < 4) continue
                val html = item[0].jsonPrimitive.content
                val sLat = item[1].jsonPrimitive.doubleOrNull ?: continue
                val sLon = item[2].jsonPrimitive.doubleOrNull ?: continue
                val cpm = item[3].jsonPrimitive.doubleOrNull ?: continue
                if (!sLat.isFinite() || !sLon.isFinite() || !cpm.isFinite() || cpm <= 1.0 || cpm > 500.0) continue

                val dist = WeatherCalculators.haversineKm(lat, lon, sLat, sLon)
                if (dist > 550.0) continue

                // Use explicit uSv/h if non-zero in HTML, otherwise convert CPM based on tube type
                val uSvMatch = Regex("([0-9]+\\.[0-9]+)\\s*uSv/h", RegexOption.IGNORE_CASE).find(html)
                val parsedUSv = uSvMatch?.groupValues?.get(1)?.toDoubleOrNull()
                val isPancake = html.contains("7317", ignoreCase = true) || html.contains("600", ignoreCase = true)
                val uSv = when {
                    parsedUSv != null && parsedUSv > 0.01 && parsedUSv < 10.0 -> parsedUSv
                    isPancake -> cpm / 334.0
                    else -> cpm * 0.0065
                }
                if (uSv <= 0.01 || uSv > 10.0) continue

                if (best == null || dist < best.distanceKm) {
                    best = GammaSensorData(
                        microSvPerHour = uSv,
                        distanceKm = dist,
                        capturedAt = "онлайн",
                        source = "GMCMap",
                        stationName = "Счётчик GQ GMC"
                    )
                }
            }
            best
        }.getOrNull()
    }

    private fun fetchSafecastGroundMeasurement(lat: Double, lon: Double): GammaSensorData? {
        val url = "https://api.safecast.org/measurements.json?latitude=$lat&longitude=$lon&distance=150000"
        val body = fetchString(url) ?: return null
        return runCatching {
            val arr: JsonArray = json.parseToJsonElement(body).jsonArray
            var best: GammaSensorData? = null
            for (elem in arr) {
                val obj = elem.jsonObject
                val rawVal = obj["value"]?.jsonPrimitive?.doubleOrNull ?: continue
                val unit = obj["unit"]?.jsonPrimitive?.content?.lowercase(Locale.US) ?: continue
                val sLat = obj["latitude"]?.jsonPrimitive?.doubleOrNull ?: continue
                val sLon = obj["longitude"]?.jsonPrimitive?.doubleOrNull ?: continue
                val captured = obj["captured_at"]?.jsonPrimitive?.content

                // Filter out high-altitude aircraft tracks (> 220 CPM on mobile tracks)
                val uSv = when (unit) {
                    "usv", "usv/h", "µsv/h" -> rawVal
                    "cpm" -> {
                        if (rawVal > 220.0) continue
                        rawVal / 334.0
                    }
                    else -> continue
                }
                if (!uSv.isFinite() || uSv <= 0.02 || uSv > 0.65) continue

                val dist = WeatherCalculators.haversineKm(lat, lon, sLat, sLon)
                if (best == null || dist < best.distanceKm) {
                    best = GammaSensorData(
                        microSvPerHour = uSv,
                        distanceKm = dist,
                        capturedAt = captured?.take(10),
                        source = "Safecast",
                        stationName = null
                    )
                }
            }
            best
        }.getOrNull()
    }

    private fun safeDouble(obj: JsonObject, key: String, default: Double): Double {
        val v = obj[key]?.jsonPrimitive?.doubleOrNull ?: return default
        return if (v.isFinite()) v else default
    }

    private fun parseSnapshot(
        city: SavedCity,
        model: WeatherModelOption,
        forecast: JsonObject,
        air: JsonObject?,
        kzAir: KzAirReading?,
        gamma: GammaSensorData?
    ): WeatherSnapshot {
        val current = forecast["current"]?.jsonObject
            ?: throw IllegalStateException("Некорректный ответ метеосервера")
        val hourlyObj = forecast["hourly"]?.jsonObject
        val dailyObj = forecast["daily"]?.jsonObject

        val temp = safeDouble(current, "temperature_2m", 0.0)
        val apparent = safeDouble(current, "apparent_temperature", temp)
        val humidity = (current["relative_humidity_2m"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 100)
        val isDay = (current["is_day"]?.jsonPrimitive?.intOrNull ?: 1) == 1
        val precip = safeDouble(current, "precipitation", 0.0).coerceAtLeast(0.0)
        val rain = safeDouble(current, "rain", 0.0).coerceAtLeast(0.0)
        val snow = safeDouble(current, "snowfall", 0.0).coerceAtLeast(0.0)
        val wmoCode = current["weather_code"]?.jsonPrimitive?.intOrNull ?: 0
        val cloudCover = (current["cloud_cover"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 100)
        val pressure = safeDouble(current, "surface_pressure", 1013.0)
        val windSpeed = safeDouble(current, "wind_speed_10m", 0.0).coerceAtLeast(0.0)
        val windDir = current["wind_direction_10m"]?.jsonPrimitive?.intOrNull ?: 0
        val windGusts = safeDouble(current, "wind_gusts_10m", windSpeed).coerceAtLeast(0.0)
        val dewPoint = safeDouble(current, "dew_point_2m", temp - 2.0)
        val shortwave = safeDouble(current, "shortwave_radiation", 0.0).coerceAtLeast(0.0)
        val currentTimeIso = current["time"]?.jsonPrimitive?.content ?: ""

        val hourlyList = mutableListOf<HourlyForecastItem>()
        if (hourlyObj != null) {
            val times = hourlyObj["time"]?.jsonArray ?: JsonArray(emptyList())
            val temps = hourlyObj["temperature_2m"]?.jsonArray
            val probs = hourlyObj["precipitation_probability"]?.jsonArray
            val precips = hourlyObj["precipitation"]?.jsonArray
            val codes = hourlyObj["weather_code"]?.jsonArray
            val winds = hourlyObj["wind_speed_10m"]?.jsonArray
            val days = hourlyObj["is_day"]?.jsonArray

            val startIndex = times.indexOfFirst {
                it.jsonPrimitive.content >= currentTimeIso.take(13)
            }.coerceAtLeast(0)

            val endIndex = (startIndex + 24).coerceAtMost(times.size)
            for (i in startIndex until endIndex) {
                val tIso = times[i].jsonPrimitive.content
                val hLabel = if (tIso.length >= 16) tIso.substring(11, 16) else tIso
                hourlyList.add(
                    HourlyForecastItem(
                        timeIso = tIso,
                        hourLabel = hLabel,
                        temperature = temps?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: temp,
                        weatherCode = codes?.getOrNull(i)?.jsonPrimitive?.intOrNull ?: 0,
                        precipProbability = (probs?.getOrNull(i)?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 100),
                        precipMm = (precips?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: 0.0).coerceAtLeast(0.0),
                        windSpeedMs = (winds?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: 0.0).coerceAtLeast(0.0),
                        isDay = (days?.getOrNull(i)?.jsonPrimitive?.intOrNull ?: 1) == 1
                    )
                )
            }
        }

        val dailyList = mutableListOf<DailyForecastItem>()
        var todayMax = temp
        var todayMin = temp
        var sunriseStr = "07:00"
        var sunsetStr = "18:00"
        var uvMaxToday = 0.0

        if (dailyObj != null) {
            val dates = dailyObj["time"]?.jsonArray ?: JsonArray(emptyList())
            val codes = dailyObj["weather_code"]?.jsonArray
            val maxs = dailyObj["temperature_2m_max"]?.jsonArray
            val mins = dailyObj["temperature_2m_min"]?.jsonArray
            val sunrises = dailyObj["sunrise"]?.jsonArray
            val sunsets = dailyObj["sunset"]?.jsonArray
            val precipSums = dailyObj["precipitation_sum"]?.jsonArray
            val precipProbs = dailyObj["precipitation_probability_max"]?.jsonArray
            val uvs = dailyObj["uv_index_max"]?.jsonArray

            val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale("ru"))

            for (i in 0 until dates.size) {
                val dIso = dates[i].jsonPrimitive.content
                val label = when (i) {
                    0 -> "Сегодня"
                    1 -> "Завтра"
                    else -> runCatching {
                        LocalDate.parse(dIso).format(dayFmt).replaceFirstChar { it.uppercase() }
                    }.getOrDefault(dIso)
                }
                val sr = sunrises?.getOrNull(i)?.jsonPrimitive?.content?.takeLast(5) ?: "07:00"
                val ss = sunsets?.getOrNull(i)?.jsonPrimitive?.content?.takeLast(5) ?: "18:00"
                val mx = maxs?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: temp
                val mn = mins?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: temp

                if (i == 0) {
                    todayMax = mx
                    todayMin = mn
                    sunriseStr = sr
                    sunsetStr = ss
                    uvMaxToday = uvs?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: 0.0
                }

                dailyList.add(
                    DailyForecastItem(
                        dateIso = dIso,
                        dayLabel = label,
                        weatherCode = codes?.getOrNull(i)?.jsonPrimitive?.intOrNull ?: 0,
                        tempMax = mx,
                        tempMin = mn,
                        precipProbabilityMax = (precipProbs?.getOrNull(i)?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 100),
                        precipSumMm = (precipSums?.getOrNull(i)?.jsonPrimitive?.doubleOrNull ?: 0.0).coerceAtLeast(0.0),
                        sunrise = sr,
                        sunset = ss
                    )
                )
            }
        }

        val daylightLabel = runCatching {
            val srTime = LocalTime.parse(sunriseStr)
            val ssTime = LocalTime.parse(sunsetStr)
            val dur = Duration.between(srTime, ssTime)
            val h = dur.toHours()
            val m = dur.toMinutes() % 60
            "${h}ч ${m}м"
        }.getOrDefault("—")

        val next3h = hourlyList.take(3)
        val next3hPrecipMm = next3h.sumOf { it.precipMm }
        val next3hPrecipProb = next3h.maxOfOrNull { it.precipProbability } ?: 0
        val currentPrecipProb = hourlyList.firstOrNull()?.precipProbability ?: 0

        val iceRisk = WeatherCalculators.calculateIceRisk(
            tempC = temp,
            dewPointC = dewPoint,
            humidity = humidity,
            weatherCode = wmoCode,
            currentPrecipMm = precip,
            next3hPrecipMm = next3hPrecipMm,
            next3hPrecipProb = next3hPrecipProb
        )

        val isWetOrFoggy = precip > 0.0 ||
            wmoCode in listOf(45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 80, 81, 82, 85, 86) ||
            humidity >= 80

        val airCurr = air?.get("current")?.jsonObject
        val currentUv = airCurr?.get("uv_index")?.jsonPrimitive?.doubleOrNull ?: (if (isDay) uvMaxToday * 0.5 else 0.0)
        val airQualityInfo = if (airCurr != null || kzAir != null) {
            val euAqi = (airCurr?.get("european_aqi")?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
            val usAqi = (airCurr?.get("us_aqi")?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
            val pm25 = kzAir?.pm25 ?: airCurr?.let { safeDouble(it, "pm2_5", 0.0).coerceAtLeast(0.0) } ?: 0.0
            val pm10 = kzAir?.pm10 ?: airCurr?.let { safeDouble(it, "pm10", 0.0).coerceAtLeast(0.0) } ?: 0.0
            val no2 = kzAir?.no2 ?: airCurr?.let { safeDouble(it, "nitrogen_dioxide", 0.0).coerceAtLeast(0.0) } ?: 0.0
            val so2 = kzAir?.so2 ?: airCurr?.let { safeDouble(it, "sulphur_dioxide", 0.0).coerceAtLeast(0.0) } ?: 0.0
            val o3 = kzAir?.o3 ?: airCurr?.let { safeDouble(it, "ozone", 0.0).coerceAtLeast(0.0) } ?: 0.0
            val co = kzAir?.co ?: airCurr?.let { safeDouble(it, "carbon_monoxide", 0.0).coerceAtLeast(0.0) } ?: 0.0
            val dust = airCurr?.let { safeDouble(it, "dust", 0.0).coerceAtLeast(0.0) } ?: 0.0

            val sourceLabel = if (kzAir != null) {
                val distPart = if (kzAir.distanceKm >= 15.0) " ~${kzAir.distanceKm.toInt()} км" else ""
                val datePart = kzAir.latestDate?.let { ", $it" } ?: ""
                "Казгидромет (посты ${kzAir.cityEn}$distPart$datePart)"
            } else {
                "Open-Meteo CAMS"
            }

            WeatherCalculators.buildAirQuality(
                europeanAqi = euAqi,
                usAqi = usAqi,
                pm25 = pm25,
                pm10 = pm10,
                no2 = no2,
                so2 = so2,
                o3 = o3,
                co = co,
                dust = dust,
                h2s = kzAir?.h2s,
                nh3 = kzAir?.nh3,
                sourceLabel = sourceLabel,
                isWetOrFoggy = isWetOrFoggy
            )
        } else {
            null
        }

        val (gammaLevel, gammaStatus) = WeatherCalculators.classifyGamma(gamma?.microSvPerHour)
        val radiationInfo = RadiationInfo(
            gammaMicroSvPerHour = gamma?.microSvPerHour,
            sensorDistanceKm = gamma?.distanceKm,
            sensorCapturedAt = gamma?.capturedAt,
            sensorSource = gamma?.source ?: "Safecast Live",
            sensorStationName = gamma?.stationName,
            gammaStatusText = gammaStatus,
            gammaLevel = gammaLevel,
            solarRadiationWm2 = shortwave,
            uvIndex = currentUv.coerceAtLeast(0.0),
            uvCategory = WeatherCalculators.uvCategory(currentUv)
        )

        val nowLabel = runCatching {
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        }.getOrDefault("сейчас")

        val regionInfo = listOf(city.region, city.country).filter { it.isNotBlank() }.distinct().joinToString(", ")

        return WeatherSnapshot(
            cityName = city.name,
            regionInfo = regionInfo,
            latitude = city.latitude,
            longitude = city.longitude,
            updatedAtMillis = System.currentTimeMillis(),
            updatedTimeLabel = nowLabel,
            modelLabel = model.shortTitle,
            temperature = temp,
            apparentTemperature = apparent,
            tempMaxToday = todayMax,
            tempMinToday = todayMin,
            weatherCode = wmoCode,
            weatherDescription = WeatherCalculators.wmoDescription(wmoCode),
            isDay = isDay,
            precipitationMm = precip,
            rainMm = rain,
            snowfallCm = snow,
            currentPrecipProb = currentPrecipProb,
            humidity = humidity,
            dewPoint = dewPoint,
            windSpeedMs = windSpeed,
            windGustsMs = windGusts,
            windDirectionDeg = windDir,
            pressureHpa = pressure,
            cloudCover = cloudCover,
            sunrise = sunriseStr,
            sunset = sunsetStr,
            daylightLabel = daylightLabel,
            hourly = hourlyList,
            daily = dailyList,
            iceRisk = iceRisk,
            airQuality = airQualityInfo,
            radiation = radiationInfo
        )
    }
}

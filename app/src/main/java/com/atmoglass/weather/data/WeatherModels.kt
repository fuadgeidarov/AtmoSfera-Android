package com.atmoglass.weather.data

import kotlinx.serialization.Serializable

enum class WeatherModelOption(val apiParam: String?, val shortTitle: String, val description: String) {
    BEST_MATCH(null, "Авто (Лучшая)", "Автовыбор лучшей модели для региона (ECMWF + ICON)"),
    ECMWF_IFS("ecmwf_ifs025", "ECMWF IFS", "Европейский центр (высокая точность для Казахстана и РФ)"),
    ICON_GLOBAL("icon_global", "DWD ICON", "Немецкая метеослужба (сильна по ветру и холодным фронтам)")
}

@Serializable
data class SavedCity(
    val name: String,
    val region: String = "",
    val country: String = "",
    val latitude: Double,
    val longitude: Double
) {
    fun stableKey(): String = "${"%.3f".format(java.util.Locale.US, latitude)}_${"%.3f".format(java.util.Locale.US, longitude)}"
}

@Serializable
data class HourlyForecastItem(
    val timeIso: String,
    val hourLabel: String,
    val temperature: Double,
    val weatherCode: Int,
    val precipProbability: Int,
    val precipMm: Double,
    val windSpeedMs: Double,
    val isDay: Boolean
)

@Serializable
data class DailyForecastItem(
    val dateIso: String,
    val dayLabel: String,
    val weatherCode: Int,
    val tempMax: Double,
    val tempMin: Double,
    val precipProbabilityMax: Int,
    val precipSumMm: Double,
    val sunrise: String,
    val sunset: String
)

@Serializable
data class IceRiskAssessment(
    val percent: Int,
    val level: Int, // 0 = low, 1 = moderate, 2 = high, 3 = extreme
    val label: String,
    val reason: String
)

@Serializable
data class PollutantItem(
    val symbol: String,
    val name: String,
    val value: Double,
    val unit: String,
    val whoLimit: String,
    val mpcRatio: Double? = null,
    val level: Int, // 0 = good, 1 = moderate, 2 = high, 3 = hazardous
    val statusText: String,
    val description: String,
    val isGas: Boolean = true
)

@Serializable
data class AirQualityInfo(
    val europeanAqi: Int,
    val usAqi: Int,
    val level: Int, // 0..3
    val category: String,
    val advice: String,
    val gasesSafe: Boolean = true,
    val isDustDominated: Boolean = false,
    val gasesSummary: String = "Химические газы в норме",
    val sourceLabel: String = "Open-Meteo CAMS",
    val pollutants: List<PollutantItem>
)

@Serializable
data class RadiationInfo(
    val gammaMicroSvPerHour: Double?,
    val sensorDistanceKm: Double?,
    val sensorCapturedAt: String?,
    val sensorSource: String = "Safecast",
    val sensorStationName: String? = null,
    val gammaStatusText: String,
    val gammaLevel: Int, // 0 = normal, 1 = elevated, 2 = high, -1 = unavailable
    val solarRadiationWm2: Double,
    val uvIndex: Double,
    val uvCategory: String
)

@Serializable
data class WeatherSnapshot(
    val cityName: String,
    val regionInfo: String,
    val latitude: Double,
    val longitude: Double,
    val updatedAtMillis: Long,
    val updatedTimeLabel: String,
    val modelLabel: String,
    val temperature: Double,
    val apparentTemperature: Double,
    val tempMaxToday: Double,
    val tempMinToday: Double,
    val weatherCode: Int,
    val weatherDescription: String,
    val isDay: Boolean,
    val precipitationMm: Double,
    val rainMm: Double,
    val snowfallCm: Double,
    val currentPrecipProb: Int,
    val humidity: Int,
    val dewPoint: Double,
    val windSpeedMs: Double,
    val windGustsMs: Double,
    val windDirectionDeg: Int,
    val pressureHpa: Double,
    val cloudCover: Int,
    val sunrise: String,
    val sunset: String,
    val daylightLabel: String,
    val hourly: List<HourlyForecastItem>,
    val daily: List<DailyForecastItem>,
    val iceRisk: IceRiskAssessment,
    val airQuality: AirQualityInfo?,
    val radiation: RadiationInfo
)

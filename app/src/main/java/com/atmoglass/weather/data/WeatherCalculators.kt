package com.atmoglass.weather.data

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object WeatherCalculators {

    fun wmoDescription(code: Int): String = when (code) {
        0 -> "Ясно"
        1 -> "Преимущественно ясно"
        2 -> "Переменная облачность"
        3 -> "Пасмурно"
        45 -> "Туман"
        48 -> "Изморозь и туман"
        51 -> "Слабая морось"
        53 -> "Умеренная морось"
        55 -> "Сильная морось"
        56 -> "Ледяная морось"
        57 -> "Сильная ледяная морось"
        61 -> "Небольшой дождь"
        63 -> "Умеренный дождь"
        65 -> "Сильный дождь"
        66 -> "Ледяной дождь"
        67 -> "Сильный ледяной дождь"
        71 -> "Небольшой снег"
        73 -> "Умеренный снег"
        75 -> "Сильный снег"
        77 -> "Снежная крупа"
        80 -> "Небольшой ливень"
        81 -> "Умеренный ливень"
        82 -> "Сильный ливень"
        85 -> "Снежный заряд"
        86 -> "Сильный снегопад"
        95 -> "Гроза"
        96 -> "Гроза с небольшим градом"
        99 -> "Гроза с сильным градом"
        else -> "Облачно"
    }

    fun wmoEmoji(code: Int, isDay: Boolean = true): String = when (code) {
        0 -> if (isDay) "☀️" else "🌙"
        1, 2 -> if (isDay) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 61, 63, 80, 81 -> "🌧️"
        56, 57, 66, 67 -> "🧊"
        65, 82 -> "⛈️"
        71, 73, 75, 77, 85, 86 -> "🌨️"
        95, 96, 99 -> "🌩️"
        else -> "🌤️"
    }

    fun windDirectionLabel(deg: Int): String {
        val dirs = listOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")
        val idx = (((deg % 360) + 360) % 360 + 22.5).div(45.0).toInt() % 8
        return dirs[idx]
    }

    fun hpaToMmHg(hpa: Double): Int = (hpa * 0.750062).roundToInt()

    fun calculateIceRisk(
        tempC: Double,
        dewPointC: Double,
        humidity: Int,
        weatherCode: Int,
        currentPrecipMm: Double,
        next3hPrecipMm: Double,
        next3hPrecipProb: Int
    ): IceRiskAssessment {
        if (tempC > 4.0) {
            return IceRiskAssessment(
                percent = 0,
                level = 0,
                label = "Нет риска",
                reason = "Температура выше +4°C, образование гололёда маловероятно"
            )
        }

        if (weatherCode in listOf(56, 57, 66, 67)) {
            return IceRiskAssessment(
                percent = 95,
                level = 3,
                label = "Критический",
                reason = "Ледяной дождь или морось — мгновенное обледенение дорог"
            )
        }

        var score = 0
        val reasons = mutableListOf<String>()

        when {
            tempC in -5.0..1.5 -> {
                score += 35
                reasons.add("опасный переход через 0°C")
            }
            tempC in -12.0..-5.0 -> {
                score += 22
                reasons.add("отрицательная температура")
            }
            tempC in 1.5..4.0 -> {
                score += 12
                reasons.add("близко к нулю у поверхности")
            }
            else -> {
                score += 15
                reasons.add("сильный мороз")
            }
        }

        val hasWetSnowOrRain = weatherCode in listOf(51, 53, 55, 61, 63, 65, 71, 73, 75, 77, 80, 81, 82, 85, 86)
        when {
            currentPrecipMm >= 0.3 || (hasWetSnowOrRain && tempC <= 1.5) -> {
                score += 38
                reasons.add("текущие осадки при низкой T°")
            }
            next3hPrecipMm >= 0.3 || next3hPrecipProb >= 55 -> {
                score += 25
                reasons.add("ожидаются осадки в ближайшие часы")
            }
            next3hPrecipProb >= 30 -> {
                score += 12
            }
        }

        val dewSpread = abs(tempC - dewPointC)
        if (humidity >= 85 && dewSpread <= 2.5 && tempC <= 1.5) {
            score += 22
            reasons.add("высокая влажность и конденсация на дорогах")
        } else if (humidity >= 75 && tempC <= 0.5) {
            score += 12
            reasons.add("повышенная влажность при минусе")
        }

        if (weatherCode == 45 || weatherCode == 48) {
            score += 22
            reasons.add("туман/изморозь при низкой температуре")
        }

        val clamped = score.coerceIn(5, 95)
        val (level, label) = when {
            clamped >= 75 -> 3 to "Очень высокий"
            clamped >= 50 -> 2 to "Высокий"
            clamped >= 25 -> 1 to "Умеренный"
            else -> 0 to "Низкий"
        }

        val reasonText = if (reasons.isEmpty()) {
            "Сухо, но при минусовой температуре возможны локальные участки наледи"
        } else {
            reasons.joinToString(", ").replaceFirstChar { it.uppercase() }
        }

        return IceRiskAssessment(
            percent = clamped,
            level = level,
            label = label,
            reason = reasonText
        )
    }

    fun buildAirQuality(
        europeanAqi: Int,
        usAqi: Int,
        pm25: Double,
        pm10: Double,
        no2: Double,
        so2: Double,
        o3: Double,
        co: Double,
        dust: Double,
        h2s: Double? = null,
        nh3: Double? = null,
        sourceLabel: String = "Open-Meteo CAMS",
        isWetOrFoggy: Boolean = false
    ): AirQualityInfo {
        fun classify(value: Double, good: Double, mod: Double, high: Double): Pair<Int, String> = when {
            value <= good -> 0 to "Норма"
            value <= mod -> 1 to "Повышено"
            value <= high -> 2 to "Высокий"
            else -> 3 to "Опасно"
        }

        // Strict AirKZ / Kazakhstan MPC scale for H2S (MPC max single = 8.0 ug/m3):
        // 0..1.9 => Green (Норма), 2.0..3.9 => Yellow (Повышен), 4.0..7.9 => Orange (Высокий), >= 8.0 => Red (Превышение ПДК)
        val h2sPair: Pair<Int, String>? = h2s?.let { v ->
            when {
                v < 2.0 -> 0 to "Норма"
                v < 4.0 -> 1 to "Повышен"
                v < 8.0 -> 2 to "Высокий"
                else -> 3 to "Превышение ПДК"
            }
        }
        val nh3Pair: Pair<Int, String>? = nh3?.let { classify(it, 40.0, 100.0, 200.0) }

        val (pm25L, pm25S) = classify(pm25, 15.0, 25.0, 50.0)
        val (pm10L, pm10S) = classify(pm10, 45.0, 75.0, 120.0)
        val (no2L, no2S) = classify(no2, 25.0, 60.0, 120.0)
        val (so2L, so2S) = classify(so2, 40.0, 100.0, 200.0)
        val (o3L, o3S) = classify(o3, 100.0, 140.0, 180.0)
        val (coL, coS) = classify(co, 4000.0, 7000.0, 10000.0)
        val (dustL, dustS) = classify(dust, 30.0, 80.0, 150.0)

        val h2sL = h2sPair?.first ?: 0
        val nh3L = nh3Pair?.first ?: 0

        val maxGasLevel = maxOf(h2sL, nh3L, no2L, so2L, o3L, coL)
        val maxPmLevel = maxOf(pm25L, pm10L)
        val gasesSafe = maxGasLevel == 0
        val isDustDominated = gasesSafe && dust >= 45.0 && (pm10 >= 50.0 || europeanAqi >= 50) && pm25 < 35.0

        val elevatedGases = mutableListOf<String>()
        if (h2s != null && h2sL > 0) {
            val ratio = h2s / 8.0
            elevatedGases.add("H₂S ${String.format("%.1f", h2s)} мкг/м³ (${String.format("%.2f", ratio)} ПДК)")
        }
        if (no2L > 0) elevatedGases.add("NO₂ ${String.format("%.1f", no2)}")
        if (so2L > 0) elevatedGases.add("SO₂ ${String.format("%.1f", so2)}")
        if (o3L > 0) elevatedGases.add("O₃ ${String.format("%.1f", o3)}")
        if (coL > 0) elevatedGases.add("CO ${String.format("%.0f", co)}")
        if (nh3 != null && nh3L > 0) elevatedGases.add("NH₃ ${String.format("%.1f", nh3)}")

        val gasesSummary = when {
            maxGasLevel == 0 -> "Химические газы (H₂S, NO₂, SO₂, O₃, CO) в норме ✓"
            elevatedGases.isNotEmpty() -> "⚠️ Повышены газы: ${elevatedGases.joinToString(", ")}"
            else -> "⚠️ Зафиксировано повышение газовых примесей"
        }

        val aqiBaseLevel = when {
            europeanAqi <= 25 -> 0
            europeanAqi <= 50 -> 1
            europeanAqi <= 80 -> 2
            else -> 3
        }

        // Overall level MUST reflect the worst real gas or particle hazard (never green if H2S or PM2.5 is elevated!)
        val overallLevel = when {
            maxGasLevel > 0 -> maxOf(maxGasLevel, aqiBaseLevel, maxPmLevel)
            isDustDominated && isWetOrFoggy -> maxOf(1, pm25L)
            isDustDominated -> maxOf(if (europeanAqi > 80) 2 else 1, pm25L)
            else -> maxOf(aqiBaseLevel, maxPmLevel)
        }

        val (category, advice) = when {
            h2s != null && h2sL >= 2 -> {
                val ratio = h2s / 8.0
                val cat = if (h2sL >= 3) "Превышение ПДК (H₂S)" else "Высокий уровень (H₂S)"
                cat to "Зафиксирован высокий уровень сероводорода (${String.format("%.1f", h2s)} мкг/м³, ${String.format("%.2f", ratio)} ПДК). Закройте окна и ограничьте прогулки."
            }
            h2s != null && h2sL == 1 -> {
                val ratio = h2s / 8.0
                "Повышен (H₂S)" to "Повышенный уровень сероводорода (${String.format("%.1f", h2s)} мкг/м³, ${String.format("%.2f", ratio)} ПДК). Чувствительным людям лучше ограничить нагрузки на улице."
            }
            maxGasLevel >= 2 -> "Высокое загрязнение" to "Превышены безопасные концентрации химических газов. Избегайте длительного пребывания на улице."
            isDustDominated && isWetOrFoggy -> "Степная пыль (модель)" to "Химические газы в норме. Повышение индекса вызвано модельным прогнозом степной пыли (CAMS), при дожде/тумане пыль оседает."
            isDustDominated -> "Природная пыль" to "Химические газы в норме. Повышение индекса вызвано природной степной пылью, а не химическими выбросами."
            overallLevel == 0 -> "Хорошее" to "Воздух чистый, все измеряемые показатели в пределах нормы."
            overallLevel == 1 -> "Умеренное" to "Есть умеренное повышение частиц или газов. Чувствительным группам стоит сократить долгие нагрузки на улице."
            overallLevel == 2 -> "Загрязнённый" to "Повышенный уровень загрязнения воздуха. Рекомендуется сократить активность на улице и использовать очиститель дома."
            else -> "Опасное" to "Высокий уровень загрязнения воздуха! Закройте окна и ограничьте выход на улицу."
        }

        val pm25Desc = if (isDustDominated) {
            "Мелкие частицы ≤ 2.5 мкм. В данном регионе сейчас в основном связаны с природной пылью."
        } else {
            "Мелкодисперсные частицы от ТЭЦ, отопления, выхлопов и пыли. Проникают глубоко в лёгкие."
        }

        val pm10Desc = if (isDustDominated) {
            "Крупная взвешенная пыль (≤ 10 мкм) — преимущественно природная степная пыль. При дожде и тумане оседает."
        } else {
            "Дорожная, строительная и природная пыль. Раздражает слизистые глаз, носа и дыхательных путей."
        }

        val pollutants = mutableListOf<PollutantItem>()

        if (h2s != null && h2sPair != null) {
            pollutants.add(
                PollutantItem(
                    symbol = "H₂S",
                    name = "Сероводород (хим. газ)",
                    value = h2s,
                    unit = "мкг/м³",
                    whoLimit = "ПДК м.р. РК: 8 мкг/м³ (шкала AirKZ)",
                    mpcRatio = h2s / 8.0,
                    level = h2sPair.first,
                    statusText = h2sPair.second,
                    description = "Токсичный газ с запахом тухлых яиц от нефтегазовой промышленности, канализации и ТЭЦ. Раздражает глаза и дыхательные пути, вызывает головную боль.",
                    isGas = true
                )
            )
        }

        pollutants.addAll(
            listOf(
                PollutantItem(
                    symbol = "NO₂",
                    name = "Диоксид азота (хим. газ)",
                    value = no2,
                    unit = "мкг/м³",
                    whoLimit = "Норма ВОЗ: ≤ 25 мкг/м³ (ПДК РК: 200)",
                    mpcRatio = no2 / 200.0,
                    level = no2L,
                    statusText = no2S,
                    description = "Газ от автотранспорта и сжигания топлива. Вызывает раздражение дыхательных путей.",
                    isGas = true
                ),
                PollutantItem(
                    symbol = "SO₂",
                    name = "Диоксид серы (хим. газ)",
                    value = so2,
                    unit = "мкг/м³",
                    whoLimit = "Норма ВОЗ: ≤ 40 мкг/м³ (ПДК РК: 500)",
                    mpcRatio = so2 / 500.0,
                    level = so2L,
                    statusText = so2S,
                    description = "Выделяется при сжигании угля, мазута и на промпредприятиях.",
                    isGas = true
                ),
                PollutantItem(
                    symbol = "PM2.5",
                    name = "Мелкая пыль (≤ 2.5 мкм)",
                    value = pm25,
                    unit = "мкг/м³",
                    whoLimit = "Норма ВОЗ: ≤ 15 мкг/м³ (ПДК РК: 35)",
                    mpcRatio = pm25 / 35.0,
                    level = pm25L,
                    statusText = pm25S,
                    description = pm25Desc,
                    isGas = false
                ),
                PollutantItem(
                    symbol = "PM10",
                    name = "Крупная пыль (≤ 10 мкм)",
                    value = pm10,
                    unit = "мкг/м³",
                    whoLimit = "Норма ВОЗ: ≤ 45 мкг/м³ (ПДК РК: 60)",
                    mpcRatio = pm10 / 60.0,
                    level = pm10L,
                    statusText = pm10S,
                    description = pm10Desc,
                    isGas = false
                ),
                PollutantItem(
                    symbol = "O₃",
                    name = "Приземный озон (газ)",
                    value = o3,
                    unit = "мкг/м³",
                    whoLimit = "Норма ВОЗ: ≤ 100 мкг/м³ (ПДК РК: 160)",
                    mpcRatio = o3 / 160.0,
                    level = o3L,
                    statusText = o3S,
                    description = "Образуется под действием солнца. В высоких концентрациях снижает функцию лёгких.",
                    isGas = true
                ),
                PollutantItem(
                    symbol = "CO",
                    name = "Угарный газ (хим. газ)",
                    value = co,
                    unit = "мкг/м³",
                    whoLimit = "Норма ВОЗ: ≤ 4000 мкг/м³ (ПДК РК: 5000)",
                    mpcRatio = co / 5000.0,
                    level = coL,
                    statusText = coS,
                    description = "Продукт неполного сгорания топлива. Снижает перенос кислорода в крови.",
                    isGas = true
                ),
                PollutantItem(
                    symbol = "Dust",
                    name = "Природная степная пыль",
                    value = dust,
                    unit = "мкг/м³",
                    whoLimit = "Комфорт: ≤ 30 мкг/м³",
                    level = dustL,
                    statusText = if (isWetOrFoggy && dustL >= 2) "Модель (при дожде ниже)" else dustS,
                    description = "Природная минеральная пыль (прогноз модели CAMS с сеткой ~40 км). Не является химическим загрязнением; при осадках и высокой влажности быстро оседает.",
                    isGas = false
                )
            )
        )

        if (nh3 != null && nh3Pair != null) {
            pollutants.add(
                PollutantItem(
                    symbol = "NH₃",
                    name = "Аммиак (хим. газ)",
                    value = nh3,
                    unit = "мкг/м³",
                    whoLimit = "ПДК м.р. РК: 200 мкг/м³",
                    mpcRatio = nh3 / 200.0,
                    level = nh3Pair.first,
                    statusText = nh3Pair.second,
                    description = "Промышленный газ с резким запахом (производство удобрений, сточные воды). Раздражает слизистые.",
                    isGas = true
                )
            )
        }

        return AirQualityInfo(
            europeanAqi = europeanAqi,
            usAqi = usAqi,
            level = overallLevel,
            category = category,
            advice = advice,
            gasesSafe = gasesSafe,
            isDustDominated = isDustDominated,
            gasesSummary = gasesSummary,
            sourceLabel = sourceLabel,
            pollutants = pollutants
        )
    }

    fun uvCategory(uv: Double): String = when {
        uv < 3.0 -> "Низкий"
        uv < 6.0 -> "Умеренный"
        uv < 8.0 -> "Высокий"
        uv < 11.0 -> "Очень высокий"
        else -> "Экстремальный"
    }

    fun classifyGamma(uSvPerHour: Double?): Pair<Int, String> {
        if (uSvPerHour == null) return -1 to "Нет датчика рядом"
        return when {
            uSvPerHour <= 0.20 -> 0 to "Естественная норма"
            uSvPerHour <= 0.30 -> 0 to "В пределах нормы"
            uSvPerHour <= 0.60 -> 1 to "Повышенный фон"
            else -> 2 to "Опасный уровень"
        }
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}

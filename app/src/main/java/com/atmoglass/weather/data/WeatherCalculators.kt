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
        isWetOrFoggy: Boolean = false
    ): AirQualityInfo {
        fun classify(value: Double, good: Double, mod: Double, high: Double): Pair<Int, String> = when {
            value <= good -> 0 to "Норма"
            value <= mod -> 1 to "Умеренно"
            value <= high -> 2 to "Повышено"
            else -> 3 to "Опасно"
        }

        val (pm25L, pm25S) = classify(pm25, 15.0, 25.0, 50.0)
        val (pm10L, pm10S) = classify(pm10, 45.0, 75.0, 120.0)
        val (no2L, no2S) = classify(no2, 25.0, 60.0, 120.0)
        val (so2L, so2S) = classify(so2, 40.0, 100.0, 200.0)
        val (o3L, o3S) = classify(o3, 100.0, 140.0, 180.0)
        val (coL, coS) = classify(co, 4000.0, 7000.0, 10000.0)
        val (dustL, dustS) = classify(dust, 30.0, 80.0, 150.0)

        // Separate chemical gases from natural mineral/steppe dust
        val maxGasLevel = maxOf(no2L, so2L, o3L, coL)
        val gasesSafe = maxGasLevel == 0
        val isDustDominated = gasesSafe && dust >= 45.0 && (pm10 >= 50.0 || europeanAqi >= 50)

        val gasesSummary = when (maxGasLevel) {
            0 -> "Химические газы (NO₂, SO₂, O₃, CO) в норме ✓"
            1 -> "Небольшое повышение газовых примесей"
            else -> "Зафиксировано повышение газовых загрязнителей"
        }

        val (level, category, advice) = when {
            // If gases are clean and elevated AQI comes purely from CAMS steppe dust model:
            isDustDominated && isWetOrFoggy -> Triple(
                1,
                "Степная пыль (модель)",
                "Химические газы (NO₂, SO₂, CO, O₃) в норме. Индекс AQI повышен из-за модельного прогноза природной пыли (CAMS), но при дожде/тумане пыль оседает."
            )
            isDustDominated -> Triple(
                if (europeanAqi > 80) 2 else 1,
                "Природная пыль",
                "Химические газы (NO₂, SO₂, CO, O₃) в норме. Повышение AQI вызвано природной степной/минеральной пылью (модель CAMS), а не выбросами химикатов."
            )
            europeanAqi <= 20 -> Triple(0, "Отличное", "Воздух чистый. Идеально для прогулок и спорта на улице.")
            europeanAqi <= 40 -> Triple(0, "Хорошее", "Качество воздуха хорошее, рисков для здоровья нет.")
            europeanAqi <= 60 -> Triple(1, "Умеренное", "Приемлемо для большинства людей; чувствительным группам лучше ограничить долгие нагрузки.")
            europeanAqi <= 80 -> Triple(2, "Загрязнённый", "Рекомендуется сократить интенсивные нагрузки на улице и проветривать через фильтр.")
            europeanAqi <= 100 -> Triple(3, "Плохое", "Неблагоприятно для дыхательных путей. Рекомендуется очиститель воздуха дома.")
            else -> Triple(3, "Очень плохое", "Высокий уровень загрязнения воздуха! Ограничьте пребывание на улице.")
        }

        val pm25Desc = if (isDustDominated) {
            "Мелкие частицы ≤ 2.5 мкм. В данном регионе сейчас в основном связаны с природной пылью, а не с химическими выбросами."
        } else {
            "Мелкодисперсные частицы от ТЭЦ, печного отопления, выхлопов и пыли. Проникают глубоко в лёгкие."
        }

        val pm10Desc = if (isDustDominated) {
            "Крупная взвешенная пыль (≤ 10 мкм) — преимущественно природная степная/песчаная пыль по модели CAMS. При дожде и тумане быстро прибивается к земле."
        } else {
            "Дорожная, строительная и природная пыль, пыльца. Раздражает слизистые глаз, носа и верхних дыхательных путей."
        }

        val pollutants = listOf(
            PollutantItem(
                symbol = "NO₂",
                name = "Диоксид азота (хим. газ)",
                value = no2,
                unit = "мкг/м³",
                whoLimit = "Норма ВОЗ: ≤ 25 мкг/м³",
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
                whoLimit = "Норма ВОЗ: ≤ 40 мкг/м³",
                level = so2L,
                statusText = so2S,
                description = "Выделяется при сжигании угля, мазута и на промпредприятиях.",
                isGas = true
            ),
            PollutantItem(
                symbol = "O₃",
                name = "Приземный озон (газ)",
                value = o3,
                unit = "мкг/м³",
                whoLimit = "Норма ВОЗ: ≤ 100 мкг/м³",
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
                whoLimit = "Норма ВОЗ: ≤ 4000 мкг/м³",
                level = coL,
                statusText = coS,
                description = "Продукт неполного сгорания топлива. Снижает перенос кислорода в крови.",
                isGas = true
            ),
            PollutantItem(
                symbol = "PM2.5",
                name = "Мелкая пыль (≤ 2.5 мкм)",
                value = pm25,
                unit = "мкг/м³",
                whoLimit = "Норма ВОЗ: ≤ 15 мкг/м³",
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
                whoLimit = "Норма ВОЗ: ≤ 45 мкг/м³",
                level = pm10L,
                statusText = pm10S,
                description = pm10Desc,
                isGas = false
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

        return AirQualityInfo(
            europeanAqi = europeanAqi,
            usAqi = usAqi,
            level = level,
            category = category,
            advice = advice,
            gasesSafe = gasesSafe,
            isDustDominated = isDustDominated,
            gasesSummary = gasesSummary,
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

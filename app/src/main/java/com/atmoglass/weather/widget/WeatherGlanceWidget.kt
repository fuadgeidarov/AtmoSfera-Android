package com.atmoglass.weather.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.atmoglass.weather.MainActivity
import com.atmoglass.weather.data.WeatherCalculators
import com.atmoglass.weather.data.WeatherPrefs
import com.atmoglass.weather.data.WeatherRepository
import com.atmoglass.weather.data.WeatherSnapshot
import kotlin.math.roundToInt

class WeatherGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = WeatherPrefs(context)
        val snapshot = prefs.getCachedSnapshot()

        provideContent {
            WidgetContent(snapshot)
        }
    }

    @Composable
    private fun WidgetContent(snapshot: WeatherSnapshot?) {
        val bgColor = Color(0xEE0F172A)
        val primaryText = ColorProvider(Color(0xFFF8FAFC))
        val secondaryText = ColorProvider(Color(0xFFCBD5E1))
        val skyAccent = ColorProvider(Color(0xFF38BDF8))
        val amberAccent = ColorProvider(Color(0xFFFBBF24))
        val emeraldAccent = ColorProvider(Color(0xFF34D399))

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(22.dp)
                .background(bgColor)
                .clickable(actionStartActivity<MainActivity>())
                .padding(14.dp)
        ) {
            if (snapshot == null) {
                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "АтмоСфера",
                        style = TextStyle(color = primaryText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    )
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        text = "Нажмите для загрузки прогноза ↻",
                        style = TextStyle(color = skyAccent, fontSize = 12.sp),
                        modifier = GlanceModifier.clickable(actionRunCallback<RefreshWidgetAction>())
                    )
                }
            } else {
                // Top Row: City + Temp + Status badges
                Row(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = "${snapshot.cityName} • ${snapshot.updatedTimeLabel}",
                            style = TextStyle(color = secondaryText, fontSize = 11.sp),
                            maxLines = 1
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${snapshot.temperature.roundToInt()}° ",
                                style = TextStyle(color = primaryText, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = WeatherCalculators.wmoEmoji(snapshot.weatherCode, snapshot.isDay),
                                style = TextStyle(fontSize = 24.sp)
                            )
                        }
                        Text(
                            text = "${snapshot.weatherDescription} • Ощущ. ${snapshot.apparentTemperature.roundToInt()}°",
                            style = TextStyle(color = secondaryText, fontSize = 11.sp),
                            maxLines = 1
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "↻ Обновить",
                            style = TextStyle(color = skyAccent, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            modifier = GlanceModifier
                                .clickable(actionRunCallback<RefreshWidgetAction>())
                                .padding(bottom = 4.dp)
                        )
                        Text(
                            text = "❄️ Гололёд ${snapshot.iceRisk.percent}%",
                            style = TextStyle(
                                color = if (snapshot.iceRisk.level >= 2) amberAccent else secondaryText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        val h2sItem = snapshot.airQuality?.pollutants?.firstOrNull { it.symbol == "H₂S" && it.level >= 1 }
                        val aqiBadge = when {
                            h2sItem != null -> "⚠️ H₂S ${String.format("%.1f", h2sItem.value)}"
                            snapshot.airQuality == null -> "AQI —"
                            snapshot.airQuality.isDustDominated -> "Газы ✓ (пыль)"
                            else -> "AQI ${snapshot.airQuality.europeanAqi}"
                        }
                        val badgeColor = if (h2sItem != null || (snapshot.airQuality?.level ?: 0) >= 2) amberAccent else emeraldAccent
                        val radText = snapshot.radiation.gammaMicroSvPerHour?.let {
                            String.format("%.2f мкЗв/ч", it)
                        } ?: "☢️ —"
                        Text(
                            text = "$aqiBadge • $radText",
                            style = TextStyle(color = badgeColor, fontSize = 11.sp)
                        )
                    }
                }

                // Bottom Row: Wind, Humidity, Sunrise/Sunset
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "💨 ${String.format("%.1f", snapshot.windSpeedMs)} м/с",
                        style = TextStyle(color = secondaryText, fontSize = 11.sp)
                    )
                    Spacer(GlanceModifier.defaultWeight())
                    Text(
                        text = "💧 ${snapshot.humidity}%",
                        style = TextStyle(color = secondaryText, fontSize = 11.sp)
                    )
                    Spacer(GlanceModifier.defaultWeight())
                    Text(
                        text = "🌅 ${snapshot.sunrise}/${snapshot.sunset}",
                        style = TextStyle(color = secondaryText, fontSize = 11.sp)
                    )
                }
            }
        }
    }

    companion object {
        suspend fun refreshAllWidgets(context: Context) {
            runCatching { WeatherGlanceWidget().updateAll(context) }
        }
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val prefs = WeatherPrefs(context)
        val repo = WeatherRepository()
        val city = prefs.getSelectedCity()
        val result = repo.fetchWeather(city, prefs.getSelectedModel())
        result.onSuccess { snapshot ->
            prefs.saveCitySnapshot(city.stableKey(), snapshot, isActiveCity = true)
        }
        WeatherGlanceWidget().updateAll(context)
    }
}

class WeatherGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeatherGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherWidgetWorker.schedule(context)
    }
}

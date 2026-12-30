package com.atmoglass.weather.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atmoglass.weather.data.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val GlassSurface = Color(0x18FFFFFF)
private val GlassBorder = Color(0x2BFFFFFF)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextSecondary = Color(0xFFB8C4D8)
private val AccentSky = Color(0xFF38BDF8)
private val AccentEmerald = Color(0xFF34D399)
private val AccentAmber = Color(0xFFFBBF24)
private val AccentOrange = Color(0xFFFB923C)
private val AccentRed = Color(0xFFF87171)

private fun levelColor(level: Int): Color = when (level) {
    0 -> AccentEmerald
    1 -> AccentAmber
    2 -> AccentOrange
    3 -> AccentRed
    else -> TextSecondary
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AtmosphericGlassScreen(
    uiState: WeatherUiState,
    onRefresh: () -> Unit,
    onRequestLocation: () -> Unit,
    onPageSelected: (Int) -> Unit,
    onAddOrSelectCity: (SavedCity) -> Unit,
    onRemoveCity: (Int) -> Unit,
    onSelectModel: (WeatherModelOption) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onPinWidgetClick: () -> Unit
) {
    var showCitySheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showPollutantsSheet by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = uiState.selectedIndex.coerceIn(0, uiState.savedCities.lastIndex.coerceAtLeast(0)),
        pageCount = { uiState.savedCities.size }
    )

    // Sync user swipe -> ViewModel
    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != uiState.selectedIndex && pagerState.settledPage in uiState.savedCities.indices) {
            onPageSelected(pagerState.settledPage)
        }
    }

    // Sync ViewModel selection (e.g. adding/selecting city in sheet) -> Pager
    LaunchedEffect(uiState.selectedIndex, uiState.savedCities.size) {
        val target = uiState.selectedIndex.coerceIn(0, uiState.savedCities.lastIndex.coerceAtLeast(0))
        if (pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    val activeCity = uiState.activeCity
    val activeSnapshot = uiState.snapshotsByKey[activeCity.stableKey()]
    val activeIsLoading = activeCity.stableKey() in uiState.loadingKeys

    val bgBrush = remember(activeSnapshot?.weatherCode, activeSnapshot?.isDay) {
        when {
            activeSnapshot == null -> Brush.verticalGradient(listOf(Color(0xFF0F172A), Color(0xFF1E1B4B), Color(0xFF090D1A)))
            !activeSnapshot.isDay -> Brush.verticalGradient(listOf(Color(0xFF090E1E), Color(0xFF16133B), Color(0xFF070A14)))
            activeSnapshot.weatherCode in listOf(71, 73, 75, 77, 85, 86, 56, 57, 66, 67) ->
                Brush.verticalGradient(listOf(Color(0xFF162440), Color(0xFF1E293B), Color(0xFF0B1120)))
            activeSnapshot.weatherCode in listOf(61, 63, 65, 80, 81, 82, 95, 96, 99) ->
                Brush.verticalGradient(listOf(Color(0xFF111C33), Color(0xFF1E2547), Color(0xFF0B1120)))
            else -> Brush.verticalGradient(listOf(Color(0xFF0F254A), Color(0xFF1B1F4B), Color(0xFF0B1120)))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Fixed Top Header Bar
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            TopHeaderBar(
                cityName = activeCity.name,
                updatedLabel = activeSnapshot?.updatedTimeLabel ?: "—",
                modelLabel = uiState.selectedModel.shortTitle,
                isLoading = activeIsLoading,
                onCityClick = { showCitySheet = true },
                onLocationClick = onRequestLocation,
                onWidgetClick = onPinWidgetClick,
                onModelClick = { showModelSheet = true },
                onRefreshClick = onRefresh
            )
        }

        // Page indicator dots for swiping between cities
        if (uiState.savedCities.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                uiState.savedCities.forEachIndexed { idx, _ ->
                    val selected = idx == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(if (selected) 18.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (selected) AccentSky else Color.White.copy(alpha = 0.28f))
                            .clickable {
                                coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                            }
                    )
                }
            }
        }

        // Swipeable HorizontalPager across saved cities
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { pageIdx ->
            val city = uiState.savedCities.getOrNull(pageIdx) ?: return@HorizontalPager
            val cityKey = city.stableKey()
            val snapshot = uiState.snapshotsByKey[cityKey]
            val errorMsg = uiState.errorsByKey[cityKey]

            CityWeatherPage(
                city = city,
                snapshot = snapshot,
                errorMessage = errorMsg,
                onOpenPollutants = { showPollutantsSheet = true }
            )
        }
    }

    // City Manager & Search Bottom Sheet
    if (showCitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showCitySheet = false },
            containerColor = Color(0xFF111827),
            contentColor = TextPrimary
        ) {
            CityManagerSheetContent(
                savedCities = uiState.savedCities,
                selectedIndex = uiState.selectedIndex,
                snapshotsByKey = uiState.snapshotsByKey,
                query = uiState.searchQuery,
                results = uiState.searchResults,
                isSearching = uiState.isSearching,
                onQueryChange = onSearchQueryChanged,
                onSelectSavedIndex = { idx ->
                    onPageSelected(idx)
                    coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                    showCitySheet = false
                },
                onRemoveCity = onRemoveCity,
                onAddOrSelectCity = { city ->
                    onAddOrSelectCity(city)
                    showCitySheet = false
                }
            )
        }
    }

    // Weather Model Selector Sheet
    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            containerColor = Color(0xFF111827),
            contentColor = TextPrimary
        ) {
            ModelSelectorSheetContent(
                selected = uiState.selectedModel,
                onSelect = {
                    onSelectModel(it)
                    showModelSheet = false
                }
            )
        }
    }

    // Detailed Pollutants Sheet
    if (showPollutantsSheet && activeSnapshot?.airQuality != null) {
        ModalBottomSheet(
            onDismissRequest = { showPollutantsSheet = false },
            containerColor = Color(0xFF111827),
            contentColor = TextPrimary
        ) {
            PollutantsDetailSheetContent(
                airQuality = activeSnapshot.airQuality,
                onClose = { showPollutantsSheet = false }
            )
        }
    }
}

@Composable
private fun CityWeatherPage(
    city: SavedCity,
    snapshot: WeatherSnapshot?,
    errorMessage: String?,
    onOpenPollutants: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (errorMessage != null) {
            item {
                GlassCard(
                    tint = AccentRed.copy(alpha = 0.16f),
                    borderColor = AccentRed.copy(alpha = 0.4f)
                ) {
                    Text(text = errorMessage, color = Color(0xFFFECACA), fontSize = 13.sp)
                }
            }
        }

        if (snapshot == null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = AccentSky)
                        Spacer(Modifier.height(12.dp))
                        Text("Загружаем прогноз для ${city.name}…", color = TextSecondary, fontSize = 14.sp)
                    }
                }
            }
        } else {
            item { HeroWeatherSection(snapshot) }
            item { HourlyForecastCard(snapshot) }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IceRiskCard(snapshot.iceRisk, Modifier.weight(1f))
                    RadiationCard(snapshot.radiation, Modifier.weight(1f))
                }
            }
            snapshot.airQuality?.let { aqi ->
                item {
                    AirQualityCard(
                        airQuality = aqi,
                        onDetailsClick = onOpenPollutants
                    )
                }
            }
            // Separate UV & Solar Radiation section
            item { UvAndSolarCard(snapshot.radiation) }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WindCard(snapshot, Modifier.weight(1f))
                    HumidityCard(snapshot, Modifier.weight(1f))
                    SunCard(snapshot, Modifier.weight(1f))
                }
            }
            item { ExtraAtmosphereRow(snapshot) }
            item { DailyForecastCard(snapshot.daily) }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "АтмоСфера",
                        color = TextPrimary.copy(alpha = 0.9f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Модель: ${snapshot.modelLabel} • Воздух: Казгидромет / CAMS • Гейгер: Safecast / GMCMap",
                        color = TextSecondary.copy(alpha = 0.65f),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    tint: Color = GlassSurface,
    borderColor: Color = GlassBorder,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(tint)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        content = content
    )
}

@Composable
private fun TopHeaderBar(
    cityName: String,
    updatedLabel: String,
    modelLabel: String,
    isLoading: Boolean,
    onCityClick: () -> Unit,
    onLocationClick: () -> Unit,
    onWidgetClick: () -> Unit,
    onModelClick: () -> Unit,
    onRefreshClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onCityClick)
                .padding(vertical = 4.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = AccentSky, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Column {
                Text(
                    text = "$cityName ▾",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Обновл. $updatedLabel • $modelLabel",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallGlassIconButton(onClick = onLocationClick) {
                Icon(Icons.Rounded.MyLocation, contentDescription = "GPS", tint = TextPrimary, modifier = Modifier.size(17.dp))
            }
            SmallGlassIconButton(onClick = onWidgetClick) {
                Icon(Icons.Rounded.Widgets, contentDescription = "Виджет", tint = AccentSky, modifier = Modifier.size(17.dp))
            }
            SmallGlassIconButton(onClick = onModelClick) {
                Icon(Icons.Rounded.Tune, contentDescription = "Модель", tint = TextPrimary, modifier = Modifier.size(17.dp))
            }
            SmallGlassIconButton(onClick = onRefreshClick) {
                if (isLoading) {
                    CircularProgressIndicator(color = AccentSky, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Обновить", tint = TextPrimary, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun SmallGlassIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(GlassSurface)
            .border(1.dp, GlassBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun HeroWeatherSection(s: WeatherSnapshot) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = WeatherCalculators.wmoEmoji(s.weatherCode, s.isDay),
                fontSize = 48.sp
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "${s.temperature.roundToInt()}°",
                color = TextPrimary,
                fontSize = 72.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-2).sp
            )
        }
        Text(
            text = "${s.weatherDescription} • Ощущается как ${s.apparentTemperature.roundToInt()}°",
            color = TextPrimary.copy(alpha = 0.9f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Макс: ${s.tempMaxToday.roundToInt()}°  •  Мин: ${s.tempMinToday.roundToInt()}°  •  Осадки: ${String.format("%.1f", s.precipitationMm)} мм/ч",
            color = TextSecondary,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun HourlyForecastCard(s: WeatherSnapshot) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ОСАДКИ И ПРОГНОЗ ПО ЧАСАМ",
                color = TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "Вероятность сейчас: ${s.currentPrecipProb}%",
                color = AccentSky,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(s.hourly) { item ->
                Column(
                    modifier = Modifier
                        .width(62.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(item.hourLabel, color = TextSecondary, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(WeatherCalculators.wmoEmoji(item.weatherCode, item.isDay), fontSize = 20.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${item.temperature.roundToInt()}°",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (item.precipMm >= 0.1) "${String.format("%.1f", item.precipMm)}мм" else "${item.precipProbability}%",
                        color = if (item.precipProbability >= 40 || item.precipMm >= 0.1) AccentSky else TextSecondary.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun IceRiskCard(ice: IceRiskAssessment, modifier: Modifier = Modifier) {
    val accent = levelColor(ice.level)
    GlassCard(
        modifier = modifier,
        tint = accent.copy(alpha = 0.13f),
        borderColor = accent.copy(alpha = 0.35f)
    ) {
        Text("❄️ ГОЛОЛЁД", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "${ice.percent}% • ${ice.label}",
            color = accent,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = ice.reason,
            color = TextPrimary.copy(alpha = 0.85f),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RadiationCard(rad: RadiationInfo, modifier: Modifier = Modifier) {
    val accent = if (rad.gammaLevel == -1) TextSecondary else levelColor(rad.gammaLevel)
    GlassCard(
        modifier = modifier,
        tint = accent.copy(alpha = 0.12f),
        borderColor = accent.copy(alpha = 0.32f)
    ) {
        Text("☢️ ГЕЙГЕР (ГАММА)", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        if (rad.gammaMicroSvPerHour != null) {
            val uR = (rad.gammaMicroSvPerHour * 100.0).roundToInt()
            Text(
                text = "${String.format("%.2f", rad.gammaMicroSvPerHour)} мкЗв/ч",
                color = accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "≈ $uR мкР/ч • ${rad.gammaStatusText}",
                color = TextPrimary.copy(alpha = 0.9f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val dist = rad.sensorDistanceKm?.roundToInt() ?: 0
            val stationInfo = rad.sensorStationName ?: rad.sensorSource
            val datePart = rad.sensorCapturedAt?.let { " • $it" } ?: ""
            Text(
                text = "$stationInfo (~${dist} км)$datePart",
                color = TextSecondary,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Text(
                text = "Нет датчика",
                color = TextSecondary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Активных счётчиков Гейгера в радиусе 550 км не найдено",
                color = TextPrimary.copy(alpha = 0.8f),
                fontSize = 11.sp,
                lineHeight = 14.sp
            )
        }
    }
}

@Composable
private fun UvAndSolarCard(rad: RadiationInfo) {
    val uvLevel = when {
        rad.uvIndex < 3.0 -> 0
        rad.uvIndex < 6.0 -> 1
        rad.uvIndex < 8.0 -> 2
        else -> 3
    }
    val uvColor = levelColor(uvLevel)
    val uvAdvice = when (uvLevel) {
        0 -> "Защита от солнца не требуется"
        1 -> "Желательны очки и крем SPF 30+ днём"
        2 -> "Избегайте прямого солнца в полдень, используйте SPF 50+"
        else -> "Высокий риск ожогов — оставайтесь в тени"
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        tint = uvColor.copy(alpha = 0.10f),
        borderColor = uvColor.copy(alpha = 0.28f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "☀️ УФ-ИНДЕКС И СОЛНЕЧНАЯ РАДИАЦИЯ",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "УФ ${String.format("%.1f", rad.uvIndex)}",
                        color = uvColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "• ${rad.uvCategory}",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(uvAdvice, color = TextSecondary, fontSize = 11.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("СОЛН. ПОТОК", color = TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${rad.solarRadiationWm2.roundToInt()} Вт/м²",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun AirQualityCard(airQuality: AirQualityInfo, onDetailsClick: () -> Unit) {
    val accent = levelColor(airQuality.level)
    val maxGasLevel = airQuality.pollutants.filter { it.isGas }.maxOfOrNull { it.level } ?: 0
    val gasAccent = if (airQuality.gasesSafe) AccentEmerald else levelColor(maxGasLevel)

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = if (airQuality.level >= 2) accent.copy(alpha = 0.45f) else GlassBorder,
        onClick = onDetailsClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "🌫️ КАЧЕСТВО ВОЗДУХА",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "AQI ${airQuality.europeanAqi}",
                        color = accent,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "• ${airQuality.category}",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = airQuality.sourceLabel,
                    color = TextSecondary.copy(alpha = 0.8f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                color = accent.copy(alpha = 0.18f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
            ) {
                Text(
                    text = "Подробнее ›",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Dedicated Chemical Gases Status Pill
        Spacer(Modifier.height(8.dp))
        Surface(
            color = gasAccent.copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, gasAccent.copy(alpha = 0.35f))
        ) {
            Text(
                text = airQuality.gasesSummary,
                color = gasAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(text = airQuality.advice, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(10.dp))

        val top6 = airQuality.pollutants.take(6)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            top6.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { p ->
                        val pColor = levelColor(p.level)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (p.level >= 2) pColor.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.22f))
                                .border(1.dp, pColor.copy(alpha = if (p.level >= 1) 0.5f else 0.25f), RoundedCornerShape(12.dp))
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(p.symbol, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(pColor)
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = String.format("%.1f", p.value),
                                color = if (p.level >= 1) pColor else TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val subUnit = if (p.symbol == "H₂S" && p.mpcRatio != null) {
                                "${String.format("%.2f", p.mpcRatio)} ПДК"
                            } else {
                                p.unit
                            }
                            Text(subUnit, color = if (p.level >= 1) pColor.copy(alpha = 0.9f) else TextSecondary.copy(alpha = 0.75f), fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WindCard(s: WeatherSnapshot, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Air, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("ВЕТЕР", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text("${String.format("%.1f", s.windSpeedMs)} м/с", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "${WeatherCalculators.windDirectionLabel(s.windDirectionDeg)} • пор. ${s.windGustsMs.roundToInt()}",
            color = TextSecondary,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun HumidityCard(s: WeatherSnapshot, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WaterDrop, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("ВЛАЖН.", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text("${s.humidity}%", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Роса: ${s.dewPoint.roundToInt()}°", color = TextSecondary, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun SunCard(s: WeatherSnapshot, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text("СОЛНЦЕ", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(s.sunrise, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Закат ${s.sunset}", color = TextSecondary, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun ExtraAtmosphereRow(s: WeatherSnapshot) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("ДАВЛЕНИЕ", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text("${WeatherCalculators.hpaToMmHg(s.pressureHpa)} мм рт. ст.", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("ОБЛАЧНОСТЬ", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text("${s.cloudCover}%", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("ДЛИНА ДНЯ", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text(s.daylightLabel, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DailyForecastCard(daily: List<DailyForecastItem>) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "ПРОГНОЗ НА 7 ДНЕЙ",
            color = TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        )
        Spacer(Modifier.height(10.dp))
        daily.forEachIndexed { idx, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.dayLabel,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.weight(1.3f)
                )
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(WeatherCalculators.wmoEmoji(item.weatherCode, true), fontSize = 18.sp)
                    Spacer(Modifier.width(6.dp))
                    if (item.precipProbabilityMax >= 20) {
                        Text("${item.precipProbabilityMax}%", color = AccentSky, fontSize = 12.sp)
                    }
                }
                Text(
                    text = "${item.tempMin.roundToInt()}° / ${item.tempMax.roundToInt()}°",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (idx < daily.lastIndex) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            }
        }
    }
}

@Composable
private fun CityManagerSheetContent(
    savedCities: List<SavedCity>,
    selectedIndex: Int,
    snapshotsByKey: Map<String, WeatherSnapshot>,
    query: String,
    results: List<SavedCity>,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectSavedIndex: (Int) -> Unit,
    onRemoveCity: (Int) -> Unit,
    onAddOrSelectCity: (SavedCity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = "Мои города (${savedCities.size}/${WeatherPrefs.MAX_SAVED_CITIES})",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Text(
            text = "Свайпайте главный экран влево или вправо для переключения между городами",
            color = TextSecondary,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(10.dp))

        // Saved cities list
        LazyColumn(
            modifier = Modifier.heightIn(max = 180.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(savedCities) { idx, city ->
                val isSelected = idx == selectedIndex
                val snap = snapshotsByKey[city.stableKey()]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) AccentSky.copy(alpha = 0.16f) else GlassSurface)
                        .border(1.dp, if (isSelected) AccentSky else GlassBorder, RoundedCornerShape(14.dp))
                        .clickable { onSelectSavedIndex(idx) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(city.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        val sub = listOf(city.region, city.country).filter { it.isNotBlank() }.distinct().joinToString(", ")
                        if (sub.isNotBlank()) {
                            Text(sub, color = TextSecondary, fontSize = 11.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (snap != null) {
                            Text(
                                text = "${snap.temperature.roundToInt()}° ${WeatherCalculators.wmoEmoji(snap.weatherCode, snap.isDay)}",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (savedCities.size > 1) {
                            IconButton(onClick = { onRemoveCity(idx) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Удалить", tint = AccentRed.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Добавить город", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Поиск (Курык, Актау, Алматы, Москва…)") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = AccentSky,
                unfocusedBorderColor = GlassBorder
            )
        )
        Spacer(Modifier.height(8.dp))
        if (isSearching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AccentSky)
            Spacer(Modifier.height(6.dp))
        }
        val listToShow = if (query.trim().length >= 2) results else WeatherPrefs.PRESET_CITIES
        LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
            items(listToShow) { city ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onAddOrSelectCity(city) }
                        .padding(vertical = 8.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = AccentSky, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(city.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            val sub = listOf(city.region, city.country).filter { it.isNotBlank() }.distinct().joinToString(", ")
                            if (sub.isNotBlank()) {
                                Text(sub, color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                    Icon(Icons.Rounded.Add, contentDescription = "Добавить", tint = AccentSky, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun ModelSelectorSheetContent(
    selected: WeatherModelOption,
    onSelect: (WeatherModelOption) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Источник прогноза (метеомодель)", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Text(
            "Выберите наиболее точную модель для вашего региона:",
            color = TextSecondary,
            fontSize = 13.sp
        )
        WeatherModelOption.entries.forEach { option ->
            val isSel = option == selected
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                tint = if (isSel) AccentSky.copy(alpha = 0.18f) else GlassSurface,
                borderColor = if (isSel) AccentSky else GlassBorder,
                onClick = { onSelect(option) }
            ) {
                Text(
                    text = option.shortTitle + if (isSel) "  ✓" else "",
                    color = if (isSel) AccentSky else TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(option.description, color = TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PollutantsDetailSheetContent(
    airQuality: AirQualityInfo,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Подробный состав воздуха", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(
                    text = "Евро AQI: ${airQuality.europeanAqi} • ${airQuality.category}",
                    color = levelColor(airQuality.level),
                    fontSize = 13.sp
                )
                Text(
                    text = "Источник: ${airQuality.sourceLabel}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Закрыть", tint = TextSecondary)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(airQuality.advice, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(airQuality.pollutants) { p ->
                val pColor = levelColor(p.level)
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = pColor.copy(alpha = 0.35f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${p.symbol} — ${p.name}", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(p.whoLimit, color = TextSecondary, fontSize = 11.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${String.format("%.1f", p.value)} ${p.unit}",
                                color = pColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val mpcLabel = p.mpcRatio?.let { " • ${String.format("%.2f", it)} ПДК" } ?: ""
                            Text(p.statusText + mpcLabel, color = pColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(p.description, color = TextPrimary.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}

package com.atmoglass.weather

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atmoglass.weather.ui.AtmosphericGlassScreen
import com.atmoglass.weather.ui.WeatherViewModel
import com.atmoglass.weather.widget.WeatherGlanceWidgetReceiver
import com.atmoglass.weather.widget.WeatherWidgetWorker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WeatherWidgetWorker.schedule(this)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val vm: WeatherViewModel = viewModel()
                val uiState by vm.uiState.collectAsState()

                val locationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { perms ->
                    val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                    if (granted) {
                        vm.detectCurrentLocation()
                    }
                }

                AtmosphericGlassScreen(
                    uiState = uiState,
                    onRefresh = { vm.refreshCurrentCity() },
                    onRequestLocation = {
                        val hasFine = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        val hasCoarse = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasFine || hasCoarse) {
                            vm.detectCurrentLocation()
                        } else {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                )
                            )
                        }
                    },
                    onPageSelected = { vm.onPageSelected(it) },
                    onAddOrSelectCity = { vm.addOrSelectCity(it) },
                    onRemoveCity = { vm.removeCity(it) },
                    onSelectModel = { vm.selectModel(it) },
                    onSearchQueryChanged = { vm.onSearchQueryChanged(it) },
                    onPinWidgetClick = { requestPinWeatherWidget() }
                )
            }
        }
    }

    private fun requestPinWeatherWidget() {
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, WeatherGlanceWidgetReceiver::class.java)
        if (appWidgetManager.isRequestPinAppWidgetSupported) {
            appWidgetManager.requestPinAppWidget(provider, null, null)
        } else {
            Toast.makeText(
                this,
                "Зажмите пустое место на рабочем столе → Виджеты → АтмоСфера",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

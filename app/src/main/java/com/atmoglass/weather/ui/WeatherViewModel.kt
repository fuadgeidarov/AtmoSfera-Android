package com.atmoglass.weather.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atmoglass.weather.data.LocationHelper
import com.atmoglass.weather.data.SavedCity
import com.atmoglass.weather.data.WeatherModelOption
import com.atmoglass.weather.data.WeatherPrefs
import com.atmoglass.weather.data.WeatherRepository
import com.atmoglass.weather.data.WeatherSnapshot
import com.atmoglass.weather.widget.WeatherGlanceWidget
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WeatherUiState(
    val savedCities: List<SavedCity> = WeatherPrefs.DEFAULT_CITIES,
    val selectedIndex: Int = 0,
    val snapshotsByKey: Map<String, WeatherSnapshot> = emptyMap(),
    val loadingKeys: Set<String> = emptySet(),
    val errorsByKey: Map<String, String?> = emptyMap(),
    val selectedModel: WeatherModelOption = WeatherModelOption.BEST_MATCH,
    val searchQuery: String = "",
    val searchResults: List<SavedCity> = emptyList(),
    val isSearching: Boolean = false
) {
    val activeCity: SavedCity
        get() = savedCities.getOrElse(selectedIndex) { savedCities.first() }
}

class WeatherViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = WeatherPrefs(application)
    private val repository = WeatherRepository()

    private val _uiState = MutableStateFlow(
        WeatherUiState(
            savedCities = prefs.getSavedCities(),
            selectedIndex = prefs.getSelectedCityIndex(),
            snapshotsByKey = prefs.getAllCachedSnapshots(),
            selectedModel = prefs.getSelectedModel()
        )
    )
    val uiState: StateFlow<WeatherUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        refreshCity(_uiState.value.activeCity, force = true)
    }

    fun refreshCurrentCity() {
        refreshCity(_uiState.value.activeCity, force = true)
    }

    fun onPageSelected(index: Int) {
        val cities = _uiState.value.savedCities
        if (index !in cities.indices) return
        if (index == _uiState.value.selectedIndex) return

        prefs.saveSelectedCityIndex(index)
        val city = cities[index]
        _uiState.update { it.copy(selectedIndex = index) }

        val existing = _uiState.value.snapshotsByKey[city.stableKey()]
        if (existing != null) {
            prefs.saveCachedSnapshot(existing)
            viewModelScope.launch { WeatherGlanceWidget.refreshAllWidgets(getApplication()) }
        }

        val isStale = existing == null || (System.currentTimeMillis() - existing.updatedAtMillis > 10 * 60 * 1000L)
        if (isStale) {
            refreshCity(city, force = false)
        }
    }

    fun addOrSelectCity(city: SavedCity) {
        val currentList = _uiState.value.savedCities.toMutableList()
        val existingIdx = currentList.indexOfFirst { it.stableKey() == city.stableKey() }
        val targetIndex = if (existingIdx >= 0) {
            existingIdx
        } else {
            if (currentList.size >= WeatherPrefs.MAX_SAVED_CITIES) {
                currentList[currentList.lastIndex] = city
                currentList.lastIndex
            } else {
                currentList.add(city)
                currentList.lastIndex
            }
        }
        prefs.saveSavedCities(currentList)
        prefs.saveSelectedCityIndex(targetIndex)
        _uiState.update {
            it.copy(
                savedCities = currentList,
                selectedIndex = targetIndex,
                searchQuery = "",
                searchResults = emptyList()
            )
        }
        refreshCity(city, force = true)
    }

    fun removeCity(index: Int) {
        val currentList = _uiState.value.savedCities.toMutableList()
        if (currentList.size <= 1 || index !in currentList.indices) return
        currentList.removeAt(index)
        val newIndex = _uiState.value.selectedIndex.coerceIn(0, currentList.lastIndex)
        prefs.saveSavedCities(currentList)
        prefs.saveSelectedCityIndex(newIndex)
        _uiState.update {
            it.copy(
                savedCities = currentList,
                selectedIndex = newIndex
            )
        }
        val active = currentList[newIndex]
        _uiState.value.snapshotsByKey[active.stableKey()]?.let { snap ->
            prefs.saveCachedSnapshot(snap)
            viewModelScope.launch { WeatherGlanceWidget.refreshAllWidgets(getApplication()) }
        }
    }

    fun selectModel(model: WeatherModelOption) {
        prefs.saveSelectedModel(model)
        _uiState.update { it.copy(selectedModel = model) }
        refreshCity(_uiState.value.activeCity, force = true)
    }

    fun detectCurrentLocation() {
        val activeKey = _uiState.value.activeCity.stableKey()
        viewModelScope.launch {
            _uiState.update { it.copy(loadingKeys = it.loadingKeys + activeKey) }
            val city = LocationHelper.getCurrentCity(getApplication())
            _uiState.update { it.copy(loadingKeys = it.loadingKeys - activeKey) }
            if (city != null) {
                addOrSelectCity(city)
            } else {
                _uiState.update {
                    it.copy(
                        errorsByKey = it.errorsByKey + (activeKey to "Не удалось получить координаты GPS. Выберите город вручную.")
                    )
                }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _uiState.update { it.copy(isSearching = true) }
            val results = repository.searchCities(query)
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    private fun refreshCity(city: SavedCity, force: Boolean) {
        val key = city.stableKey()
        if (!force && key in _uiState.value.loadingKeys) return
        val model = _uiState.value.selectedModel

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    loadingKeys = it.loadingKeys + key,
                    errorsByKey = it.errorsByKey - key
                )
            }
            val result = repository.fetchWeather(city, model)
            result.onSuccess { snapshot ->
                val isActive = _uiState.value.activeCity.stableKey() == key
                prefs.saveCitySnapshot(key, snapshot, isActiveCity = isActive)
                _uiState.update {
                    it.copy(
                        snapshotsByKey = it.snapshotsByKey + (key to snapshot),
                        loadingKeys = it.loadingKeys - key,
                        errorsByKey = it.errorsByKey - key
                    )
                }
                if (isActive) {
                    WeatherGlanceWidget.refreshAllWidgets(getApplication())
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        loadingKeys = it.loadingKeys - key,
                        errorsByKey = it.errorsByKey + (key to (err.message ?: "Ошибка загрузки данных"))
                    )
                }
            }
        }
    }
}

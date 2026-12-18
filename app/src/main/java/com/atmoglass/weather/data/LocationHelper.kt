package com.atmoglass.weather.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

object LocationHelper {

    @SuppressLint("MissingPermission")
    suspend fun getCurrentCity(context: Context): SavedCity? = withContext(Dispatchers.IO) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return@withContext null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var bestLocation: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (bestLocation == null || loc.time > bestLocation.time) {
                bestLocation = loc
            }
        }
        val loc = bestLocation ?: return@withContext null

        val geocoder = Geocoder(context, Locale("ru"))
        @Suppress("DEPRECATION")
        val addr = runCatching { geocoder.getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull() }.getOrNull()

        val name = addr?.locality ?: addr?.subAdminArea ?: addr?.adminArea ?: "Моё местоположение"
        val region = addr?.adminArea ?: ""
        val country = addr?.countryName ?: ""

        SavedCity(
            name = name,
            region = region,
            country = country,
            latitude = loc.latitude,
            longitude = loc.longitude
        )
    }
}

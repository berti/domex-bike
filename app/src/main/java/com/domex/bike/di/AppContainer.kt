package com.domex.bike.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.domex.bike.ble.DomyosBleBikeClient
import com.domex.bike.ble.SimulatedBikeClient
import com.domex.bike.prefs.UserPreferencesRepository
import com.domex.bike.session.RideSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_preferences"
)

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val preferencesRepository: UserPreferencesRepository =
        UserPreferencesRepository(appContext.userPreferencesDataStore)

    val sessionManager: RideSessionManager = RideSessionManager(
        scope = appScope,
        bleClientFactory = { DomyosBleBikeClient(appContext) },
        simulatedClientFactory = { SimulatedBikeClient(appScope) },
        autoDisconnectTimeout = preferencesRepository.preferences
            .map { it.autoDisconnectTimeout }
            .distinctUntilChanged()
    )
}

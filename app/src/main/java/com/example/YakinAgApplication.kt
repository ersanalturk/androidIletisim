package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.p2p.P2pCoordinator

class YakinAgApplication : Application() {
    val database by lazy { AppDatabase.getInstance(this) }
    val preferencesRepository by lazy { UserPreferencesRepository(this) }
    val coordinator by lazy {
        P2pCoordinator(
            context = this,
            dao = database.messagingDao(),
            prefs = preferencesRepository
        )
    }
}

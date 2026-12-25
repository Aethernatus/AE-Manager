package com.example

import android.app.Application
import com.example.data.KeyForgeRepository
import com.example.data.local.KeyForgeDatabase

class AppContainer(application: Application) {
    val database: KeyForgeDatabase by lazy { KeyForgeDatabase.getInstance(application) }
    val repository: KeyForgeRepository by lazy {
        KeyForgeRepository(
            context = application,
            keystoreDao = database.keystoreDao(),
            logDao = database.operationLogDao()
        )
    }
}

class KeyForgeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

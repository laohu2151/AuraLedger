package com.auraledger.autobook

import android.app.Application
import com.auraledger.autobook.data.local.AppDatabase
import com.auraledger.autobook.data.local.BillRepository
import com.auraledger.autobook.engine.AutoBookCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AuraLedgerApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val repository: BillRepository by lazy { BillRepository(database.billDao()) }
    val coordinator: AutoBookCoordinator by lazy {
        AutoBookCoordinator(
            appContext = applicationContext,
            repository = repository,
            scope = appScope
        )
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        appScope.launch {
            repository.seedSampleBillsIfEmpty()
        }
    }

    companion object {
        lateinit var instance: AuraLedgerApp
            private set
    }
}

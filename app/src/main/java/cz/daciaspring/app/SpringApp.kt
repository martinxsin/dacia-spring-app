package cz.daciaspring.app

import android.app.Application
import android.content.Context
import cz.daciaspring.app.data.api.DiagnosticLogStore
import cz.daciaspring.app.data.api.GigyaClient
import cz.daciaspring.app.data.api.KamereonClient
import cz.daciaspring.app.data.api.RateLimitGuard
import cz.daciaspring.app.data.crypto.AndroidKeystoreVault
import cz.daciaspring.app.data.local.SettingsStore
import cz.daciaspring.app.data.local.SpringDatabase
import cz.daciaspring.app.data.repository.AccountRepository
import cz.daciaspring.app.data.repository.VehicleRepository
import cz.daciaspring.app.widget.SpringWidget
import cz.daciaspring.app.widget.WidgetRefreshWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val diagnosticLogStore = DiagnosticLogStore()
    val rateLimitGuard = RateLimitGuard(appContext)
    val settingsStore = SettingsStore(appContext)
    val database = SpringDatabase.build(appContext)
    val secretVault = AndroidKeystoreVault(appContext)

    private val okHttpClient = GigyaClient.defaultOkHttpClient()
    val gigyaClient = GigyaClient(diagnosticLogStore, okHttpClient, rateLimitGuard)
    val kamereonClient = KamereonClient(diagnosticLogStore, okHttpClient, rateLimitGuard)
    val gitHubUpdateChecker = cz.daciaspring.app.data.api.GitHubUpdateChecker(okHttpClient)

    val accountRepository = AccountRepository(
        dao = database.springDao(),
        vault = secretVault,
        settingsStore = settingsStore,
        gigyaClient = gigyaClient,
        kamereonClient = kamereonClient,
        logStore = diagnosticLogStore
    )

    val vehicleRepository = VehicleRepository(
        dao = database.springDao(),
        accountRepository = accountRepository,
        kamereonClient = kamereonClient,
        logStore = diagnosticLogStore,
        rateLimitGuard = rateLimitGuard,
        onSnapshotUpdated = {
            runCatching { SpringWidget.updateAllWidgets(appContext) }
        }
    )
}

class SpringApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            val minutes = container.settingsStore.currentSettings().widgetRefreshMinutes
            // KEEP existing periodic schedule on cold start so reopening the app never triggers extra background runs.
            WidgetRefreshWorker.schedule(this@SpringApp, minutes, replaceExisting = false)
        }
    }
}

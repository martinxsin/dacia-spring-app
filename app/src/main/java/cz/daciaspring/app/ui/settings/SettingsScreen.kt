package cz.daciaspring.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.BuildConfig
import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.api.GitHubUpdateChecker
import cz.daciaspring.app.data.api.UpdateCheckResult
import cz.daciaspring.app.data.local.AppSettings
import cz.daciaspring.app.widget.WidgetRefreshWorker
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val settings by container.settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var kamereonKeyDraft by remember { mutableStateOf("") }
    var gigyaKeyDraft by remember { mutableStateOf("") }
    var localeMenuExpanded by remember { mutableStateOf(false) }

    var githubTokenDraft by remember { mutableStateOf("") }
    var hasSavedGithubToken by remember {
        mutableStateOf(
            !container.secretVault.loadStringSecret(GitHubUpdateChecker.VAULT_KEY_GITHUB_TOKEN).isNullOrBlank()
        )
    }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }

    fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching { context.startActivity(intent) }
    }

    LaunchedEffect(settings.customKamereonApiKey, settings.customGigyaApiKey) {
        kamereonKeyDraft = settings.customKamereonApiKey
        gigyaKeyDraft = settings.customGigyaApiKey
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nastavení") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // App updates via GitHub Releases
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Aktualizace aplikace (GitHub)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Nainstalovaná verze: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (isCheckingUpdate) return@Button
                                scope.launch {
                                    isCheckingUpdate = true
                                    val savedToken = container.secretVault.loadStringSecret(
                                        GitHubUpdateChecker.VAULT_KEY_GITHUB_TOKEN
                                    )
                                    val result = container.gitHubUpdateChecker.checkLatestRelease(
                                        currentVersion = BuildConfig.VERSION_NAME,
                                        githubToken = savedToken
                                    )
                                    container.settingsStore.setLastUpdateCheckEpochMs(System.currentTimeMillis())
                                    updateResult = result
                                    isCheckingUpdate = false
                                }
                            },
                            enabled = !isCheckingUpdate,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Kontroluji…")
                            } else {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Zkontrolovat")
                            }
                        }

                        FilledTonalButton(
                            onClick = { openExternalUrl(container.gitHubUpdateChecker.releasesWebUrl) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("GitHub Releases")
                        }
                    }

                    when (val res = updateResult) {
                        is UpdateCheckResult.UpToDate -> {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Máte nejnovější verzi (v${res.latestVersion}).",
                                    modifier = Modifier.padding(10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }

                        is UpdateCheckResult.UpdateAvailable -> {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Je dostupná nová verze v${res.latestVersion}!",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    val apkInfo = buildString {
                                        if (!res.apkName.isNullOrBlank()) append(res.apkName)
                                        res.apkSizeBytes?.let { bytes ->
                                            val mb = bytes / (1024.0 * 1024.0)
                                            if (isNotEmpty()) append(" · ")
                                            append(String.format(Locale("cs", "CZ"), "%.1f MB", mb))
                                        }
                                    }
                                    if (apkInfo.isNotEmpty()) {
                                        Text(
                                            text = apkInfo,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    Button(
                                        onClick = { openExternalUrl(res.releaseUrl) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Stáhnout v${res.latestVersion} z GitHubu")
                                    }
                                }
                            }
                        }

                        is UpdateCheckResult.PrivateRepoAuthRequired -> {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Repozitář na GitHubu je soukromý",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Pro automatickou kontrolu přímo v aplikaci zadejte níže čtecí GitHub token (Contents: Read), nebo otevřete GitHub Releases tlačítkem výše v prohlížeči.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        is UpdateCheckResult.Error -> {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = res.message,
                                    modifier = Modifier.padding(10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }

                        null -> Unit
                    }

                    HorizontalDivider()

                    Text(
                        text = if (hasSavedGithubToken) {
                            "GitHub token (uložen šifrovaně v Keystore)"
                        } else {
                            "GitHub token pro soukromý repozitář (volitelné)"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Potřebné jen pokud je repozitář soukromý. Stačí Fine-grained PAT s jediným právem Contents: Read-only (ukládá se šifrovaně přes Android Keystore).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = githubTokenDraft,
                        onValueChange = { githubTokenDraft = it },
                        label = {
                            Text(if (hasSavedGithubToken) "Zadat nový GitHub token" else "github_pat_…")
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val trimmed = githubTokenDraft.trim()
                                if (trimmed.isNotEmpty()) {
                                    container.secretVault.saveStringSecret(
                                        GitHubUpdateChecker.VAULT_KEY_GITHUB_TOKEN,
                                        trimmed
                                    )
                                    hasSavedGithubToken = true
                                    githubTokenDraft = ""
                                    scope.launch {
                                        snackbarHostState.showSnackbar("GitHub token byl šifrovaně uložen.")
                                    }
                                }
                            },
                            enabled = githubTokenDraft.isNotBlank()
                        ) {
                            Text("Uložit token")
                        }
                        if (hasSavedGithubToken) {
                            OutlinedButton(
                                onClick = {
                                    container.secretVault.deleteStringSecret(
                                        GitHubUpdateChecker.VAULT_KEY_GITHUB_TOKEN
                                    )
                                    hasSavedGithubToken = false
                                    githubTokenDraft = ""
                                    updateResult = null
                                    scope.launch {
                                        snackbarHostState.showSnackbar("GitHub token byl odstraněn.")
                                    }
                                }
                            ) {
                                Text("Odstranit")
                            }
                        }
                    }
                }
            }

            // Rate-limit friendly refresh settings
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Omezení počtu požadavků (ochrana účtu)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Při otevření aplikace nebo přepnutí vozu se hned zobrazí uložená cache. Nový dotaz na server Dacia se odešle automaticky až po uplynutí zvoleného času (nebo kdykoli ručně potažením dolů).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val autoOptions = listOf(0 to "Jen ručně", 5 to "5 min", 10 to "10 min", 30 to "30 min")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        autoOptions.forEach { (mins, label) ->
                            FilterChip(
                                selected = settings.autoRefreshMinutes == mins,
                                onClick = {
                                    scope.launch {
                                        container.settingsStore.setAutoRefreshMinutes(mins)
                                        snackbarHostState.showSnackbar("Automatická obnova: $label")
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = "Automatická obnova widgetu",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Widget na pozadí stahuje úsporně pouze stav baterie (1 požadavek místo 6) a běží jen tehdy, když máte widget umístěný na ploše.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val widgetOptions = listOf(0 to "Vypnuto", 30 to "30 min", 60 to "60 min", 120 to "2 h")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        widgetOptions.forEach { (mins, label) ->
                            FilterChip(
                                selected = settings.widgetRefreshMinutes == mins,
                                onClick = {
                                    scope.launch {
                                        container.settingsStore.setWidgetRefreshMinutes(mins)
                                        WidgetRefreshWorker.schedule(context, mins, replaceExisting = true)
                                        snackbarHostState.showSnackbar("Interval widgetu: $label")
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = "Výchozí nabíječka pro odhad doby nabití",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Používá se na hlavní obrazovce pro rychlý výpočet času nabití (výchozí: Wallbox 16 A · 3,7 kW).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        cz.daciaspring.app.util.ChargerPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = settings.defaultChargerPreset == preset,
                                onClick = {
                                    scope.launch {
                                        container.settingsStore.setDefaultChargerPreset(preset)
                                        snackbarHostState.showSnackbar("Výchozí nabíječka: ${preset.label}")
                                    }
                                },
                                label = { Text(preset.shortLabel) }
                            )
                        }
                    }
                }
            }

            // Kamereon API key card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Kamereon API klíč",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Pokud Renault/Dacia v budoucnu změní API klíč, můžete sem zadat nový bez nutnosti rekompilovat APK. Ponechte prázdné pro výchozí klíč.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = kamereonKeyDraft,
                        onValueChange = { kamereonKeyDraft = it },
                        label = { Text("Vlastní Kamereon API klíč") },
                        placeholder = { Text(ApiConstants.DEFAULT_KAMEREON_API_KEY) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                container.settingsStore.setCustomKamereonApiKey(kamereonKeyDraft)
                                snackbarHostState.showSnackbar("Kamereon API klíč uložen.")
                            }
                        }) {
                            Text("Uložit")
                        }
                        OutlinedButton(onClick = {
                            kamereonKeyDraft = ""
                            scope.launch {
                                container.settingsStore.setCustomKamereonApiKey("")
                                snackbarHostState.showSnackbar("Obnoven výchozí Kamereon API klíč.")
                            }
                        }) {
                            Text("Výchozí")
                        }
                    }
                }
            }

            // Default locale & Gigya key card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Region a přihlášení (Gigya)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    ExposedDropdownMenuBox(
                        expanded = localeMenuExpanded,
                        onExpandedChange = { localeMenuExpanded = !localeMenuExpanded }
                    ) {
                        val currentCfg = ApiConstants.localeConfigFor(settings.locale)
                        OutlinedTextField(
                            value = currentCfg.displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Výchozí region / locale") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = localeMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = localeMenuExpanded,
                            onDismissRequest = { localeMenuExpanded = false }
                        ) {
                            ApiConstants.SUPPORTED_LOCALES.forEach { cfg ->
                                DropdownMenuItem(
                                    text = { Text(cfg.displayName) },
                                    onClick = {
                                        localeMenuExpanded = false
                                        scope.launch {
                                            container.settingsStore.setLocale(cfg.locale)
                                            snackbarHostState.showSnackbar("Výchozí locale nastaveno na ${cfg.locale}.")
                                        }
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = gigyaKeyDraft,
                        onValueChange = { gigyaKeyDraft = it },
                        label = { Text("Vlastní Gigya API klíč (volitelné)") },
                        placeholder = { Text("Výchozí EU klíč") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                container.settingsStore.setCustomGigyaApiKey(gigyaKeyDraft)
                                snackbarHostState.showSnackbar("Gigya API klíč uložen.")
                            }
                        }) {
                            Text("Uložit")
                        }
                        OutlinedButton(onClick = {
                            gigyaKeyDraft = ""
                            scope.launch {
                                container.settingsStore.setCustomGigyaApiKey("")
                                snackbarHostState.showSnackbar("Obnoven výchozí Gigya API klíč.")
                            }
                        }) {
                            Text("Výchozí")
                        }
                    }
                }
            }

            // Privacy & architecture info
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Bezpečnost a soukromí",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• Přímá komunikace z telefonu na servery Renault/Dacia (Gigya & Kamereon) – bez jakéhokoli cizího meziserveru.\n" +
                            "• Heslo k účtu se nikdy neukládá na disk.\n" +
                            "• Přihlašovací tokeny (login_token, JWT) a identifikátory zařízení (gmid/ucid) jsou šifrovány přes Android Keystore (AES-256-GCM) odděleně pro každý účet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

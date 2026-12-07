package cz.daciaspring.app.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.local.AccountEntity
import cz.daciaspring.app.data.local.VehicleEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    viewModel: AccountsViewModel,
    onBack: () -> Unit,
    openAddImmediately: Boolean = false
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var renameTarget by remember { mutableStateOf<VehicleEntity?>(null) }
    var deleteAccountTarget by remember { mutableStateOf<AccountEntity?>(null) }

    LaunchedEffect(openAddImmediately) {
        if (openAddImmediately && state.loginStep == LoginDialogStep.Closed) {
            viewModel.openAddAccountDialog()
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Účty a vozy") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.openAddAccountDialog() }) {
                Icon(Icons.Default.Add, contentDescription = "Přidat účet Dacia")
            }
        }
    ) { padding ->
        if (state.accounts.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsCar,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Zatím není připojený žádný účet My Dacia",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Můžete přidat více různých účtů Dacia i více vozů pod jedním účtem. Tokeny jsou uloženy šifrovaně přímo v telefonu přes Android Keystore.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = { viewModel.openAddAccountDialog() }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Přihlásit účet Dacia")
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(state.accounts, key = { it.localId }) { account ->
                    val accountVehicles = state.vehicles.filter { it.vehicle.accountLocalId == account.localId }
                    AccountCard(
                        account = account,
                        vehicles = accountVehicles.map { it.vehicle },
                        isBusy = state.isBusy,
                        onReauth = { viewModel.openReauthDialog(account) },
                        onSyncVehicles = { viewModel.syncAccountVehicles(account.localId) },
                        onDelete = { deleteAccountTarget = account },
                        onRenameVehicle = { renameTarget = it }
                    )
                }
            }
        }
    }

    when (val step = state.loginStep) {
        LoginDialogStep.Closed -> Unit
        is LoginDialogStep.Credentials -> {
            CredentialsDialog(
                initialEmail = step.email,
                initialLocale = step.locale,
                isReauth = step.existingAccountLocalId != null,
                isBusy = state.isBusy,
                error = state.dialogError,
                onDismiss = { viewModel.closeLoginDialog() },
                onSubmit = { email, password, locale ->
                    viewModel.submitCredentials(email, password, locale, step.existingAccountLocalId)
                }
            )
        }
        is LoginDialogStep.SelectTfaEmail -> {
            AlertDialog(
                onDismissRequest = { if (!state.isBusy) viewModel.closeLoginDialog() },
                title = { Text("Vyberte e-mail pro 2FA kód") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Na vybraný e-mail vám server Dacia/Gigya pošle jednorázový ověřovací kód.")
                        state.dialogError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        step.emails.forEach { emailDto ->
                            OutlinedButton(
                                onClick = { emailDto.id?.let { viewModel.selectTfaEmail(it) } },
                                enabled = !state.isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(emailDto.obfuscated ?: emailDto.id.orEmpty())
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { viewModel.closeLoginDialog() }, enabled = !state.isBusy) {
                        Text("Zrušit")
                    }
                }
            )
        }
        is LoginDialogStep.EnterTfaCode -> {
            TfaCodeDialog(
                obfuscatedEmail = step.obfuscatedEmail,
                isBusy = state.isBusy,
                error = state.dialogError,
                onDismiss = { viewModel.closeLoginDialog() },
                onResend = { viewModel.resendTfaCode() },
                onSubmit = { code, remember -> viewModel.submitTfaCode(code, remember) }
            )
        }
    }

    renameTarget?.let { vehicle ->
        var draft by remember(vehicle.vin) { mutableStateOf(vehicle.customName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Pojmenovat vůz") },
            text = {
                Column {
                    Text(
                        text = "${vehicle.brandLabel.orEmpty()} ${vehicle.modelLabel.orEmpty()} (${vehicle.modelCode ?: vehicle.vin})".trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Vlastní název (např. Spring doma)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameVehicle(vehicle.vin, draft)
                    renameTarget = null
                }) {
                    Text("Uložit")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Zrušit")
                }
            }
        )
    }

    deleteAccountTarget?.let { account ->
        AlertDialog(
            onDismissRequest = { deleteAccountTarget = null },
            title = { Text("Odebrat účet?") },
            text = {
                Text("Účet ${account.email}, všechny jeho zašifrované tokeny a lokální cache vozů budou z telefonu odstraněny.")
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.removeAccount(account.localId)
                    deleteAccountTarget = null
                }) {
                    Text("Odebrat")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteAccountTarget = null }) {
                    Text("Zrušit")
                }
            }
        )
    }
}

@Composable
private fun AccountCard(
    account: AccountEntity,
    vehicles: List<VehicleEntity>,
    isBusy: Boolean,
    onReauth: () -> Unit,
    onSyncVehicles: () -> Unit,
    onDelete: () -> Unit,
    onRenameVehicle: (VehicleEntity) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (account.needsReauth) Icons.Default.Warning else Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = if (account.needsReauth) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.email,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (account.needsReauth) {
                            "Vyžaduje obnovení přihlášení · ${account.locale}"
                        } else {
                            "Aktivní relace (Keystore) · ${account.locale}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (account.needsReauth) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onSyncVehicles, enabled = !isBusy) {
                    Icon(Icons.Default.Refresh, contentDescription = "Načíst vozy")
                }
                IconButton(onClick = onDelete, enabled = !isBusy) {
                    Icon(Icons.Default.Delete, contentDescription = "Odebrat účet")
                }
            }

            if (account.needsReauth) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onReauth, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Obnovit přihlášení")
                }
            }

            if (vehicles.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                vehicles.forEach { vehicle ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = vehicle.effectiveName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = listOfNotNull(
                                    vehicle.modelCode,
                                    vehicle.registrationNumber,
                                    vehicle.vin.takeLast(8).let { "VIN …$it" }
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onRenameVehicle(vehicle) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Přejmenovat vůz")
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Pod tímto účtem zatím nejsou načtena žádná vozidla.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CredentialsDialog(
    initialEmail: String,
    initialLocale: String,
    isReauth: Boolean,
    isBusy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (email: String, password: String, locale: String) -> Unit
) {
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var locale by remember(initialLocale) { mutableStateOf(initialLocale) }
    var localeMenuExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text(if (isReauth) "Obnovit přihlášení" else "Přihlásit účet My Dacia") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Přímé přihlášení na servery Renault/Dacia (Gigya). Heslo se na zařízení neukládá – uloží se pouze zašifrovaný token.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("E-mail") },
                    singleLine = true,
                    enabled = !isBusy && !isReauth,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Heslo") },
                    singleLine = true,
                    enabled = !isBusy,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Zobrazit heslo"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                ExposedDropdownMenuBox(
                    expanded = localeMenuExpanded,
                    onExpandedChange = { if (!isBusy) localeMenuExpanded = !localeMenuExpanded }
                ) {
                    val selectedDisplay = ApiConstants.localeConfigFor(locale).displayName
                    OutlinedTextField(
                        value = selectedDisplay,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Region / Locale") },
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
                                    locale = cfg.locale
                                    localeMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                if (error != null) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(email, password, locale) },
                enabled = !isBusy
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Přihlásit")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Zrušit")
            }
        }
    )
}

@Composable
private fun TfaCodeDialog(
    obfuscatedEmail: String,
    isBusy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onResend: () -> Unit,
    onSubmit: (code: String, rememberDevice: Boolean) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var rememberDevice by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Dvoufázové ověření (2FA)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Na adresu $obfuscatedEmail byl odeslán jednorázový ověřovací kód. Zadejte jej níže.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Ověřovací kód z e-mailu") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = rememberDevice,
                        onCheckedChange = { rememberDevice = it },
                        enabled = !isBusy
                    )
                    Text(
                        text = "Zapamatovat toto zařízení (uloží gmid/ucid, cca 30 dní bez dalšího 2FA)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = onResend, enabled = !isBusy) {
                    Text("Poslat kód znovu")
                }
                if (error != null) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(code, rememberDevice) },
                enabled = !isBusy
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("Ověřit")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Zrušit")
            }
        }
    )
}

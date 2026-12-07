package cz.daciaspring.app.data.repository

import cz.daciaspring.app.data.api.AuthExpiredException
import cz.daciaspring.app.data.api.DiagnosticLogStore
import cz.daciaspring.app.data.api.GigyaClient
import cz.daciaspring.app.data.api.GigyaDeviceIds
import cz.daciaspring.app.data.api.KamereonAuthContext
import cz.daciaspring.app.data.api.KamereonClient
import cz.daciaspring.app.data.api.LogCategory
import cz.daciaspring.app.data.api.PendingTwoFactorException
import cz.daciaspring.app.data.api.ServerApiException
import cz.daciaspring.app.data.api.dto.GigyaTfaEmailDto
import cz.daciaspring.app.data.crypto.AccountSecrets
import cz.daciaspring.app.data.crypto.SecretVault
import cz.daciaspring.app.data.local.AccountEntity
import cz.daciaspring.app.data.local.SettingsStore
import cz.daciaspring.app.data.local.SpringDao
import cz.daciaspring.app.data.local.VehicleEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed class LoginStepResult {
    data class Success(val account: AccountEntity, val vehiclesFound: Int) : LoginStepResult()
    data class NeedsTfaEmailSelection(val emails: List<GigyaTfaEmailDto>) : LoginStepResult()
    data class NeedsTfaCode(val obfuscatedEmail: String) : LoginStepResult()
}

private data class PendingTfaSession(
    val email: String,
    val password: String,
    val locale: String,
    val existingAccountLocalId: String?,
    val regToken: String,
    val deviceIds: GigyaDeviceIds,
    val gigyaAssertion: String,
    val emails: List<GigyaTfaEmailDto>,
    val selectedEmailId: String? = null,
    val selectedEmailObfuscated: String? = null,
    val phvToken: String? = null
)

class AccountRepository(
    private val dao: SpringDao,
    private val vault: SecretVault,
    private val settingsStore: SettingsStore,
    private val gigyaClient: GigyaClient,
    private val kamereonClient: KamereonClient,
    private val logStore: DiagnosticLogStore
) {
    private val jwtLocks = ConcurrentHashMap<String, Mutex>()
    private var pendingTfa: PendingTfaSession? = null

    fun observeAccounts(): Flow<List<AccountEntity>> = dao.observeAccounts()

    suspend fun getAllAccounts(): List<AccountEntity> = dao.getAllAccounts()

    fun cancelPendingTfa() {
        pendingTfa = null
    }

    /**
     * Initiates Gigya login. If an account with the same email already exists (or existingAccountLocalId is provided),
     * its saved gmid/ucid device IDs are reused to avoid triggering unnecessary 2FA.
     */
    suspend fun startLogin(
        email: String,
        password: String,
        locale: String,
        existingAccountLocalId: String? = null
    ): LoginStepResult {
        pendingTfa = null
        val trimmedEmail = email.trim()
        val settings = settingsStore.currentSettings()
        val localeCfg = settings.resolveLocaleConfig(locale)

        val matchedAccount = existingAccountLocalId?.let { dao.getAccountById(it) }
            ?: dao.getAccountByEmail(trimmedEmail)
        val existingSecrets = matchedAccount?.let { vault.loadSecrets(it.localId) }
        val existingDeviceIds = GigyaDeviceIds(
            gmid = existingSecrets?.gmid,
            ucid = existingSecrets?.ucid
        )

        return try {
            val loginToken = gigyaClient.login(
                rootUrl = localeCfg.gigyaUrl,
                apiKey = localeCfg.gigyaApiKey,
                loginId = trimmedEmail,
                password = password,
                deviceIds = existingDeviceIds.takeIf { !it.isEmpty }
            )
            finalizeAuthenticatedAccount(
                email = trimmedEmail,
                locale = localeCfg.locale,
                country = localeCfg.country,
                loginToken = loginToken,
                deviceIds = existingDeviceIds,
                existingAccount = matchedAccount
            )
        } catch (tfa: PendingTwoFactorException) {
            val deviceIds = if (existingDeviceIds.isEmpty) {
                gigyaClient.getDeviceIds(localeCfg.gigyaUrl, localeCfg.gigyaApiKey)
            } else {
                existingDeviceIds
            }
            val gigyaAssertion = gigyaClient.initTfa(
                rootUrl = localeCfg.gigyaUrl,
                apiKey = localeCfg.gigyaApiKey,
                regToken = tfa.regToken,
                deviceIds = deviceIds
            )
            val emails = gigyaClient.getTfaEmails(
                rootUrl = localeCfg.gigyaUrl,
                apiKey = localeCfg.gigyaApiKey,
                gigyaAssertion = gigyaAssertion,
                deviceIds = deviceIds
            )
            if (emails.isEmpty()) {
                throw ServerApiException(
                    httpCode = null,
                    errorCode = null,
                    userMessage = "Účet vyžaduje 2FA, ale na serveru není registrován žádný e-mail pro ověření."
                )
            }

            pendingTfa = PendingTfaSession(
                email = trimmedEmail,
                password = password,
                locale = localeCfg.locale,
                existingAccountLocalId = matchedAccount?.localId,
                regToken = tfa.regToken,
                deviceIds = deviceIds,
                gigyaAssertion = gigyaAssertion,
                emails = emails
            )

            if (emails.size == 1) {
                val only = emails.first()
                selectTfaEmailAndSendCode(only.id!!)
            } else {
                LoginStepResult.NeedsTfaEmailSelection(emails)
            }
        }
    }

    suspend fun selectTfaEmailAndSendCode(emailId: String): LoginStepResult.NeedsTfaCode {
        val session = pendingTfa ?: throw IllegalStateException("Neprobíhá žádné 2FA ověření.")
        val settings = settingsStore.currentSettings()
        val localeCfg = settings.resolveLocaleConfig(session.locale)
        val lang = localeCfg.locale.substringBefore('_').lowercase()

        val phvToken = gigyaClient.sendTfaEmailCode(
            rootUrl = localeCfg.gigyaUrl,
            apiKey = localeCfg.gigyaApiKey,
            gigyaAssertion = session.gigyaAssertion,
            emailId = emailId,
            lang = lang,
            deviceIds = session.deviceIds
        )
        val obfuscated = session.emails.firstOrNull { it.id == emailId }?.obfuscated ?: session.email
        pendingTfa = session.copy(
            selectedEmailId = emailId,
            selectedEmailObfuscated = obfuscated,
            phvToken = phvToken
        )
        return LoginStepResult.NeedsTfaCode(obfuscated)
    }

    suspend fun resendTfaCode(): LoginStepResult.NeedsTfaCode {
        val session = pendingTfa ?: throw IllegalStateException("Neprobíhá žádné 2FA ověření.")
        val emailId = session.selectedEmailId ?: session.emails.firstOrNull()?.id
            ?: throw IllegalStateException("Není vybrán e-mail pro 2FA.")
        return selectTfaEmailAndSendCode(emailId)
    }

    suspend fun completeTfa(code: String, rememberDevice: Boolean = true): LoginStepResult.Success {
        val session = pendingTfa ?: throw IllegalStateException("Neprobíhá žádné 2FA ověření.")
        val phvToken = session.phvToken
            ?: throw IllegalStateException("Nejprve je nutné odeslat ověřovací kód.")

        val settings = settingsStore.currentSettings()
        val localeCfg = settings.resolveLocaleConfig(session.locale)

        val providerAssertion = gigyaClient.completeTfaEmailVerification(
            rootUrl = localeCfg.gigyaUrl,
            apiKey = localeCfg.gigyaApiKey,
            gigyaAssertion = session.gigyaAssertion,
            phvToken = phvToken,
            code = code,
            deviceIds = session.deviceIds
        )
        gigyaClient.finalizeTfa(
            rootUrl = localeCfg.gigyaUrl,
            apiKey = localeCfg.gigyaApiKey,
            gigyaAssertion = session.gigyaAssertion,
            providerAssertion = providerAssertion,
            regToken = session.regToken,
            rememberDevice = rememberDevice,
            deviceIds = session.deviceIds
        )

        // Replay login with the remembered device_ids to obtain login_token
        val loginToken = gigyaClient.login(
            rootUrl = localeCfg.gigyaUrl,
            apiKey = localeCfg.gigyaApiKey,
            loginId = session.email,
            password = session.password,
            deviceIds = session.deviceIds
        )

        val existingAccount = session.existingAccountLocalId?.let { dao.getAccountById(it) }
            ?: dao.getAccountByEmail(session.email)

        pendingTfa = null
        return finalizeAuthenticatedAccount(
            email = session.email,
            locale = localeCfg.locale,
            country = localeCfg.country,
            loginToken = loginToken,
            deviceIds = session.deviceIds,
            existingAccount = existingAccount
        )
    }

    private suspend fun finalizeAuthenticatedAccount(
        email: String,
        locale: String,
        country: String,
        loginToken: String,
        deviceIds: GigyaDeviceIds,
        existingAccount: AccountEntity?
    ): LoginStepResult.Success {
        val settings = settingsStore.currentSettings()
        val localeCfg = settings.resolveLocaleConfig(locale)

        val personId = gigyaClient.getAccountInfo(
            rootUrl = localeCfg.gigyaUrl,
            apiKey = localeCfg.gigyaApiKey,
            loginToken = loginToken
        )
        val jwtResult = gigyaClient.getJwt(
            rootUrl = localeCfg.gigyaUrl,
            apiKey = localeCfg.gigyaApiKey,
            loginToken = loginToken
        )

        val localId = existingAccount?.localId ?: UUID.randomUUID().toString()
        val account = AccountEntity(
            localId = localId,
            email = email,
            displayName = existingAccount?.displayName ?: email.substringBefore('@'),
            locale = locale,
            country = country,
            needsReauth = false,
            lastError = null,
            createdAtEpochMs = existingAccount?.createdAtEpochMs ?: System.currentTimeMillis()
        )
        dao.upsertAccount(account)

        vault.saveSecrets(
            localId,
            AccountSecrets(
                loginToken = loginToken,
                personId = personId,
                gmid = deviceIds.gmid,
                ucid = deviceIds.ucid,
                cachedJwt = jwtResult.idToken,
                jwtExpiresAtEpochSec = jwtResult.expiresAtEpochSec
            )
        )

        val count = syncVehiclesForAccount(localId)
        return LoginStepResult.Success(account = account, vehiclesFound = count)
    }

    /**
     * Returns a valid KamereonAuthContext for the specified account, refreshing its 15-minute
     * Gigya JWT automatically under a per-account Mutex so parallel vehicle calls stay clean.
     */
    suspend fun getValidKamereonAuth(accountLocalId: String, forceRefreshJwt: Boolean = false): KamereonAuthContext {
        val mutex = jwtLocks.computeIfAbsent(accountLocalId) { Mutex() }
        return mutex.withLock {
            val account = dao.getAccountById(accountLocalId)
                ?: throw AuthExpiredException("Účet nebyl nalezen.")
            val secrets = vault.loadSecrets(accountLocalId)
                ?: run {
                    dao.updateAccountAuthState(accountLocalId, true, "Chybí uložené tokeny – přihlaste se znovu.")
                    throw AuthExpiredException()
                }
            val loginToken = secrets.loginToken?.takeIf { it.isNotBlank() }
                ?: run {
                    dao.updateAccountAuthState(accountLocalId, true, "Přihlášení vypršelo – přihlaste se znovu.")
                    throw AuthExpiredException()
                }

            val settings = settingsStore.currentSettings()
            val localeCfg = settings.resolveLocaleConfig(account.locale)
            val nowSec = System.currentTimeMillis() / 1000L

            val jwt = if (!forceRefreshJwt &&
                !secrets.cachedJwt.isNullOrBlank() &&
                secrets.jwtExpiresAtEpochSec - 60L > nowSec
            ) {
                secrets.cachedJwt
            } else {
                try {
                    val fresh = gigyaClient.getJwt(
                        rootUrl = localeCfg.gigyaUrl,
                        apiKey = localeCfg.gigyaApiKey,
                        loginToken = loginToken
                    )
                    vault.saveSecrets(
                        accountLocalId,
                        secrets.copy(
                            cachedJwt = fresh.idToken,
                            jwtExpiresAtEpochSec = fresh.expiresAtEpochSec
                        )
                    )
                    if (account.needsReauth) {
                        dao.updateAccountAuthState(accountLocalId, false, null)
                    }
                    fresh.idToken
                } catch (e: AuthExpiredException) {
                    // Keep gmid/ucid so re-login can reuse the remembered device without 2FA
                    vault.saveSecrets(
                        accountLocalId,
                        secrets.copy(loginToken = null, cachedJwt = null, jwtExpiresAtEpochSec = 0L)
                    )
                    dao.updateAccountAuthState(accountLocalId, true, e.userMessage)
                    throw e
                }
            }

            KamereonAuthContext(
                rootUrl = localeCfg.kamereonUrl,
                apiKey = localeCfg.kamereonApiKey,
                country = account.country,
                gigyaJwt = jwt
            )
        }
    }

    suspend fun syncVehiclesForAccount(accountLocalId: String): Int {
        val auth = getValidKamereonAuth(accountLocalId)
        val secrets = vault.loadSecrets(accountLocalId)
            ?: throw AuthExpiredException("Chybí personId účtu.")
        val personId = secrets.personId?.takeIf { it.isNotBlank() }
            ?: throw AuthExpiredException("Chybí personId účtu.")

        val personResp = kamereonClient.getPerson(auth, personId)
        val accounts = personResp.accounts.orEmpty()
            .filter { !it.accountId.isNullOrBlank() }

        // Prefer MYRENAULT accounts first, then scan any other active accounts if none found
        val sortedAccounts = accounts.sortedByDescending { it.accountType.equals("MYRENAULT", ignoreCase = true) }
        val existingVehicles = dao.getVehiclesForAccount(accountLocalId).associateBy { it.vin }
        val discovered = mutableListOf<VehicleEntity>()
        var orderIdx = 0

        for (kamAccount in sortedAccounts) {
            val kamId = kamAccount.accountId ?: continue
            val vehiclesResp = try {
                kamereonClient.getAccountVehicles(auth, kamId)
            } catch (e: Exception) {
                logStore.log(
                    category = LogCategory.API,
                    method = "GET",
                    endpoint = "accounts/$kamId/vehicles",
                    message = "Přeskočen účet (${kamAccount.accountType}): ${e.message}"
                )
                continue
            }
            for (link in vehiclesResp.vehicleLinks.orEmpty()) {
                val vin = link.vin ?: link.vehicleDetails?.vin ?: continue
                if (discovered.any { it.vin == vin }) continue
                val details = link.vehicleDetails
                val prev = existingVehicles[vin]
                discovered.add(
                    VehicleEntity(
                        vin = vin,
                        accountLocalId = accountLocalId,
                        kamereonAccountId = kamId,
                        customName = prev?.customName,
                        brandLabel = details?.brand?.label ?: prev?.brandLabel,
                        modelLabel = details?.model?.label ?: prev?.modelLabel,
                        modelCode = details?.model?.code ?: prev?.modelCode,
                        registrationNumber = details?.registrationNumber ?: prev?.registrationNumber,
                        sortOrder = prev?.sortOrder ?: orderIdx++
                    )
                )
            }
        }

        if (discovered.isNotEmpty()) {
            dao.upsertVehicles(discovered)
            val currentSelected = settingsStore.currentSettings().selectedVehicleVin
            if (currentSelected.isNullOrBlank()) {
                settingsStore.setSelectedVehicleVin(discovered.first().vin)
            }
        }
        return discovered.size
    }

    suspend fun markAccountAuthExpired(accountLocalId: String, message: String) {
        dao.updateAccountAuthState(accountLocalId, true, message)
    }

    suspend fun removeAccount(accountLocalId: String) {
        val vehicles = dao.getVehiclesForAccount(accountLocalId)
        val selectedVin = settingsStore.currentSettings().selectedVehicleVin
        vault.deleteSecrets(accountLocalId)
        dao.deleteAccount(accountLocalId)
        jwtLocks.remove(accountLocalId)

        if (vehicles.any { it.vin == selectedVin }) {
            val remaining = dao.getVehiclesWithSnapshots()
            settingsStore.setSelectedVehicleVin(remaining.firstOrNull()?.vehicle?.vin)
        }
    }
}

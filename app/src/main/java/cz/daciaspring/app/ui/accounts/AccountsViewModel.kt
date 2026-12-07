package cz.daciaspring.app.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import cz.daciaspring.app.AppContainer
import cz.daciaspring.app.data.api.ApiConstants
import cz.daciaspring.app.data.api.SpringApiException
import cz.daciaspring.app.data.api.dto.GigyaTfaEmailDto
import cz.daciaspring.app.data.local.AccountEntity
import cz.daciaspring.app.data.local.VehicleWithSnapshot
import cz.daciaspring.app.data.repository.LoginStepResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed class LoginDialogStep {
    data object Closed : LoginDialogStep()
    data class Credentials(
        val email: String = "",
        val locale: String = ApiConstants.DEFAULT_LOCALE,
        val existingAccountLocalId: String? = null
    ) : LoginDialogStep()

    data class SelectTfaEmail(
        val emails: List<GigyaTfaEmailDto>
    ) : LoginDialogStep()

    data class EnterTfaCode(
        val obfuscatedEmail: String,
        val rememberDevice: Boolean = true
    ) : LoginDialogStep()
}

data class AccountsUiState(
    val accounts: List<AccountEntity> = emptyList(),
    val vehicles: List<VehicleWithSnapshot> = emptyList(),
    val loginStep: LoginDialogStep = LoginDialogStep.Closed,
    val isBusy: Boolean = false,
    val dialogError: String? = null,
    val snackbarMessage: String? = null
)

class AccountsViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _local = MutableStateFlow(LocalState())

    private data class LocalState(
        val loginStep: LoginDialogStep = LoginDialogStep.Closed,
        val isBusy: Boolean = false,
        val dialogError: String? = null,
        val snackbarMessage: String? = null
    )

    val uiState: StateFlow<AccountsUiState> = combine(
        container.accountRepository.observeAccounts(),
        container.vehicleRepository.observeVehicles(),
        _local
    ) { accounts, vehicles, local ->
        AccountsUiState(
            accounts = accounts,
            vehicles = vehicles,
            loginStep = local.loginStep,
            isBusy = local.isBusy,
            dialogError = local.dialogError,
            snackbarMessage = local.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AccountsUiState()
    )

    fun openAddAccountDialog() {
        viewModelScope.launch {
            val defaultLocale = container.settingsStore.currentSettings().locale
            container.accountRepository.cancelPendingTfa()
            _local.update {
                it.copy(
                    loginStep = LoginDialogStep.Credentials(locale = defaultLocale),
                    dialogError = null
                )
            }
        }
    }

    fun openReauthDialog(account: AccountEntity) {
        container.accountRepository.cancelPendingTfa()
        _local.update {
            it.copy(
                loginStep = LoginDialogStep.Credentials(
                    email = account.email,
                    locale = account.locale,
                    existingAccountLocalId = account.localId
                ),
                dialogError = null
            )
        }
    }

    fun closeLoginDialog() {
        container.accountRepository.cancelPendingTfa()
        _local.update { it.copy(loginStep = LoginDialogStep.Closed, dialogError = null, isBusy = false) }
    }

    fun submitCredentials(email: String, password: String, locale: String, existingAccountLocalId: String?) {
        if (email.isBlank() || password.isBlank()) {
            _local.update { it.copy(dialogError = "Vyplňte e-mail i heslo.") }
            return
        }
        viewModelScope.launch {
            _local.update { it.copy(isBusy = true, dialogError = null) }
            try {
                when (val result = container.accountRepository.startLogin(email, password, locale, existingAccountLocalId)) {
                    is LoginStepResult.Success -> {
                        _local.update {
                            it.copy(
                                isBusy = false,
                                loginStep = LoginDialogStep.Closed,
                                snackbarMessage = "Přihlášeno (${result.account.email}) · nalezeno vozů: ${result.vehiclesFound}"
                            )
                        }
                    }
                    is LoginStepResult.NeedsTfaEmailSelection -> {
                        _local.update {
                            it.copy(
                                isBusy = false,
                                loginStep = LoginDialogStep.SelectTfaEmail(result.emails)
                            )
                        }
                    }
                    is LoginStepResult.NeedsTfaCode -> {
                        _local.update {
                            it.copy(
                                isBusy = false,
                                loginStep = LoginDialogStep.EnterTfaCode(result.obfuscatedEmail)
                            )
                        }
                    }
                }
            } catch (e: SpringApiException) {
                _local.update { it.copy(isBusy = false, dialogError = e.userMessage) }
            } catch (e: Exception) {
                _local.update {
                    it.copy(isBusy = false, dialogError = e.localizedMessage ?: "Neočekávaná chyba přihlášení.")
                }
            }
        }
    }

    fun selectTfaEmail(emailId: String) {
        viewModelScope.launch {
            _local.update { it.copy(isBusy = true, dialogError = null) }
            try {
                val res = container.accountRepository.selectTfaEmailAndSendCode(emailId)
                _local.update {
                    it.copy(
                        isBusy = false,
                        loginStep = LoginDialogStep.EnterTfaCode(res.obfuscatedEmail)
                    )
                }
            } catch (e: SpringApiException) {
                _local.update { it.copy(isBusy = false, dialogError = e.userMessage) }
            } catch (e: Exception) {
                _local.update { it.copy(isBusy = false, dialogError = e.localizedMessage) }
            }
        }
    }

    fun resendTfaCode() {
        viewModelScope.launch {
            _local.update { it.copy(isBusy = true, dialogError = null) }
            try {
                val res = container.accountRepository.resendTfaCode()
                _local.update {
                    it.copy(
                        isBusy = false,
                        loginStep = LoginDialogStep.EnterTfaCode(res.obfuscatedEmail),
                        snackbarMessage = "Nový ověřovací kód byl odeslán na ${res.obfuscatedEmail}."
                    )
                }
            } catch (e: SpringApiException) {
                _local.update { it.copy(isBusy = false, dialogError = e.userMessage) }
            } catch (e: Exception) {
                _local.update { it.copy(isBusy = false, dialogError = e.localizedMessage) }
            }
        }
    }

    fun submitTfaCode(code: String, rememberDevice: Boolean) {
        if (code.trim().length < 4) {
            _local.update { it.copy(dialogError = "Zadejte ověřovací kód z e-mailu.") }
            return
        }
        viewModelScope.launch {
            _local.update { it.copy(isBusy = true, dialogError = null) }
            try {
                val res = container.accountRepository.completeTfa(code, rememberDevice)
                _local.update {
                    it.copy(
                        isBusy = false,
                        loginStep = LoginDialogStep.Closed,
                        snackbarMessage = "2FA dokončeno (${res.account.email}) · vozů: ${res.vehiclesFound}"
                    )
                }
            } catch (e: SpringApiException) {
                // On wrong OTP code (400006), stay on EnterTfaCode step so user can retry immediately
                _local.update { it.copy(isBusy = false, dialogError = e.userMessage) }
            } catch (e: Exception) {
                _local.update { it.copy(isBusy = false, dialogError = e.localizedMessage) }
            }
        }
    }

    fun syncAccountVehicles(accountLocalId: String) {
        viewModelScope.launch {
            _local.update { it.copy(isBusy = true) }
            try {
                val count = container.accountRepository.syncVehiclesForAccount(accountLocalId)
                _local.update {
                    it.copy(isBusy = false, snackbarMessage = "Seznam vozů aktualizován (nalezeno: $count).")
                }
            } catch (e: SpringApiException) {
                _local.update { it.copy(isBusy = false, snackbarMessage = e.userMessage) }
            } catch (e: Exception) {
                _local.update { it.copy(isBusy = false, snackbarMessage = e.localizedMessage) }
            }
        }
    }

    fun renameVehicle(vin: String, newName: String) {
        viewModelScope.launch {
            container.vehicleRepository.renameVehicle(vin, newName)
            _local.update { it.copy(snackbarMessage = "Název vozu byl uložen.") }
        }
    }

    fun removeAccount(accountLocalId: String) {
        viewModelScope.launch {
            container.accountRepository.removeAccount(accountLocalId)
            _local.update { it.copy(snackbarMessage = "Účet a jeho tokeny byly odebrány.") }
        }
    }

    fun clearSnackbar() {
        _local.update { it.copy(snackbarMessage = null) }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AccountsViewModel(container) as T
        }
    }
}

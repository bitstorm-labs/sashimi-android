package dev.bitstorm.sashimi.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.di.ServiceLocator

/** Builds [AuthViewModel] from the process-wide graph (ServiceLocator). [forTelevision] turns Quick Connect on. */
class AuthViewModelFactory(
    private val forTelevision: Boolean = false,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val client = ServiceLocator.client
        val session = ServiceLocator.session
        return AuthViewModel(
            client = client,
            session = session,
            quickConnectService = if (forTelevision) JellyfinQuickConnectSignInService(client, session) else null,
            startsWithQuickConnect = forTelevision,
        ) as T
    }
}

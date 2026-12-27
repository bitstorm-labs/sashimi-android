package dev.bitstorm.sashimi.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.di.ServiceLocator

/** Builds [AuthViewModel] from the process-wide graph (ServiceLocator). [forTelevision] starts with a Quick Connect code. */
class AuthViewModelFactory(
    private val forTelevision: Boolean = false,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val client = ServiceLocator.jellyfin
        val session = ServiceLocator.session
        return AuthViewModel(
            client = client,
            session = session,
            quickConnectService = JellyfinQuickConnectSignInService(client, session),
            startsWithQuickConnect = forTelevision,
            localNetworks = ServiceLocator.localNetworks,
        ) as T
    }
}

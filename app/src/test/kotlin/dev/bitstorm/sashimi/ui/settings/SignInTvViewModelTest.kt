package dev.bitstorm.sashimi.ui.settings

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectApprovalClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private object NeverAskedClient : QuickConnectApprovalClient {
    override suspend fun isQuickConnectEnabled(): Boolean = error("not asked")

    override suspend fun authorizeQuickConnect(code: String): Boolean = error("not asked")
}

/**
 * On a phone, rotating swaps the bottom bar for the side rail and MainScreen
 * rebuilds the nav host: SettingsScreen is composed afresh and its
 * `rememberSaveable` state is gone, but the Settings back-stack entry (and its
 * ViewModelStore) is the same. The open sheet and the code must live there.
 */
class SignInTvViewModelTest {
    private val factory = viewModelFactory { initializer { SignInTvViewModel(NeverAskedClient) } }

    @Test
    fun `the open sheet and typed code survive Settings being composed again`() {
        val entryStore = ViewModelStore()

        val first = ViewModelProvider.create(entryStore, factory)[SignInTvViewModel::class]
        first.open()
        first.setCode("123")

        // The rebuilt SettingsScreen asks the same entry for its ViewModel.
        val again = ViewModelProvider.create(entryStore, factory)[SignInTvViewModel::class]
        assertSame(first, again)
        assertTrue(again.state.value.isOpen)
        assertEquals("123", again.state.value.code)

        again.close()
        assertFalse(again.state.value.isOpen)
        entryStore.clear()
    }
}

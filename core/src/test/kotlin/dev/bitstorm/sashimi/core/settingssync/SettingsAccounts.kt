package dev.bitstorm.sashimi.core.settingssync

import android.content.Context
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.session.PrefsHomeRowStore
import dev.bitstorm.sashimi.core.settings.AppSettings

/** The settings and Home rows as the app builds them, for whoever [account] says is signed in. */
internal class SettingsAccounts(
    context: Context,
    account: () -> String?,
    saved: () -> List<String>,
    changed: (String) -> Unit,
) {
    val settings = AppSettings(context, account = account, savedAccounts = saved).also { it.onSyncedSettingChanged = changed }
    val rows = HomeRowSettings(SyncingHomeRowStore(PrefsHomeRowStore(context, account, saved), changed), account)
    val synced = AppSyncedSettings(settings, rows)

    fun accountChanged() {
        rows.accountChanged()
        settings.accountChanged()
    }
}

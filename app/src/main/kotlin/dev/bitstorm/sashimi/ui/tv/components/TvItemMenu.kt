package dev.bitstorm.sashimi.ui.tv.components

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.ItemContextAction
import dev.bitstorm.sashimi.core.detail.ItemContextActions
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.labelAndIcon
import dev.bitstorm.sashimi.ui.components.runServerAction
import dev.bitstorm.sashimi.ui.components.words
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Builds a card's menu; the second argument removes it from Continue Watching, where it is on that row. */
typealias TvItemMenu = (item: BaseItemDto, onRemove: (() -> Unit)?) -> List<TvMenuRow>

/**
 * The phone's poster menu ([ItemContextActions]) for a remote, without Download.
 * [onChanged] runs with the title once the server has the change, so the page can show it.
 */
@Composable
fun rememberTvItemMenu(
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
    onChanged: (BaseItemDto) -> Unit,
): TvItemMenu {
    val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    // Read so that the rows are in the language of the moment.
    LocalConfiguration.current
    val resources = LocalContext.current.resources
    val open = rememberTvSlowOpen()
    return { item, onRemove ->
        tvItemMenuRows(resources, item, isAdmin, onRemove, ServiceLocator.client.capabilities) { action ->
            // A change runs in the app's scope: choosing closes the menu, and it must still finish.
            if (action == ItemContextAction.PLAY) {
                open {
                    ItemContextActions
                        .playTarget(
                            ServiceLocator.client,
                            item,
                        ) { TvToast.show(context, it.words.resolve(context.resources), isFailure = true) }
                        ?.let { { onPlay(it.itemId, it.fromBeginning) } }
                }
            } else {
                val person = TvToast.person
                ServiceLocator.appScope.launch(Dispatchers.Main) {
                    runServerAction(action, item, {
                        onChanged(item)
                    }) { TvToast.show(context, it.resolve(context.resources), isFailure = true, person = person) }
                }
            }
        }
    }
}

internal fun tvItemMenuRows(
    resources: Resources,
    item: BaseItemDto,
    isAdmin: Boolean,
    onRemove: (() -> Unit)?,
    capabilities: ServerCapabilities = ServerCapabilities.JELLYFIN,
    onAction: (ItemContextAction) -> Unit,
): List<TvMenuRow> {
    val actions =
        ItemContextActions
            .available(item, online = true, isAdmin = isAdmin, hasDownload = false, capabilities = capabilities)
            .filterNot { it == ItemContextAction.DOWNLOAD }
    val remove =
        onRemove?.let {
            TvMenuRow(resources.getString(R.string.detail_menu_remove_continue_watching), Icons.Filled.RemoveCircleOutline, onClick = it)
        }
    return listOfNotNull(remove) +
        actions.mapIndexed { index, action ->
            val (labelRes, icon) = action.labelAndIcon()
            TvMenuRow(
                label = resources.getString(labelRes),
                icon = icon,
                startsGroup = if (index == 0) remove != null else actions[index - 1].group != action.group,
                onClick = { onAction(action) },
            )
        }
}

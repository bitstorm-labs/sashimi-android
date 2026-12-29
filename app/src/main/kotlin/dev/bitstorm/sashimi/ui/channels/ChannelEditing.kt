package dev.bitstorm.sashimi.ui.channels

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelChoice
import dev.bitstorm.sashimi.core.channels.ChannelChoices
import dev.bitstorm.sashimi.core.channels.ChannelEditor
import dev.bitstorm.sashimi.core.channels.ChannelEditorState
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.channels.ChannelTrouble
import dev.bitstorm.sashimi.core.channels.ManagedChannel
import dev.bitstorm.sashimi.core.channels.ManagedDaypart
import dev.bitstorm.sashimi.core.channels.ManagedTitle
import dev.bitstorm.sashimi.core.channels.TitleOnAir
import dev.bitstorm.sashimi.core.channels.channelInitials
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.lists.launchForGood
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What the pages about the channels can do, so they can be tested without a server. */
internal class ChannelEditorActions(
    val onRetry: () -> Unit = {},
    val onToggle: (ChannelChoice) -> Unit = {},
    val onCreate: (name: String, logo: String?, onMade: () -> Unit) -> Unit = { _, _, _ -> },
    val onRename: (channelId: String, name: String) -> Unit = { _, _ -> },
    /** Null is no logo. */
    val onLogo: (channelId: String, logo: String?) -> Unit = { _, _ -> },
    val onRemove: (channelId: String, ManagedTitle, daypart: Int) -> Unit = { _, _, _ -> },
    val onDelete: (channelId: String) -> Unit = {},
    val onFailureSeen: () -> Unit = {},
)

/** The channels for as long as a page about them is open, and with [title] what is put on them. */
internal class ChannelEditorViewModel(
    title: ChannelTitle?,
) : ViewModel() {
    private val session = ServiceLocator.jellyfin.forThisSession()
    private val editor: ChannelEditor = ServiceLocator.channelManagement.editor(title)
    val state = editor.state

    val actions =
        ChannelEditorActions(
            onRetry = ::load,
            onToggle = { choice -> change { toggle(choice) } },
            onCreate = { name, logo, onMade ->
                change {
                    // Not on somebody who has gone on to another page.
                    if (create(name, logo) != null && viewModelScope.isActive) onMade()
                }
            },
            onRename = { id, name -> change { rename(id, name) } },
            onLogo = { id, logo -> change { setLogo(id, logo) } },
            onRemove = { id, title, daypart -> change { remove(id, title, daypart) } },
            onDelete = { id -> change { delete(id) } },
            onFailureSeen = editor::failureSeen,
        )

    /** Whenever its page comes up: somebody else can have changed them since. */
    fun open() {
        load()
        viewModelScope.launch(session) { editor.loadLogos() }
    }

    private fun load() {
        viewModelScope.launch(session) { editor.load() }
    }

    private fun change(work: suspend ChannelEditor.() -> Unit) {
        launchForGood(session) { editor.work() }
    }

    class Factory(
        private val title: ChannelTitle?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ChannelEditorViewModel(title) as T
    }
}

/** Something to ask about before it is done. */
internal sealed interface ChannelQuestion {
    val title: UiText
    val text: UiText

    /** What the button says that does it. */
    val confirmRes: Int

    data class Delete(
        val channel: ManagedChannel,
    ) : ChannelQuestion {
        override val title get() = uiText(R.string.channels_delete_named, channel.name)
        override val text get() = uiText(R.string.channels_delete_text)
        override val confirmRes get() = R.string.channels_delete
    }

    data class OffAir(
        val channelName: String,
        val titleName: String,
        val onConfirm: () -> Unit,
    ) : ChannelQuestion {
        override val title get() = uiText(R.string.channels_off_air_title, channelName)
        override val text get() = uiText(R.string.channels_off_air_text, titleName, channelName)
        override val confirmRes get() = R.string.common_remove
    }
}

/** Asks first when [choice] would leave the channel with nothing to air. */
internal fun ChannelEditorState.questionAbout(
    choice: ChannelChoice,
    title: ChannelTitle,
    onConfirm: () -> Unit,
): ChannelQuestion? =
    channel(choice.channelId)
        ?.takeIf { choice.onAir == TitleOnAir.ADDED && it.goesOffAirWithout(title.id, choice.daypart) }
        ?.let { ChannelQuestion.OffAir(it.name, title.name, onConfirm) }

internal fun ManagedChannel.questionAbout(
    title: ManagedTitle,
    daypart: Int,
    onConfirm: () -> Unit,
): ChannelQuestion? = takeIf { it.goesOffAirWithout(title.id, daypart) }?.let { ChannelQuestion.OffAir(it.name, title.name, onConfirm) }

/** Why the channels can't be shown. */
internal fun ChannelTrouble.whyNotLoaded(): UiText = why(uiText(R.string.channels_load_failed))

/** What to say after a change that came to nothing. */
internal fun ChannelTrouble.whyNotChanged(): UiText = why(uiText(R.string.channels_change_failed))

private fun ChannelTrouble.why(what: UiText): UiText {
    val why =
        when (this) {
            is ChannelTrouble.Server -> return failed(failure, what)
            is ChannelTrouble.InItsWords -> UiText.Raw(words)
            ChannelTrouble.NotAccepted -> uiText(R.string.channels_not_accepted)
            ChannelTrouble.NotAdmin -> uiText(R.string.channels_not_admin)
            ChannelTrouble.PluginTooOld -> uiText(R.string.channels_plugin_too_old)
            ChannelTrouble.Gone -> uiText(R.string.channels_gone)
        }
    return UiText.Sentences(listOf(what, why))
}

/** "12 titles added", or "Scheduled · 3 dayparts · 12 titles added". */
internal fun ManagedChannel.summary(): UiText {
    val added = uiPlural(R.plurals.channels_titles_added, addedCount)
    if (!isScheduled) return added
    return uiText(R.string.channels_scheduled_summary, uiPlural(R.plurals.channels_dayparts, dayparts.size), added)
}

/** Under a channel in Add to Channel: which dayparts have the title, or why it is on. */
internal fun ChannelChoices.note(): UiText? {
    val single = single
    if (single != null) return single.via()
    val added = choices.filter { it.onAir == TitleOnAir.ADDED }
    return when {
        added.isNotEmpty() -> UiText.Raw("✓ " + added.joinToString(", ") { it.name })
        choices.any { it.onAir == TitleOnAir.BY_RULE } -> uiText(R.string.channels_by_rule)
        else -> uiText(R.string.channels_pick_daypart)
    }
}

/** "(via Science Fiction)" for a title that a rule has put there. */
internal fun ChannelChoice.via(): UiText? =
    if (onAir != TitleOnAir.BY_RULE) {
        null
    } else {
        rule?.let { uiText(R.string.channels_via_named, it) } ?: uiText(R.string.channels_via_rule)
    }

/** "6:00 PM – 11:00 PM · Seasonal", "All day". */
internal fun ManagedDaypart.schedule(
    use24Hour: Boolean,
    resources: Resources,
): String {
    val hours =
        if (isAllDay) {
            resources.getString(
                R.string.channels_all_day,
            )
        } else {
            "${clock(startMinutes, use24Hour)} – ${clock(endMinutes, use24Hour)}"
        }
    return listOfNotNull(hours, resources.getString(R.string.channels_seasonal).takeIf { isSeasonal }).joinToString(" · ")
}

/** Midnight at the end of a day is the one the next begins with. */
private fun clock(
    minutes: Int,
    use24Hour: Boolean,
): String {
    val time = LocalTime.MIDNIGHT.plusMinutes(minutes.toLong())
    return ClockFormat.time(LocalDate.of(2026, 1, 1).atTime(time).atZone(ZoneId.of("UTC")), use24Hour)
}

/** "Series · 2018". */
internal fun ManagedTitle.facts(resources: Resources): String {
    val kind =
        when (type) {
            ItemType.SERIES.wireName -> R.string.search_kind_series
            ItemType.MOVIE.wireName -> R.string.search_kind_movie
            else -> null
        }
    return listOfNotNull(kind?.let(resources::getString), year?.toString()).joinToString(" · ")
}

/** One of the plugin's logos by its [key]; [name]'s first letters without one, or while there is no picture. */
@Composable
internal fun ChannelLogoMark(
    key: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
) = Box(modifier.size(size).clearAndSetSemantics {}, Alignment.Center) {
    val url = key?.ifEmpty { null }?.let { LocalImageUrls.current.channelLogo(it) }
    var isThere by remember(url) { mutableStateOf(url != null) }
    if (isThere) {
        AsyncImage(url, contentDescription = null, Modifier.size(size), contentScale = ContentScale.Fit, onError = { isThere = false })
    } else {
        Box(Modifier.size(size).background(Color.White.copy(alpha = 0.12f), CircleShape), Alignment.Center) {
            // As big as the circle allows, whatever the size of the text around it.
            val letters = with(LocalDensity.current) { (size * LETTERS_SHARE).toSp() }
            Text(
                channelInitials(name).ifEmpty { "?" },
                color = Color.White.copy(alpha = 0.85f),
                fontSize = letters,
                lineHeight = letters,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

private const val LETTERS_SHARE = 0.34f

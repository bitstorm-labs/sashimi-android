package dev.bitstorm.sashimi.ui.plugins

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.plugins.PluginBadge
import dev.bitstorm.sashimi.core.plugins.PluginDetail
import dev.bitstorm.sashimi.core.plugins.PluginStatus
import dev.bitstorm.sashimi.core.plugins.SashimiPlugin
import dev.bitstorm.sashimi.core.plugins.ServerPluginRow
import dev.bitstorm.sashimi.core.plugins.ServerPluginsReport
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText

internal val SashimiPlugin.titleWords: UiText
    get() =
        when (this) {
            // Our own product's name.
            SashimiPlugin.LISTS -> UiText.Raw("Sashimi Lists")
            SashimiPlugin.CONTINUE_WATCHING -> uiText(R.string.settings_plugin_continue_watching_title)
            SashimiPlugin.CHANNELS -> uiText(R.string.settings_plugin_channels_title)
            SashimiPlugin.THEME_SONGS -> uiText(R.string.settings_plugin_theme_songs_title)
            SashimiPlugin.SKIP_SEGMENTS -> uiText(R.string.settings_plugin_skip_segments_title)
        }

/** A plugin's sentences: what it is for, and what is lost without it for each reason. */
private class PluginSentences(
    val purpose: Int,
    val untilInstalled: Int,
    val restart: Int,
    val disabled: Int,
    val notSupported: Int,
    val malfunctioned: Int,
    val deleted: Int,
)

private val SashimiPlugin.sentences: PluginSentences
    get() =
        when (this) {
            SashimiPlugin.LISTS ->
                PluginSentences(
                    R.string.settings_plugin_lists_purpose,
                    R.string.settings_plugin_lists_lost_until_installed,
                    R.string.settings_plugin_lists_lost_restart,
                    R.string.settings_plugin_lists_lost_disabled,
                    R.string.settings_plugin_lists_lost_not_supported,
                    R.string.settings_plugin_lists_lost_malfunctioned,
                    R.string.settings_plugin_lists_lost_deleted,
                )
            SashimiPlugin.CONTINUE_WATCHING ->
                PluginSentences(
                    R.string.settings_plugin_continue_watching_purpose,
                    R.string.settings_plugin_continue_watching_lost_until_installed,
                    R.string.settings_plugin_continue_watching_lost_restart,
                    R.string.settings_plugin_continue_watching_lost_disabled,
                    R.string.settings_plugin_continue_watching_lost_not_supported,
                    R.string.settings_plugin_continue_watching_lost_malfunctioned,
                    R.string.settings_plugin_continue_watching_lost_deleted,
                )
            SashimiPlugin.CHANNELS ->
                PluginSentences(
                    R.string.settings_plugin_channels_purpose,
                    R.string.settings_plugin_channels_lost_until_installed,
                    R.string.settings_plugin_channels_lost_restart,
                    R.string.settings_plugin_channels_lost_disabled,
                    R.string.settings_plugin_channels_lost_not_supported,
                    R.string.settings_plugin_channels_lost_malfunctioned,
                    R.string.settings_plugin_channels_lost_deleted,
                )
            SashimiPlugin.THEME_SONGS ->
                PluginSentences(
                    R.string.settings_plugin_theme_songs_purpose,
                    R.string.settings_plugin_theme_songs_lost_until_installed,
                    R.string.settings_plugin_theme_songs_lost_restart,
                    R.string.settings_plugin_theme_songs_lost_disabled,
                    R.string.settings_plugin_theme_songs_lost_not_supported,
                    R.string.settings_plugin_theme_songs_lost_malfunctioned,
                    R.string.settings_plugin_theme_songs_lost_deleted,
                )
            SashimiPlugin.SKIP_SEGMENTS ->
                PluginSentences(
                    R.string.settings_plugin_skip_segments_purpose,
                    R.string.settings_plugin_skip_segments_lost_until_installed,
                    R.string.settings_plugin_skip_segments_lost_restart,
                    R.string.settings_plugin_skip_segments_lost_disabled,
                    R.string.settings_plugin_skip_segments_lost_not_supported,
                    R.string.settings_plugin_skip_segments_lost_malfunctioned,
                    R.string.settings_plugin_skip_segments_lost_deleted,
                )
        }

internal val ServerPluginRow.detailWords: UiText
    get() {
        val of = plugin.sentences
        return uiText(
            when (val said = detail) {
                PluginDetail.Purpose -> of.purpose
                PluginDetail.LostUntilInstalled -> of.untilInstalled
                is PluginDetail.LostWhile ->
                    when (said.status) {
                        PluginStatus.RESTART -> of.restart
                        PluginStatus.DISABLED -> of.disabled
                        PluginStatus.NOT_SUPPORTED -> of.notSupported
                        PluginStatus.MALFUNCTIONED -> of.malfunctioned
                        PluginStatus.DELETED -> of.deleted
                        // These lose nothing.
                        PluginStatus.ACTIVE, PluginStatus.UNKNOWN, PluginStatus.SUPERSEDED -> of.purpose
                    }
            },
        )
    }

private val PluginStatus.words: UiText
    get() =
        uiText(
            when (this) {
                PluginStatus.ACTIVE -> R.string.settings_plugin_status_active
                PluginStatus.RESTART -> R.string.settings_plugin_status_restart
                PluginStatus.DISABLED -> R.string.settings_plugin_status_disabled
                PluginStatus.NOT_SUPPORTED -> R.string.settings_plugin_status_not_supported
                PluginStatus.MALFUNCTIONED -> R.string.settings_plugin_status_malfunctioned
                PluginStatus.DELETED -> R.string.settings_plugin_status_deleted
                PluginStatus.UNKNOWN -> R.string.settings_plugin_status_unknown
                PluginStatus.SUPERSEDED -> R.string.settings_plugin_status_superseded
            },
        )

internal val ServerPluginRow.badgeWords: UiText
    get() =
        when (val said = badge) {
            is PluginBadge.Status -> said.status.words
            is PluginBadge.ServerStatus -> UiText.Raw(said.text)
            is PluginBadge.Providers -> uiPlural(R.plurals.settings_plugin_providers, said.active)
            PluginBadge.Detected -> uiText(R.string.settings_plugin_detected)
            PluginBadge.NotDetected -> uiText(R.string.settings_plugin_not_detected)
            PluginBadge.OnlyAdminCanCheck -> uiText(R.string.settings_plugin_admin_only)
            PluginBadge.NotInstalled -> uiText(R.string.settings_plugin_not_installed)
        }

/** "3 of 4 found on Fable House · 1 needs attention", of those that could be checked. */
internal val ServerPluginsReport.summaryWords: UiText
    get() {
        val id = if (isAdmin) R.plurals.settings_plugins_found else R.plurals.settings_plugins_detected
        val of = uiPlural(id, found, found, checked, serverName)
        if (needingAttention == 0) return of
        val attention = uiPlural(R.plurals.settings_plugins_need_attention, needingAttention)
        return uiText(R.string.settings_two_facts, of, attention)
    }

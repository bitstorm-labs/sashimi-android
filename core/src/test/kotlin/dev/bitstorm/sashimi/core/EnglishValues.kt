package dev.bitstorm.sashimi.core

import dev.bitstorm.sashimi.core.admin.AdminText
import dev.bitstorm.sashimi.core.admin.AdminWord
import dev.bitstorm.sashimi.core.plugins.PluginBadge
import dev.bitstorm.sashimi.core.plugins.PluginDetail
import dev.bitstorm.sashimi.core.plugins.PluginStatus
import dev.bitstorm.sashimi.core.plugins.SashimiPlugin
import dev.bitstorm.sashimi.core.plugins.ServerPluginRow
import dev.bitstorm.sashimi.core.plugins.ServerPluginsReport
import dev.bitstorm.sashimi.core.server.ServerNote

/*
 * The typed values as English sentences, so that a test reads as the screen does.
 * What the app really shows for each is pinned by its own tests.
 */

val AdminText.en: String
    get() =
        when (this) {
            is AdminText.Raw -> value
            is AdminText.Joined -> parts.joinToString(separator) { it.en }
            is AdminText.Words -> words
        }

private val AdminText.Words.words: String
    get() {
        val first = args.firstOrNull()?.en
        val second = args.getOrNull(1)?.en
        return when (word) {
            AdminWord.NOW -> "now"
            AdminWord.AGE_MINUTES -> "$count m"
            AdminWord.AGE_HOURS -> "$count h"
            AdminWord.AGE_DAYS -> "$count d"
            AdminWord.SCAN_NEVER_RUN -> "Never run"
            AdminWord.SCAN_JUST_NOW -> "$first · just now"
            AdminWord.SCAN_AGO -> "$first · $second ago"
            AdminWord.DIRECT_PLAY -> "Direct play"
            AdminWord.CONVERTING_AUDIO -> "Converting audio"
            AdminWord.CONVERTING_VIDEO -> "Converting video"
            AdminWord.PILL_DIRECT_PLAY -> "Direct Play"
            AdminWord.PILL_AUDIO_ONLY -> "Audio only"
            AdminWord.PILL_TRANSCODE -> "TC"
            AdminWord.PILL_HARDWARE -> "HW"
            AdminWord.REMUX -> "Remux"
            AdminWord.CONVERTING -> "Converting"
            AdminWord.PLAYS_AS_IS -> "Plays as-is"
            AdminWord.LOCAL -> "Local"
            AdminWord.REMOTE -> "Remote"
            AdminWord.MOVIE -> "Movie"
            AdminWord.MOVIE_OF_YEAR -> "Movie · $first"
            AdminWord.PERCENT -> "$count%"
            AdminWord.NOTHING_PLAYING -> "Nothing playing"
            AdminWord.NOBODY_WATCHING -> "Nobody's watching"
            AdminWord.STREAMING -> "$count streaming"
            AdminWord.CONVERTING_COUNT -> "$count converting"
            AdminWord.BITRATE_OUT -> "$first out"
            AdminWord.USER -> "User"
            AdminWord.VIEWER -> "Viewer"
            AdminWord.DEVICE -> "Device"
            AdminWord.APP -> "App"
            AdminWord.PROGRESS -> "Progress"
            AdminWord.PLAY_MODE -> "Play mode"
            AdminWord.DETAIL -> "Detail"
            AdminWord.WHY -> "Why"
            AdminWord.BITRATE -> "Bitrate"
            AdminWord.SOURCE_VIDEO -> "Source video"
            AdminWord.SOURCE_AUDIO -> "Source audio"
            AdminWord.SENDING -> "Sending"
            AdminWord.SENT_AS -> "Sent as"
            AdminWord.HARDWARE -> "Hardware"
            AdminWord.POSITION -> "Position"
            AdminWord.STATE -> "State"
            AdminWord.PAUSED -> "Paused"
            AdminWord.REMOTE_CONTROL -> "Remote control"
            AdminWord.YES -> "Yes"
            AdminWord.NOT_SUPPORTED_BY_APP -> "Not supported by this app"
            AdminWord.HARDWARE_OFF -> "Off"
            AdminWord.CACHE_STORAGE -> "Transcode & cache"
            AdminWord.TASK_FAILED -> "$first failed"
            AdminWord.SIGN_IN_FAILED -> "Failed sign-in for “$first”"
            AdminWord.SIGN_INS_FAILED -> "$count failed sign-ins for “$first”"
            AdminWord.STORAGE_LABEL_FULL -> "$first $count% full"
            AdminWord.STORAGE_PERCENT_FULL -> "$count% full"
            AdminWord.STORAGE_FREE_OF -> "$first free of $second"
            AdminWord.LIBRARY_SCAN -> "Library scan"
            AdminWord.HARDWARE_TRANSCODING -> "Hardware transcoding"
            AdminWord.HARDWARE_TRANSCODING_NAMED -> "Hardware transcoding ($first)"
            AdminWord.HARDWARE_READY -> "Ready"
            AdminWord.HARDWARE_IN_USE -> "In use · $count ${if (count == 1) "stream" else "streams"}"
            AdminWord.REASON_CONTAINER -> "Container not supported"
            AdminWord.REASON_VIDEO_FORMAT -> "Video format not supported"
            AdminWord.REASON_AUDIO_FORMAT -> "Audio format not supported"
            AdminWord.REASON_SUBTITLES -> "Subtitles burned in"
            AdminWord.REASON_EXTERNAL_AUDIO -> "External audio track"
            AdminWord.REASON_EXTRA_AUDIO -> "Extra audio track not supported"
            AdminWord.REASON_VIDEO_PROFILE -> "Video profile not supported"
            AdminWord.REASON_VIDEO_LEVEL -> "Video level not supported"
            AdminWord.REASON_RESOLUTION -> "Resolution too high"
            AdminWord.REASON_BIT_DEPTH -> "Bit depth not supported"
            AdminWord.REASON_FRAME_RATE -> "Frame rate not supported"
            AdminWord.REASON_REF_FRAMES -> "Too many reference frames"
            AdminWord.REASON_ANAMORPHIC -> "Anamorphic video not supported"
            AdminWord.REASON_INTERLACED -> "Interlaced video"
            AdminWord.REASON_AUDIO_CHANNELS -> "Too many audio channels"
            AdminWord.REASON_AUDIO_PROFILE -> "Audio profile not supported"
            AdminWord.REASON_SAMPLE_RATE -> "Sample rate not supported"
            AdminWord.REASON_AUDIO_BIT_DEPTH -> "Audio bit depth not supported"
            AdminWord.REASON_BITRATE_CAP -> "Bitrate cap"
            AdminWord.REASON_VIDEO_BITRATE -> "Video bitrate too high"
            AdminWord.REASON_AUDIO_BITRATE -> "Audio bitrate too high"
            AdminWord.REASON_UNKNOWN_VIDEO -> "Unknown video stream"
            AdminWord.REASON_UNKNOWN_AUDIO -> "Unknown audio stream"
            AdminWord.REASON_DIRECT_PLAY_ERROR -> "Direct play failed"
            AdminWord.REASON_CODEC_TAG -> "Video codec tag not supported"
            AdminWord.REASON_STREAM_COUNT -> "Too many streams"
        }
    }

private val PluginStatus.en: String
    get() =
        when (this) {
            PluginStatus.ACTIVE -> "Active"
            PluginStatus.RESTART -> "Restart needed"
            PluginStatus.DISABLED -> "Disabled"
            PluginStatus.NOT_SUPPORTED -> "Not supported"
            PluginStatus.MALFUNCTIONED -> "Failed to load"
            PluginStatus.DELETED -> "Removed on restart"
            PluginStatus.UNKNOWN -> "Unknown"
            PluginStatus.SUPERSEDED -> "Superseded"
        }

val ServerPluginRow.badgeEn: String
    get() =
        when (val said = badge) {
            is PluginBadge.Status -> said.status.en
            is PluginBadge.ServerStatus -> said.text
            is PluginBadge.Providers -> if (said.active == 1) "1 provider" else "${said.active} providers"
            PluginBadge.Detected -> "Detected"
            PluginBadge.NotDetected -> "Not detected"
            PluginBadge.OnlyAdminCanCheck -> "Only an admin can check this"
            PluginBadge.NotInstalled -> "Not installed"
        }

private val SashimiPlugin.purposeAndLoss: Pair<String, String>
    get() =
        when (this) {
            SashimiPlugin.LISTS ->
                "Shared lists, list owners, the Watchlist and Wrapped" to
                    "Shared lists won't show who owns them, and there's no Watchlist or Wrapped"
            SashimiPlugin.CONTINUE_WATCHING ->
                "Server-ranked Continue Watching, Remove from row" to "Continue Watching falls back to the app's own order"
            SashimiPlugin.CHANNELS -> "SashimiTV channels and the guide" to "SashimiTV channels won't appear"
            SashimiPlugin.THEME_SONGS -> "Theme music on show pages" to "Show pages stay silent"
            SashimiPlugin.SKIP_SEGMENTS -> "Skip Intro / Skip Credits buttons" to "Skip Intro and Skip Credits won't appear"
        }

val ServerPluginRow.detailEn: String
    get() {
        val (purpose, loss) = plugin.purposeAndLoss
        return when (val said = detail) {
            PluginDetail.Purpose -> purpose
            PluginDetail.LostUntilInstalled -> "$loss until this is installed"
            is PluginDetail.LostWhile ->
                loss +
                    when (said.status) {
                        PluginStatus.RESTART -> " until Jellyfin restarts"
                        PluginStatus.DISABLED -> " while it's disabled"
                        PluginStatus.NOT_SUPPORTED -> ": it doesn't support this Jellyfin version"
                        PluginStatus.MALFUNCTIONED -> ": Jellyfin couldn't load it"
                        PluginStatus.DELETED -> " after the next restart"
                        else -> error("${said.status} loses nothing")
                    }
        }
    }

val ServerPluginsReport.summary: String
    get() {
        val of = "$found of $checked ${if (isAdmin) "found" else "detected"} on $serverName"
        return when (needingAttention) {
            0 -> of
            1 -> "$of · 1 needs attention"
            else -> "$of · $needingAttention need attention"
        }
    }

val ServerNote.en: String
    get() =
        when (this) {
            is ServerNote.SavedAt ->
                "Same name as your saved server at $address" + if (isDifferentServer) ", but a different server" else ""
            ServerNote.SavedHereButDifferent -> "Same name and address as your saved server, but a different server"
            ServerNote.SameNameHere -> "Another server here has the same name"
        }

package dev.bitstorm.sashimi.ui.admin

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.admin.AdminText
import dev.bitstorm.sashimi.core.admin.AdminWord

/**
 * The dashboard's words in the viewer's language. [spoken]: for a screen reader, to which
 * "16 m" is a length, so ages are said in full.
 */
internal fun AdminText.resolve(
    resources: Resources,
    spoken: Boolean = false,
): String =
    when (this) {
        is AdminText.Raw -> value
        is AdminText.Joined -> parts.joinToString(separator) { it.resolve(resources, spoken) }
        is AdminText.Words -> resolveWords(resources, spoken)
    }

@Composable
@ReadOnlyComposable
internal fun AdminText.asString(): String {
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    return resolve(LocalResources.current)
}

private fun AdminText.Words.resolveWords(
    resources: Resources,
    spoken: Boolean,
): String {
    val number = listOfNotNull<Any>(count)
    val all = (number + args.map { it.resolve(resources, spoken) }).toTypedArray()
    if (spoken && count != null) {
        val length =
            when (word) {
                AdminWord.AGE_MINUTES -> R.plurals.common_spoken_minutes
                AdminWord.AGE_HOURS -> R.plurals.common_spoken_hours
                AdminWord.AGE_DAYS -> R.plurals.admin_spoken_days
                else -> null
            }
        if (length != null) return resources.getQuantityString(length, count!!, count)
    }
    // A storage line names its disk first and then says how full it is.
    if (word == AdminWord.STORAGE_LABEL_FULL) {
        return resources.getString(R.string.admin_storage_label_full, args.single().resolve(resources, spoken), count)
    }
    // The number comes first in a counted phrase, and the name after it.
    val plural = word.pluralId
    return if (plural != null) {
        resources.getQuantityString(plural, checkNotNull(count), *all)
    } else if (all.isEmpty()) {
        resources.getString(word.stringId)
    } else {
        resources.getString(word.stringId, *all)
    }
}

private val AdminWord.pluralId: Int?
    get() =
        when (this) {
            AdminWord.STREAMING -> R.plurals.admin_count_streaming
            AdminWord.CONVERTING_COUNT -> R.plurals.admin_count_converting
            AdminWord.SIGN_INS_FAILED -> R.plurals.admin_sign_ins_failed
            AdminWord.HARDWARE_IN_USE -> R.plurals.admin_hardware_in_use
            else -> null
        }

private val AdminWord.stringId: Int
    get() =
        when (this) {
            AdminWord.NOW -> R.string.admin_time_now
            AdminWord.AGE_MINUTES -> R.string.admin_time_minutes
            AdminWord.AGE_HOURS -> R.string.admin_time_hours
            AdminWord.AGE_DAYS -> R.string.admin_time_days
            AdminWord.SCAN_NEVER_RUN -> R.string.admin_scan_never_run
            AdminWord.SCAN_JUST_NOW -> R.string.admin_scan_just_now
            AdminWord.SCAN_AGO -> R.string.admin_scan_ago
            AdminWord.DIRECT_PLAY -> R.string.admin_mode_direct_play
            AdminWord.CONVERTING_AUDIO -> R.string.admin_mode_converting_audio
            AdminWord.CONVERTING_VIDEO -> R.string.admin_mode_converting_video
            AdminWord.PILL_DIRECT_PLAY -> R.string.admin_pill_direct_play
            AdminWord.PILL_AUDIO_ONLY -> R.string.admin_pill_audio_only
            AdminWord.PILL_TRANSCODE -> R.string.admin_pill_transcode
            AdminWord.PILL_HARDWARE -> R.string.admin_pill_hardware
            AdminWord.REMUX -> R.string.admin_reason_remux
            AdminWord.CONVERTING -> R.string.admin_reason_converting
            AdminWord.PLAYS_AS_IS -> R.string.admin_reason_plays_as_is
            AdminWord.LOCAL -> R.string.admin_where_local
            AdminWord.REMOTE -> R.string.admin_where_remote
            AdminWord.MOVIE -> R.string.admin_movie
            AdminWord.MOVIE_OF_YEAR -> R.string.admin_movie_of_year
            AdminWord.PERCENT -> R.string.admin_percent
            AdminWord.NOTHING_PLAYING -> R.string.admin_nothing_playing
            AdminWord.NOBODY_WATCHING -> R.string.admin_nobody_watching
            AdminWord.BITRATE_OUT -> R.string.admin_count_out
            AdminWord.USER -> R.string.admin_fact_user
            AdminWord.VIEWER -> R.string.admin_fact_viewer
            AdminWord.DEVICE -> R.string.admin_fact_device
            AdminWord.APP -> R.string.admin_fact_app
            AdminWord.PROGRESS -> R.string.admin_fact_progress
            AdminWord.PLAY_MODE -> R.string.admin_fact_play_mode
            AdminWord.DETAIL -> R.string.admin_fact_detail
            AdminWord.WHY -> R.string.admin_fact_why
            AdminWord.BITRATE -> R.string.admin_fact_bitrate
            AdminWord.SOURCE_VIDEO -> R.string.admin_fact_source_video
            AdminWord.SOURCE_AUDIO -> R.string.admin_fact_source_audio
            AdminWord.SENDING -> R.string.admin_fact_sending
            AdminWord.SENT_AS -> R.string.admin_fact_sent_as
            AdminWord.HARDWARE -> R.string.admin_fact_hardware
            AdminWord.POSITION -> R.string.admin_fact_position
            AdminWord.STATE -> R.string.admin_fact_state
            AdminWord.PAUSED -> R.string.admin_paused
            AdminWord.REMOTE_CONTROL -> R.string.admin_fact_remote_control
            AdminWord.YES -> R.string.admin_fact_yes
            AdminWord.NOT_SUPPORTED_BY_APP -> R.string.admin_fact_not_supported
            AdminWord.HARDWARE_OFF -> R.string.admin_hardware_off
            AdminWord.CACHE_STORAGE -> R.string.admin_storage_cache
            AdminWord.TASK_FAILED -> R.string.admin_task_failed
            AdminWord.SIGN_IN_FAILED -> R.string.admin_sign_in_failed_one
            AdminWord.STORAGE_LABEL_FULL -> R.string.admin_storage_label_full
            AdminWord.STORAGE_PERCENT_FULL -> R.string.admin_storage_percent_full
            AdminWord.STORAGE_FREE_OF -> R.string.admin_storage_free_of
            AdminWord.LIBRARY_SCAN -> R.string.admin_library_scan
            AdminWord.HARDWARE_TRANSCODING -> R.string.admin_hardware_transcoding
            AdminWord.HARDWARE_TRANSCODING_NAMED -> R.string.admin_hardware_transcoding_named
            AdminWord.HARDWARE_READY -> R.string.admin_hardware_ready
            AdminWord.REASON_CONTAINER -> R.string.admin_why_container
            AdminWord.REASON_VIDEO_FORMAT -> R.string.admin_why_video_format
            AdminWord.REASON_AUDIO_FORMAT -> R.string.admin_why_audio_format
            AdminWord.REASON_SUBTITLES -> R.string.admin_why_subtitles
            AdminWord.REASON_EXTERNAL_AUDIO -> R.string.admin_why_external_audio
            AdminWord.REASON_EXTRA_AUDIO -> R.string.admin_why_extra_audio
            AdminWord.REASON_VIDEO_PROFILE -> R.string.admin_why_video_profile
            AdminWord.REASON_VIDEO_LEVEL -> R.string.admin_why_video_level
            AdminWord.REASON_RESOLUTION -> R.string.admin_why_resolution
            AdminWord.REASON_BIT_DEPTH -> R.string.admin_why_bit_depth
            AdminWord.REASON_FRAME_RATE -> R.string.admin_why_frame_rate
            AdminWord.REASON_REF_FRAMES -> R.string.admin_why_ref_frames
            AdminWord.REASON_ANAMORPHIC -> R.string.admin_why_anamorphic
            AdminWord.REASON_INTERLACED -> R.string.admin_why_interlaced
            AdminWord.REASON_AUDIO_CHANNELS -> R.string.admin_why_audio_channels
            AdminWord.REASON_AUDIO_PROFILE -> R.string.admin_why_audio_profile
            AdminWord.REASON_SAMPLE_RATE -> R.string.admin_why_sample_rate
            AdminWord.REASON_AUDIO_BIT_DEPTH -> R.string.admin_why_audio_bit_depth
            AdminWord.REASON_BITRATE_CAP -> R.string.admin_why_bitrate_cap
            AdminWord.REASON_VIDEO_BITRATE -> R.string.admin_why_video_bitrate
            AdminWord.REASON_AUDIO_BITRATE -> R.string.admin_why_audio_bitrate
            AdminWord.REASON_UNKNOWN_VIDEO -> R.string.admin_why_unknown_video
            AdminWord.REASON_UNKNOWN_AUDIO -> R.string.admin_why_unknown_audio
            AdminWord.REASON_DIRECT_PLAY_ERROR -> R.string.admin_why_direct_play_error
            AdminWord.REASON_CODEC_TAG -> R.string.admin_why_codec_tag
            AdminWord.REASON_STREAM_COUNT -> R.string.admin_why_stream_count
            AdminWord.STREAMING,
            AdminWord.CONVERTING_COUNT,
            AdminWord.SIGN_INS_FAILED,
            AdminWord.HARDWARE_IN_USE,
            -> error("$this is counted")
        }

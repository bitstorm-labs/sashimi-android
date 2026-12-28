package dev.bitstorm.sashimi.ui.player

import android.content.res.Resources
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.AutoBitrate
import dev.bitstorm.sashimi.core.playback.BitrateLabel
import dev.bitstorm.sashimi.core.playback.ChapterName
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.RecoveryDecision
import dev.bitstorm.sashimi.core.playback.StreamInfo
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import java.text.DecimalFormatSymbols

// The words for the typed values :core hands the players.

internal val StreamInfo.labelRes: Int
    get() =
        when {
            isDownloaded -> R.string.player_stream_downloaded
            // Direct play and direct stream deliver the same video, so both are "Original".
            method == StreamMethod.TRANSCODE -> R.string.player_stream_converted
            else -> R.string.player_stream_original
        }

internal val VideoViewMode.labelRes: Int
    get() =
        when (this) {
            VideoViewMode.NORMAL -> R.string.player_view_mode_normal
            VideoViewMode.ZOOM -> R.string.player_view_mode_zoom
            VideoViewMode.STRETCH -> R.string.player_view_mode_stretch
        }

/** "Auto", or a resolution and bitrate, which are not translated. */
internal fun QualityOption.menuText(): UiText =
    if (this == QualityOption.AUTO) uiText(R.string.player_quality_auto) else UiText.Raw(menuLabel)

/** The quality in force: "Auto · 4 Mbps", "720p · 2 Mbps", or "Auto" when the cap is effectively unlimited. */
internal fun activeQualityText(
    quality: QualityOption,
    capBitsPerSecond: Int,
): UiText =
    if (quality != QualityOption.AUTO || capBitsPerSecond >= AutoBitrate.MAXIMUM_MEASURED_CAP) {
        quality.menuText()
    } else {
        uiText(R.string.player_quality_auto_at, BitrateLabel.of(capBitsPerSecond))
    }

/** The short notice shown while a recovery step is applied. */
internal fun recoveryNotice(decision: RecoveryDecision): UiText? =
    when (decision) {
        RecoveryDecision.Retry -> uiText(R.string.player_notice_reconnecting)
        RecoveryDecision.ForceTranscode -> uiText(R.string.player_notice_converting)
        is RecoveryDecision.StepDown -> uiText(R.string.player_notice_lowering_quality, decision.to.menuText())
        RecoveryDecision.GiveUp -> null
    }

/** "Skip Intro". */
internal fun skipLabelRes(type: MediaSegmentType): Int =
    when (type) {
        MediaSegmentType.INTRO -> R.string.player_skip_intro
        MediaSegmentType.OUTRO -> R.string.player_skip_credits
        MediaSegmentType.RECAP -> R.string.player_skip_recap
        MediaSegmentType.PREVIEW -> R.string.player_skip_preview
        else -> R.string.player_skip_other
    }

/** Spoken: "Skip Intro, 24 seconds left". */
internal fun skipSpoken(
    type: MediaSegmentType,
    secondsLeft: Int,
): UiText {
    val words =
        when (type) {
            MediaSegmentType.INTRO -> R.plurals.player_skip_intro_spoken
            MediaSegmentType.OUTRO -> R.plurals.player_skip_credits_spoken
            MediaSegmentType.RECAP -> R.plurals.player_skip_recap_spoken
            MediaSegmentType.PREVIEW -> R.plurals.player_skip_preview_spoken
            else -> R.plurals.player_skip_other_spoken
        }
    return uiPlural(words, secondsLeft.coerceAtLeast(0))
}

internal fun ChapterName.text(resources: Resources): String =
    when {
        number == null -> title.orEmpty()
        title == null -> resources.getString(R.string.player_chapter_numbered, number)
        else -> resources.getString(R.string.player_chapter_titled, number, title)
    }

internal fun AudioTrack.shownName(resources: Resources): String =
    unnamedNumber?.let { resources.getString(R.string.player_track_audio_numbered, it) } ?: displayName

internal fun SubtitleTrack.shownName(resources: Resources): String =
    when {
        isOff -> resources.getString(R.string.player_track_subtitles_off)
        else -> unnamedNumber?.let { resources.getString(R.string.player_track_subtitle_numbered, it) } ?: displayName
    }

/** "1×", "1.5×", with the language's decimal mark. */
internal fun speedLabel(speed: Float): String =
    if (speed == 1f) "1×" else "$speed×".replace('.', DecimalFormatSymbols.getInstance().decimalSeparator)

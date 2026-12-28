package dev.bitstorm.sashimi.core.admin

/** What the dashboard says, for the app to put into the viewer's language. */
sealed interface AdminText {
    /** Not to be translated: a name, a title, a codec, what the server said. */
    data class Raw(
        val value: String,
    ) : AdminText

    /** One whole phrase of the app's. [count] is its number, where it has one; [args] are what else goes into it. */
    data class Words(
        val word: AdminWord,
        val args: List<AdminText> = emptyList(),
        val count: Int? = null,
    ) : AdminText

    /** Phrases side by side with [separator] between them. */
    data class Joined(
        val parts: List<AdminText>,
        val separator: String = DOT,
    ) : AdminText

    val isEmpty: Boolean get() = this == EMPTY

    companion object {
        private const val DOT = " · "
        val EMPTY = Raw("")

        /** The parts that say something, with [separator] between them. */
        fun join(
            parts: List<AdminText>,
            separator: String = DOT,
        ): AdminText {
            val said = parts.filterNot { it.isEmpty }
            return when (said.size) {
                0 -> EMPTY
                1 -> said.single()
                else -> Joined(said, separator)
            }
        }
    }
}

fun words(
    word: AdminWord,
    vararg args: AdminText,
    count: Int? = null,
): AdminText = AdminText.Words(word, args.toList(), count)

enum class AdminWord {
    // Times
    NOW,
    AGE_MINUTES,
    AGE_HOURS,
    AGE_DAYS,
    SCAN_NEVER_RUN,
    SCAN_JUST_NOW,
    SCAN_AGO,

    // Play modes and pills
    DIRECT_PLAY,
    CONVERTING_AUDIO,
    CONVERTING_VIDEO,
    PILL_DIRECT_PLAY,
    PILL_AUDIO_ONLY,
    PILL_TRANSCODE,
    PILL_HARDWARE,
    REMUX,
    CONVERTING,
    PLAYS_AS_IS,
    LOCAL,
    REMOTE,
    MOVIE,
    MOVIE_OF_YEAR,
    PERCENT,

    // Streams
    NOTHING_PLAYING,
    NOBODY_WATCHING,
    STREAMING,
    CONVERTING_COUNT,
    BITRATE_OUT,

    // Details of a stream
    USER,
    VIEWER,
    DEVICE,
    APP,
    PROGRESS,
    PLAY_MODE,
    DETAIL,
    WHY,
    BITRATE,
    SOURCE_VIDEO,
    SOURCE_AUDIO,
    SENDING,
    SENT_AS,
    HARDWARE,
    POSITION,
    STATE,
    PAUSED,
    REMOTE_CONTROL,
    YES,
    NOT_SUPPORTED_BY_APP,

    // Health
    HARDWARE_OFF,
    CACHE_STORAGE,
    TASK_FAILED,
    SIGN_IN_FAILED,
    SIGN_INS_FAILED,
    STORAGE_LABEL_FULL,
    STORAGE_PERCENT_FULL,
    STORAGE_FREE_OF,
    LIBRARY_SCAN,
    HARDWARE_TRANSCODING,
    HARDWARE_TRANSCODING_NAMED,
    HARDWARE_READY,
    HARDWARE_IN_USE,

    // Why the server converts
    REASON_CONTAINER,
    REASON_VIDEO_FORMAT,
    REASON_AUDIO_FORMAT,
    REASON_SUBTITLES,
    REASON_EXTERNAL_AUDIO,
    REASON_EXTRA_AUDIO,
    REASON_VIDEO_PROFILE,
    REASON_VIDEO_LEVEL,
    REASON_RESOLUTION,
    REASON_BIT_DEPTH,
    REASON_FRAME_RATE,
    REASON_REF_FRAMES,
    REASON_ANAMORPHIC,
    REASON_INTERLACED,
    REASON_AUDIO_CHANNELS,
    REASON_AUDIO_PROFILE,
    REASON_SAMPLE_RATE,
    REASON_AUDIO_BIT_DEPTH,
    REASON_BITRATE_CAP,
    REASON_VIDEO_BITRATE,
    REASON_AUDIO_BITRATE,
    REASON_UNKNOWN_VIDEO,
    REASON_UNKNOWN_AUDIO,
    REASON_DIRECT_PLAY_ERROR,
    REASON_CODEC_TAG,
    REASON_STREAM_COUNT,
}

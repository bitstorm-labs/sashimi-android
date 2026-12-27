package dev.bitstorm.sashimi.core.edit

import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/** What a metadata refresh leaves alone when it is locked, by Jellyfin's names. It has more; those are kept as they are. */
enum class LockableField(
    val wire: String,
) {
    NAME("Name"),
    OVERVIEW("Overview"),
    OFFICIAL_RATING("OfficialRating"),
    GENRES("Genres"),
    TAGS("Tags"),
    STUDIOS("Studios"),
    CAST("Cast"),
}

data class EditedPerson(
    val name: String,
    val role: String,
    /** Jellyfin's PersonKind: "Actor", "Director"… */
    val type: String,
    /** Also what isn't shown here. Null for somebody new. */
    val asSent: JsonObject? = null,
)

/** A title's metadata as an administrator edits it: numbers and dates as they are typed. */
data class ItemEdit(
    val name: String,
    val sortName: String,
    val originalTitle: String,
    val overview: String,
    val tagline: String,
    val year: String,
    /** 2014-05-01 */
    val premiereDate: String,
    val officialRating: String,
    val communityRating: String,
    val genres: List<String>,
    val tags: List<String>,
    val studios: List<String>,
    val people: List<EditedPerson>,
    /** By Jellyfin's names: "Tmdb" to "603". */
    val providerIds: Map<String, String>,
    val locked: Set<String>,
    /** Nothing in it may be changed by a refresh. */
    val isLocked: Boolean,
) {
    fun isLocked(field: LockableField) = field.wire in locked

    fun toggleLock(field: LockableField) = copy(locked = if (isLocked(field)) locked - field.wire else locked + field.wire)

    val isNameMissing get() = name.isBlank()

    // What the server has [before] goes back as it came, so an odd year there keeps nothing else from being saved.
    fun isYearWrong(before: ItemEdit?) = year != before?.year && year.isNotBlank() && year.trim().toIntOrNull() !in YEARS

    fun isDateWrong(before: ItemEdit?) = premiereDate != before?.premiereDate && premiereDate.isNotBlank() && dateOrNull() == null

    fun isRatingWrong(before: ItemEdit?) =
        communityRating != before?.communityRating &&
            communityRating.isNotBlank() &&
            (ratingOrNull()?.let { it in 0.0..MAX_RATING } != true)

    fun isValid(before: ItemEdit?) = !isNameMissing && !isYearWrong(before) && !isDateWrong(before) && !isRatingWrong(before)

    private fun dateOrNull() = runCatchingCancellable { LocalDate.parse(premiereDate.trim()) }.getOrNull()

    private fun ratingOrNull() = communityRating.trim().replace(',', '.').toDoubleOrNull()

    /**
     * What to send: [onto], the title as the server has it now, with what differs from [before] put in.
     * The server replaces a title with what it gets, so all the rest has to go back as it came, but for
     * [RETURNED_IN_PART].
     */
    fun over(
        before: ItemEdit,
        onto: JsonObject,
    ): JsonObject {
        val fields = (onto - RETURNED_IN_PART).toMutableMap()

        fun <T> change(
            field: String,
            what: (ItemEdit) -> T,
            to: (T) -> JsonElement,
        ) {
            if (what(this) != what(before)) fields[field] = to(what(this))
        }
        change("Name", { it.name.trim() }, ::JsonPrimitive)
        change("ForcedSortName", { it.sortName.trim() }, ::JsonPrimitive)
        change("OriginalTitle", { it.originalTitle.trim() }, ::JsonPrimitive)
        change("Overview", { it.overview.trim() }, ::JsonPrimitive)
        change("Taglines", { it.tagline.trim() }) { line -> JsonArray(listOf(line).filter { it.isNotEmpty() }.map(::JsonPrimitive)) }
        change("ProductionYear", { it.year.trim().toIntOrNull() }) { it?.let(::JsonPrimitive) ?: JsonNull }
        change("PremiereDate", { it.dateOrNull() }) { it?.let { day -> JsonPrimitive("${day}T00:00:00.0000000Z") } ?: JsonNull }
        change("OfficialRating", { it.officialRating.trim() }, ::JsonPrimitive)
        change("CommunityRating", { it.ratingOrNull() }) { it?.let(::JsonPrimitive) ?: JsonNull }
        change("Genres", { it.genres }, ::strings)
        change("Tags", { it.tags }, ::strings)
        change("Studios", { it.studios }) { names -> JsonArray(names.map { JsonObject(mapOf("Name" to JsonPrimitive(it))) }) }
        change("People", { it.people }) { people -> JsonArray(people.map { it.toJson() }) }
        change("ProviderIds", { it.providerIds.trimmed() }) { ids -> JsonObject(ids.mapValues { JsonPrimitive(it.value) }) }
        change("LockedFields", { it.locked }, ::strings)
        change("LockData", { it.isLocked }, ::JsonPrimitive)
        // The server can't do without these.
        fields.putIfAbsent("Genres", JsonArray(emptyList()))
        fields.putIfAbsent("Tags", JsonArray(emptyList()))
        fields.putIfAbsent("ProviderIds", JsonObject(emptyMap()))
        return JsonObject(fields - NOT_METADATA)
    }

    companion object {
        private val YEARS = 1000..9999
        private const val MAX_RATING = 10.0
        private const val DATE_LENGTH = 10

        /** Said about a title, but not a part of its metadata: the files and how far somebody is. */
        private val NOT_METADATA = setOf("MediaSources", "MediaStreams", "Chapters", "Trickplay", "UserData")

        /**
         * Lists the server leaves some out of: people hidden from this person, or without an entry of their own.
         * It replaces a whole list with what it is sent, and keeps its own when it is sent none.
         */
        private val RETURNED_IN_PART = setOf("People", "ArtistItems", "AlbumArtists")

        fun of(item: JsonObject): ItemEdit =
            ItemEdit(
                name = item.text("Name"),
                sortName = item.text("ForcedSortName"),
                originalTitle = item.text("OriginalTitle"),
                overview = item.text("Overview"),
                tagline = item.strings("Taglines").firstOrNull().orEmpty(),
                year = item.text("ProductionYear"),
                premiereDate = item.text("PremiereDate").take(DATE_LENGTH),
                officialRating = item.text("OfficialRating"),
                communityRating = item.text("CommunityRating"),
                genres = item.strings("Genres"),
                tags = item.strings("Tags"),
                studios = item.objects("Studios").map { it.text("Name") },
                people = item.objects("People").map { EditedPerson(it.text("Name"), it.text("Role"), it.text("Type"), it) },
                providerIds =
                    (item["ProviderIds"] as? JsonObject).orEmpty().mapValues {
                        (it.value as? JsonPrimitive)
                            ?.contentOrNull
                            .orEmpty()
                    },
                locked = item.strings("LockedFields").toSet(),
                isLocked = item.text("LockData") == "true",
            )

        private fun JsonObject.text(field: String) = (this[field] as? JsonPrimitive)?.contentOrNull.orEmpty()

        private fun JsonObject.strings(field: String) =
            (this[field] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

        private fun JsonObject.objects(field: String) = (this[field] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

        private fun strings(values: Collection<String>) = JsonArray(values.map(::JsonPrimitive))

        private fun Map<String, String>.trimmed() = mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }

        private fun EditedPerson.toJson() =
            JsonObject(
                asSent.orEmpty() + mapOf("Name" to JsonPrimitive(name), "Role" to JsonPrimitive(role), "Type" to JsonPrimitive(type)),
            )
    }
}

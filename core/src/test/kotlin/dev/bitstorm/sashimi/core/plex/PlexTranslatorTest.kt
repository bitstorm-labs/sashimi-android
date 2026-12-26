package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.playback.VideoRanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexTranslatorTest {
    private val movie = PlexTranslator.item(PlexFixture.first("metadata-movie"))
    private val episode = PlexTranslator.item(PlexFixture.first("metadata-episode-dv"))
    private val show = PlexTranslator.item(PlexFixture.first("metadata-show"))

    private fun item(json: String) = PlexTranslator.item(PlexFixture.metadata(json))

    // Reading

    @Test
    fun `ids come as numbers or text, and booleans in three ways`() {
        val m =
            PlexFixture.metadata(
                """{"ratingKey":12,"librarySectionID":"3","Media":[{"Part":[{"id":"9","Stream":[
                {"id":"1","streamType":"2","selected":"1","default":1},{"id":2,"streamType":3,"selected":true,"default":"0"}]}]}]}""",
            )
        assertEquals("12", m.ratingKey)
        assertEquals(3, m.librarySectionId)
        val part = m.media[0].parts[0]
        assertEquals("9", part.id)
        assertEquals(listOf(true, true), part.streams.map { it.selected })
        assertEquals(listOf(true, false), part.streams.map { it.isDefault })
    }

    @Test
    fun `a field of the wrong kind is only that field missing`() {
        val m =
            PlexFixture.metadata(
                """{"ratingKey":"1","title":"Kept","year":"soon","duration":{"no":1},"Genre":"none","viewCount":2.5}""",
            )
        assertEquals("Kept", m.title)
        assertNull(m.year)
        assertNull(m.duration)
        assertNull(m.viewCount)
        assertTrue(m.genres.isEmpty())
    }

    @Test
    fun `an answer that is no Plex answer is an error that doesn't quote it`() {
        for (text in listOf("<html>secret-server-token</html>", "[]", "{}", "")) {
            val error = thrownBy<PlexError.Decoding> { PlexJson.container(text) }
            assertTrue(error.toString(), "secret" !in error.toString() && error.cause == null)
        }
    }

    @Test
    fun `every fixture reads`() {
        assertEquals(307, PlexFixture.container("section-movies-all").totalSize)
        assertEquals("69138d3f7cc161a1a0472154cae8a6e3103da0bc", PlexFixture.container("identity").machineIdentifier)
        assertEquals(17, PlexFixture.container("hubs-search").hubs.size)
        assertEquals(6, PlexFixture.container("children-episodes").metadata.size)
        assertEquals("directplay", PlexFixture.decision("decision-directplay").part?.decision)
        assertEquals(2000, PlexFixture.decision("decision-remote-refused").generalCode)
    }

    // A film

    @Test
    fun `a film`() {
        assertEquals("47673", movie.id)
        assertEquals("Title 6", movie.name)
        assertEquals("Title 7", movie.sortName)
        assertEquals(ItemType.MOVIE, movie.type)
        assertEquals("plex-section-1", movie.parentId)
        assertEquals(85_800_000_000L, movie.runTimeTicks)
        assertEquals("Video", movie.mediaType)
        assertEquals(2012, movie.productionYear)
        assertEquals(7.0, movie.communityRating!!, 0.0)
        assertEquals("PG-13", movie.officialRating)
        assertEquals(listOf("A tagline."), movie.taglines)
        assertEquals("2012-01-01", movie.premiereDate)
        assertEquals("Action", movie.genres?.first())
        assertEquals(listOf("Studio"), movie.studios?.map { it.name })
        assertEquals(mapOf("Imdb" to "tt9000001", "Tmdb" to "9000002", "Tvdb" to "9000003"), movie.providerIds)
        assertNull(movie.seriesId)
        assertNull(movie.seriesName)
    }

    @Test
    fun `what somebody watched of a film`() {
        val data = movie.userData!!
        assertEquals(true, data.played)
        assertEquals(1, data.playCount)
        assertEquals(0L, data.playbackPositionTicks)
        assertEquals("2023-11-14T22:13:20Z", data.lastPlayedDate)
        assertNull(data.unplayedItemCount)
        val halfway = item("""{"ratingKey":"1","type":"movie","viewOffset":600000}""").userData!!
        assertEquals(6_000_000_000L, halfway.playbackPositionTicks)
        assertEquals(false, halfway.played)
    }

    @Test
    fun `a film's pictures are its own`() {
        assertEquals(mapOf("Primary" to "1700000000", "Logo" to "1700000000"), movie.imageTags)
        assertEquals(listOf("1700000000"), movie.backdropImageTags)
        assertNull(movie.parentBackdropImageTags)
        assertNull(movie.parentLogoImageTag)
    }

    @Test
    fun `the cast, then directors, then writers`() {
        val people = movie.people!!
        assertEquals(listOf("Actor", "Director", "Writer"), people.map { it.type }.distinct())
        val actor = people.first()
        assertEquals("195631", actor.id)
        assertEquals("Character 1", actor.role)
        assertEquals("https://metadata-static.plex.tv/fixture/bf19014e0d1cbd91a19feeca11184551.jpg", actor.primaryImageTag)
    }

    @Test
    fun `the critics' rating stands in for the audience's`() {
        assertEquals(6.5, item("""{"ratingKey":"1","type":"movie","rating":6.5}""").communityRating!!, 0.0)
        assertEquals(8.0, item("""{"ratingKey":"1","type":"movie","rating":6.5,"audienceRating":8}""").communityRating!!, 0.0)
    }

    @Test
    fun `trailers are counted among the extras, and unknown without them`() {
        assertNull(item("""{"ratingKey":"1","type":"movie"}""").localTrailerCount)
        val extras = """{"Metadata":[{"subtype":"trailer"},{"subtype":"behindTheScenes"}]}"""
        assertEquals(1, item("""{"ratingKey":"1","type":"movie","Extras":$extras}""").localTrailerCount)
        assertEquals(0, item("""{"ratingKey":"1","type":"movie","Extras":{"Metadata":[]}}""").localTrailerCount)
    }

    // A show

    @Test
    fun `an episode knows its season and show`() {
        assertEquals(ItemType.EPISODE, episode.type)
        assertEquals("Title 13", episode.seriesName)
        assertEquals("47781", episode.seriesId)
        assertEquals("47782", episode.seasonId)
        assertEquals("47782", episode.parentId)
        assertEquals(1, episode.indexNumber)
        assertEquals(1, episode.parentIndexNumber)
    }

    @Test
    fun `an episode's backdrop and logo are its show's`() {
        assertEquals(mapOf("Primary" to "1700000000"), episode.imageTags)
        assertNull(episode.backdropImageTags)
        assertEquals(listOf("1700000000"), episode.parentBackdropImageTags)
        assertEquals("1700000000", episode.parentLogoImageTag)
        assertEquals("1700000000", episode.seriesPrimaryImageTag)
        val withoutArt =
            item("""{"ratingKey":"1","type":"episode","grandparentRatingKey":"9","grandparentArt":"/library/metadata/9/art/77"}""")
        assertEquals(listOf("77"), withoutArt.parentBackdropImageTags)
    }

    @Test
    fun `a show is watched when all its episodes are`() {
        assertEquals(ItemType.SERIES, show.type)
        assertEquals(4, show.userData?.unplayedItemCount)
        assertEquals(false, show.userData?.played)
        assertNull("a show's index is Plex's own number", show.indexNumber)
        val done = item("""{"ratingKey":"1","type":"show","leafCount":6,"viewedLeafCount":6,"viewCount":6}""").userData!!
        assertEquals(true, done.played)
        assertEquals(0, done.unplayedItemCount)
        val once = item("""{"ratingKey":"1","type":"show","leafCount":6,"viewedLeafCount":2,"viewCount":9}""").userData!!
        assertEquals("nine plays of two episodes", false, once.played)
        val empty = item("""{"ratingKey":"1","type":"show","leafCount":0,"viewedLeafCount":0}""").userData!!
        assertEquals(false, empty.played)
    }

    @Test
    fun `a season belongs to its show`() {
        val season = PlexTranslator.item(PlexFixture.first("children-seasons"))
        assertEquals(ItemType.SEASON, season.type)
        assertEquals("47781", season.seriesId)
        assertEquals("Title 13", season.seriesName)
        assertEquals(1, season.indexNumber)
        assertNull(season.parentIndexNumber)
        assertNull(season.seasonId)
    }

    @Test
    fun `the show a new season stands for`() {
        val show = PlexTranslator.showOf(PlexFixture.first("recently-added"))!!
        assertEquals("49039", show.id)
        assertEquals("Title 28", show.name)
        assertEquals(ItemType.SERIES, show.type)
        assertEquals("1700000000", show.imageTags?.get("Primary"))
        assertEquals(listOf("1700000000"), show.backdropImageTags)
    }

    // Libraries

    @Test
    fun `films and shows are libraries, music isn't`() {
        val libraries = PlexFixture.container("sections").directories.mapNotNull(PlexTranslator::library)
        assertEquals(listOf("plex-section-1", "plex-section-2", "plex-section-5"), libraries.map { it.id })
        assertEquals(listOf("movies", "tvshows", "tvshows"), libraries.map { it.collectionType })
        assertNull(PlexTranslator.library(PlexDirectory("7", null, "Music", "artist", null)))
        assertEquals("1", PlexTranslator.sectionKey("plex-section-1"))
        assertNull(PlexTranslator.sectionKey("1"))
    }

    // Files and tracks

    @Test
    fun `a film's file and tracks`() {
        val source = PlexTranslator.mediaSources(PlexFixture.first("metadata-movie")).single()
        assertEquals("83566", source.id)
        assertEquals("mkv", source.container)
        assertEquals(33_000_000, source.bitrate)
        assertEquals(35_000_000_000L, source.size)
        assertNull("the server's own path stays there", source.path)
        assertEquals(442529, source.defaultAudioStreamIndex)
        val streams = source.mediaStreams!!
        val video = streams.first { it.type == "Video" }
        assertEquals(VideoRanges.HDR10, video.videoRangeType)
        assertEquals("HDR", video.videoRange)
        assertEquals(10, video.bitDepth)
        assertEquals(23.976f, video.realFrameRate!!, 0.001f)
        assertEquals(28_000_000, video.bitRate)
        assertEquals(listOf("truehd", "ac3", "ac3"), streams.filter { it.type == "Audio" }.map { it.codec })
        assertEquals(listOf(8, 6, 2), streams.filter { it.type == "Audio" }.map { it.channels })
        val subtitles = streams.filter { it.type == "Subtitle" }
        assertEquals(listOf(442532, 442533, 1442534, 1442535), subtitles.map { it.index })
        assertEquals(listOf(false, false, false, true), subtitles.map { it.isExternal })
        assertEquals("fra", subtitles.last().language)
    }

    @Test
    fun `Dolby Vision by what is underneath it`() {
        fun range(
            profile: Int?,
            compatibility: Int?,
            trc: String? = "smpte2084",
        ) = PlexTranslator
            .stream(
                PlexFixture
                    .metadata(
                        """{"Media":[{"Part":[{"Stream":[{"streamType":1,"codec":"hevc","colorTrc":"$trc","DOVIPresent":true,
                    "DOVIProfile":$profile,"DOVIBLCompatID":$compatibility}]}]}]}""",
                    ).media[0]
                    .parts[0]
                    .streams[0],
            ).videoRangeType
        val fixture = episode.mediaStreams!!.first { it.type == "Video" }
        assertEquals(VideoRanges.DOVI_WITH_HDR10, fixture.videoRangeType)
        assertEquals(VideoRanges.DOVI, range(5, 0))
        assertEquals(VideoRanges.DOVI_WITH_EL, range(7, 6))
        assertEquals(VideoRanges.DOVI_WITH_HLG, range(8, 4))
        assertEquals(VideoRanges.DOVI_WITH_SDR, range(8, 2))
        assertEquals(VideoRanges.HDR10, range(8, null))
        assertEquals("which kind isn't said, so only a decoder for it will do", VideoRanges.DOVI, range(null, null))
        assertEquals(VideoRanges.DOVI, range(null, null, trc = null))
        assertEquals(VideoRanges.DOVI_WITH_HDR10, range(null, 1))
    }

    @Test
    fun `a number that can't be is no number, and costs nothing else`() {
        val huge = Long.MAX_VALUE
        for (number in listOf("$huge", "1e300", "-5", "\"$huge\"")) {
            val container =
                PlexJson.container(
                    """{"MediaContainer":{"size":2,"Metadata":[
                    {"ratingKey":"1","type":"movie","title":"Odd","duration":$number,"viewOffset":$number,"viewCount":$number,
                    "lastViewedAt":$number,"leafCount":$number,"viewedLeafCount":$number,"year":$number,
                    "Chapter":[{"tag":"One","startTimeOffset":$number}],
                    "Marker":[{"type":"intro","startTimeOffset":$number,"endTimeOffset":$number}],
                    "Media":[{"bitrate":$number,"width":$number,"height":$number,"duration":$number,
                    "Part":[{"id":3,"size":$number,"indexes":"sd","duration":$number,
                    "Stream":[{"streamType":1,"id":4,"bitrate":$number,"height":$number,"width":$number,"frameRate":$number}]}]}]},
                    {"ratingKey":"2","type":"movie","title":"Fine","lastViewedAt":1700000000}]}}""",
                )
            val (odd, fine) = container.metadata.map(PlexTranslator::item)
            assertEquals("Odd", odd.name)
            assertNull(number, odd.runTimeTicks)
            assertNull(number, odd.userData?.lastPlayedDate)
            assertEquals(number, 0L, odd.userData?.playbackPositionTicks)
            assertEquals(number, 0, odd.userData?.playCount)
            assertNull(number, odd.userData?.unplayedItemCount)
            assertNull(number, odd.chapters)
            assertNull(number, odd.trickplay)
            assertNull(number, odd.productionYear)
            assertTrue(PlexTranslator.segments(container.metadata[0].markers).isEmpty())
            val source = PlexTranslator.mediaSources(container.metadata[0]).single()
            assertNull(number, source.bitrate)
            assertNull(number, source.size?.takeIf { it < 0 })
            val video = source.mediaStreams!!.single()
            assertEquals(number, listOf(null, null, null, null), listOf(video.width, video.height, video.bitRate, video.realFrameRate))
            assertEquals("2023-11-14T22:13:20Z", fine.userData?.lastPlayedDate)
        }
    }

    @Test
    fun `DTS goes by one name`() {
        assertEquals("dts", PlexTranslator.codec("dca"))
        assertEquals("dts", PlexTranslator.codec("dca-ma"))
        assertEquals("eac3", PlexTranslator.codec("eac3"))
        assertNull(PlexTranslator.codec(null))
    }

    @Test
    fun `the default sound is the account's pick, then the file's`() {
        fun audio(
            id: Int,
            flags: String,
        ) = """{"id":$id,"streamType":2$flags}"""

        fun default(vararg streams: String) =
            PlexTranslator
                .defaultAudio(
                    PlexFixture
                        .metadata("""{"Media":[{"Part":[{"Stream":[${streams.joinToString(",")}]}]}]}""")
                        .media[0]
                        .parts[0]
                        .streams,
                )?.id
        assertEquals(2, default(audio(1, ""","default":true"""), audio(2, ""","selected":true""")))
        assertEquals(2, default(audio(1, ""), audio(2, ""","default":true""")))
        assertEquals(1, default(audio(1, ""), audio(2, "")))
        assertNull(default())
    }

    @Test
    fun `a track without a name is named by its details, without brackets around them`() {
        assertEquals("AC3 5.1", PlexTranslator.trackTitle(" (AC3 5.1)"))
        assertEquals("English (AC3 5.1)", PlexTranslator.trackTitle("English (AC3 5.1)"))
        assertEquals("(A) and (B)", PlexTranslator.trackTitle("(A) and (B)"))
    }

    @Test
    fun `a list has the picture's size without streams`() {
        val listed = PlexTranslator.item(PlexFixture.first("section-movies-all"))
        assertEquals(listOf(3840), listed.mediaStreams?.map { it.width })
    }

    // The timeline

    @Test
    fun `intro and credits, in order`() {
        val segments = PlexTranslator.segments(PlexFixture.first("metadata-movie").markers.reversed())
        assertEquals(listOf(MediaSegmentType.INTRO, MediaSegmentType.OUTRO), segments.map { it.type })
        assertEquals(listOf(60.0, 7980.0), segments.map { it.startSeconds })
        assertEquals(listOf(180.0, 8580.0), segments.map { it.endSeconds })
        assertEquals("intro-60000", segments.first().id)
        val odd = PlexTranslator.segments(listOf(PlexMarker("commercial", 1000, 2000), PlexMarker("intro", 5000, null)))
        assertEquals(listOf(MediaSegmentType.UNKNOWN), odd.map { it.type })
    }

    @Test
    fun `chapters start in ticks`() {
        val chapters =
            item(
                """{"ratingKey":"1","type":"movie","Chapter":[{"tag":"One","startTimeOffset":0},{"startTimeOffset":90000},{"tag":"No start"}]}""",
            ).chapters!!
        assertEquals(listOf(0L, 900_000_000L), chapters.map { it.startPositionTicks })
        assertEquals("One", chapters.first().name)
    }

    @Test
    fun `scrubbing pictures only where the server made them`() {
        assertNull(movie.trickplay)
        val with =
            item(
                """{"ratingKey":"1","type":"movie","duration":95000,"Media":[{"width":3840,"height":1608,"Part":[{"id":5,"indexes":"sd"}]}]}""",
            )
        val info =
            with.trickplay!!
                .getValue("5")
                .values
                .single()
        assertEquals(
            listOf(320, 134, 1, 1, 10, 10_000),
            listOf(info.width, info.height, info.tileWidth, info.tileHeight, info.thumbnailCount, info.interval),
        )
    }
}

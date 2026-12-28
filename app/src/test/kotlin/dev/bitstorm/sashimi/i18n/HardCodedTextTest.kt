package dev.bitstorm.sashimi.i18n

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * A viewer's words belong in res/values/strings*.xml, where they get translated. This fails on a
 * string literal in the code that reads like words. It is a heuristic: what really is not for a
 * viewer (a brand, an identifier) goes in [ALLOWED], with the file it is in.
 */
class HardCodedTextTest {
    @Test
    fun `the app holds no words in its code`() {
        val found =
            sources("src/main/kotlin").flatMap { file ->
                literals(file.readText())
                    .filter { it.isWords() && ALLOWED[file.name]?.contains(it.text) != true }
                    .map { "${file.name}:${it.line}: \"${it.text}\"" }
            }
        assertEquals(
            "Move these to res/values/strings*.xml (and every values-xx), or allow them above",
            emptyList<String>(),
            found,
        )
    }

    @Test
    fun `core names nothing in words`() {
        // :core has no resources, so a name for the screen is a typed value there.
        val found =
            sources("../core/src/main/kotlin").flatMap { file ->
                CORE_NAME
                    .findAll(file.readText())
                    .filter { it.groupValues[3] !in CORE_ALLOWED }
                    .map { "${file.name}: ${it.value}" }
                    .toList()
            }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun `no episode code is built by hand`() {
        // The letters differ between languages: EpisodeLetters writes every code, stored ones too.
        val found =
            (sources("src/main/kotlin") + sources("../core/src/main/kotlin")).flatMap { file ->
                literals(file.readText())
                    .filter { it.isEpisodeCode() }
                    .map { "${file.name}:${it.line}: \"${it.text}\"" }
            }
        assertEquals("Write these with EpisodeLetters", emptyList<String>(), found)
    }

    @Test
    fun `the guard knows an episode code when it sees one`() {
        fun codes(code: String) = literals(code).filter { it.isEpisodeCode() }.size
        assertEquals(1, codes("val a = \"S${'$'}s:E${'$'}e\""))
        assertEquals(1, codes("val a = \"S${'$'}season E${'$'}episode • ${'$'}name\""))
        assertEquals(1, codes("parts.add(\"E${'$'}it\")"))
        assertEquals(1, codes("val a = item.index?.let { \"S\" + pad2(it) }"))
        assertEquals(0, codes("val a = \"season:${'$'}id\""))
        assertEquals(0, codes("val a = \"IDS${'$'}id\""))
    }

    @Test
    fun `the guard knows words when it sees them`() {
        fun words(code: String) = literals(code).filter { it.isWords() }.map { it.text }
        assertEquals(listOf("Play"), words("""Text("Play")"""))
        assertEquals(listOf("new"), words("""Badge(label = "new")"""))
        assertEquals(listOf("Nothing to show."), words("""val message = "Nothing to show.""""))
        assertEquals(listOf("${'$'}{…}m left"), words("val left = \"${'$'}{minutes}m left\""))
        assertEquals(emptyList<String>(), words("""animateFloatAsState(1f, label = "skipScale")"""))
        assertEquals(emptyList<String>(), words("""Log.w("Sashimi", "Couldn't share it")"""))
        assertEquals(emptyList<String>(), words("""// Text("Play")"""))
        assertEquals(listOf("off", "on"), words("""Text(if (isOff) "off" else "on")"""))
        assertEquals(listOf("loading"), words("""when { isBusy -> "loading" }"""))
        assertEquals(listOf("Not found here."), words("""val a = prefs.getString("key", null) ?: "Not found here.""""))
        assertEquals(listOf("Sign in first."), words("""check(isIn) { "no session" }; show("Sign in first.")"""))
        assertEquals(emptyList<String>(), words("""requireNotNull(id) { "no id for this row" }"""))
    }

    private fun sources(root: String): List<File> =
        File(root)
            .walk()
            .filter { it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
            .also { check(it.isNotEmpty()) { "no sources under $root" } }

    private data class Literal(
        /** Interpolations are written as ${…}. */
        val text: String,
        val line: Int,
        val lineText: String,
        val before: String,
    ) {
        fun isEpisodeCode(): Boolean = EPISODE_CODE.containsMatchIn(text) || ((text == "S" || text == "E") && "\"$text\" +" in lineText)

        fun isWords(): Boolean {
            if (NOT_FOR_A_VIEWER.containsMatchIn(lineText) || NOT_SHOWN.containsMatchIn(before)) return false
            val bare = text.replace(HOLE, "\u0000")
            val spaced = bare.replace('\u0000', ' ').trim()
            if (!TWO_LETTERS.containsMatchIn(spaced) || IDENTIFIER.matches(spaced)) return false
            return SHOWN.containsMatchIn(before) ||
                (BRANCH.containsMatchIn(before) && LOWER_CASE.containsMatchIn(spaced)) ||
                ONE_WORD.matches(spaced) ||
                PHRASE.containsMatchIn(spaced) ||
                ('\u0000' in bare && LOOSE_WORD.containsMatchIn(bare.replace('\u0000', ' ').trimEnd()))
        }
    }

    /** The string literals of a Kotlin file, comments and character literals passed over. */
    private fun literals(source: String): List<Literal> {
        val found = mutableListOf<Literal>()

        fun add(
            start: Int,
            text: String,
        ) {
            val lineStart = source.lastIndexOf('\n', start) + 1
            val lineEnd = source.indexOf('\n', start).let { if (it < 0) source.length else it }
            found +=
                Literal(
                    text,
                    line = source.substring(0, start).count { it == '\n' } + 1,
                    lineText = source.substring(lineStart, lineEnd),
                    before = source.substring(maxOf(0, start - 80), start).trimEnd(),
                )
        }

        /** Reads the literal opening at [start]; returns where it ends. */
        fun read(start: Int): Int {
            val raw = source.startsWith("\"\"\"", start)
            val quote = if (raw) "\"\"\"" else "\""
            val text = StringBuilder()
            var i = start + quote.length
            while (i < source.length && !source.startsWith(quote, i)) {
                when {
                    !raw && source[i] == '\\' -> {
                        text.append(source, i, minOf(i + 2, source.length))
                        i += 2
                    }
                    source.startsWith("${'$'}{", i) -> {
                        var depth = 1
                        i += 2
                        while (i < source.length && depth > 0) {
                            if (source[i] == '"') {
                                i = read(i)
                                continue
                            }
                            if (source[i] == '{') depth++
                            if (source[i] == '}') depth--
                            i++
                        }
                        text.append(HOLE)
                    }
                    source[i] == '$' && source.getOrNull(i + 1)?.isLetter() == true -> {
                        i++
                        while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_')) i++
                        text.append(HOLE)
                    }
                    else -> text.append(source[i++])
                }
            }
            add(start, text.toString())
            return i + quote.length
        }

        var i = 0
        while (i < source.length) {
            val char = CHARACTER.matchAt(source, i)
            i =
                when {
                    source.startsWith("//", i) -> source.indexOf('\n', i).let { if (it < 0) source.length else it }
                    source.startsWith("/*", i) -> source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
                    char != null -> char.range.last + 1
                    source[i] == '"' -> read(i)
                    else -> i + 1
                }
        }
        return found
    }

    private companion object {
        const val HOLE = "${'$'}{…}"

        /** "S" or "E" on its own, straight before a number. */
        val EPISODE_CODE = Regex("(^|\\P{L})[SE]" + Regex.escape(HOLE))
        val CHARACTER = Regex("'(\\\\u[0-9a-fA-F]{4}|\\\\.|[^'\\\\])'")
        val SHOWN =
            Regex(
                "(Text\\(|\\b(text|title|label|subtitle|message|contentDescription|onClickLabel|stateDescription|placeholder)" +
                    "\\s*=|\\b(showNotice|say)\\()$",
            )

        /** Lines that hold no viewer's words at all. */
        val NOT_FOR_A_VIEWER = Regex("^\\s*(import|package) |@(SerialName|Suppress|Query|Header|GET|POST|DELETE|Path)")

        /**
         * What comes before a literal that is a key, a pattern or a developer's message. Only that
         * literal is passed over: a sentence elsewhere on the same line is still found.
         */
        val NOT_SHOWN =
            Regex(
                "\\b(getString|putString|getStringExtra|putExtra|getSharedPreferences|testTag|Regex|ofPattern|error|TODO|" +
                    "[A-Za-z]*Exception)\\($|\\bLog\\.[dweiv]\\([^)]*$|" +
                    "\\b(require|requireNotNull|check|checkNotNull)\\([^\\n]*\\)\\s*\\{$",
            )

        /** One of the answers of an if or a when: `Text(if (isOn) "on" else "off")`. */
        val BRANCH = Regex("(->|\\belse|\\bif \\([^\\n]*\\))$")
        val LOWER_CASE = Regex("\\p{Ll}{2}")

        val TWO_LETTERS = Regex("\\p{L}{2}")

        /** camelCase or with-hyphens: an animation's label, a key. */
        val IDENTIFIER = Regex("[a-z]+([A-Z][A-Za-z]*|-[a-z]+)+")
        val ONE_WORD = Regex("\\p{Lu}\\p{Ll}+[.…!?:]?")
        val PHRASE = Regex("\\p{L}{2,}[.,:;!?…’'”)]* [“(‘]?\\p{L}{2,}")
        val LOOSE_WORD = Regex("(^|\\s)[a-z]{3,}$|^\\p{Lu}[a-z]+ ")

        val CORE_NAME = Regex("\\b(label|title|hint|subtitle|message)(: String)?\\s*=\\s*\"(\\p{Lu}[^\"]*)\"")

        val CORE_ALLOWED = setOf<String>()

        /** Brands, formats, stored values and identifiers, by file. */
        val ALLOWED: Map<String, Set<String>> =
            mapOf(
                "AdminHealthScreen.kt" to setOf("Aborted", "Failed"),
                "AuthScreen.kt" to setOf("jellyfin.example.com"),
                "CompletedDownloads.kt" to setOf("show:$HOLE", "season:$HOLE"),
                "ConnectChoice.kt" to setOf("Sashimi"),
                "DetailFacts.kt" to setOf("TMDb"),
                "EditMetadataScreen.kt" to setOf("Actor", "Composer", "Creator", "Director", "Imdb", "Producer", "Tmdb", "Tvdb", "Writer"),
                "Formatting.kt" to setOf("Dolby Digital", "Dolby Digital+", "Dolby TrueHD"),
                "HomeScreen.kt" to setOf("Sashimi"),
                "HomeWords.kt" to setOf("List"),
                "LibraryLayout.kt" to setOf("Ag"),
                "ListWords.kt" to setOf("From ", "Your list: "),
                "OfflineImages.kt" to setOf("Primary"),
                "PersonWords.kt" to setOf("Actor", "Composer", "Creator", "Director", "Producer", "Writer"),
                "PlayerViewModel.kt" to setOf("Audio", "Primary", "Video"),
                "PlexSettingRow.kt" to setOf("Plex"),
                "PluginWords.kt" to setOf("Sashimi Lists"),
                "QualityBadge.kt" to setOf("TMDb"),
                "RequestsSettingsScreen.kt" to setOf("https://requests.example.com"),
                "SettingsWords.kt" to setOf("Jellyfin", "Plex"),
                "TvAddToList.kt" to setOf("new list"),
                "TvDashboardScreen.kt" to setOf("Jellyfin $HOLE"),
                "TvDiscover.kt" to setOf("search field"),
                "TvHero.kt" to setOf("Rotten Tomatoes $HOLE%", "hero"),
                "TvLists.kt" to setOf("list $HOLE"),
                "TvPlexCode.kt" to setOf("plex.tv/link"),
                "TvPlexConnect.kt" to setOf("Sashimi"),
                "TvRequests.kt" to setOf("Seerr"),
                "TvRequestsSettings.kt" to setOf("https://requests.example.com"),
                "TvSideMenu.kt" to setOf("Sashimi"),
                "TvSignInScreen.kt" to setOf("Sashimi", "jellyfin.example.com"),
                "TvWatchlistAdd.kt" to setOf("Primary"),
                "TvWrappedCard.kt" to setOf("Wrapped"),
                "TvWrappedCards.kt" to setOf("Sashimi"),
                "UpNextScreen.kt" to setOf("TMDb"),
                "WatchlistV2Screens.kt" to setOf("Primary"),
                "WrappedCards.kt" to setOf("Sashimi"),
                "WrappedHomeRow.kt" to setOf("Sashimi Wrapped", "Wrapped"),
            )
    }
}

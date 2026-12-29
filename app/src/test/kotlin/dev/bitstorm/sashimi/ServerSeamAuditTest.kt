package dev.bitstorm.sashimi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Screens and shared services ask a `MediaServerClient`, which is whatever the active server runs.
 * Each place that goes to Jellyfin's own client instead is here with its reason. A new one belongs in
 * [ALLOWED] only if nothing but Jellyfin has what it asks for; anything else belongs in the interface.
 */
class ServerSeamAuditTest {
    private val root = if (File("app/src/main").exists()) File(".") else File("..")

    /** core/... and app/..., from the package of each module. */
    private val sources =
        listOf("core" to "core/src/main/kotlin/dev/bitstorm/sashimi/core", "app" to "app/src/main/kotlin/dev/bitstorm/sashimi")
            .flatMap { (module, path) ->
                val top = root.resolve(path)
                top
                    .walk()
                    .filter { it.extension == "kt" }
                    .map { "$module/${it.relativeTo(top).invariantSeparatorsPath}" to it.readText() }
                    .toList()
            }

    /** Without imports and comments, which only name things. */
    private fun code(text: String) =
        text
            .replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .lines()
            .filterNot { it.startsWith("import ") }
            .joinToString("\n") { it.substringBefore(" //").let { line -> if (line.trimStart().startsWith("//")) "" else line } }

    private fun usesOfJellyfin(text: String): Set<String> =
        Regex(
            """\bServiceLocator\.jellyfin\b|\brequireJellyfin\(\)(\.\w+)?|(?<=\.)jellyfin\b(\??\.\w+)?|(?<!\w)JellyfinClient\b(\.\w+|::\w+)?""",
        ).findAll(code(text))
            .map { it.value.replace("?.", ".") }
            .toSet()

    @Test
    fun `Jellyfin's client is only used where this list says`() {
        assertTrue("found the sources", sources.size > 200)
        val found =
            sources
                .filter { (path, _) -> path !in JELLYFIN_ONLY }
                .flatMap { (path, text) -> usesOfJellyfin(text).map { "$path: $it" } }
                .toSet()
        assertEquals("not allowed yet", emptySet<String>(), found - ALLOWED.keys)
        assertEquals("allowed, and not there any more", emptySet<String>(), ALLOWED.keys - found)
    }

    @Test
    fun `every file listed as Jellyfin's own still is`() {
        val all = sources.toMap()
        val stale = JELLYFIN_ONLY.filter { path -> all[path]?.let { usesOfJellyfin(it).isEmpty() } ?: true }
        assertEquals(emptyList<String>(), stale)
    }

    private companion object {
        /** Whole files about something only Jellyfin has, or about talking to it. Hidden on another kind of server. */
        val JELLYFIN_ONLY =
            setOf(
                "core/network/JellyfinClient.kt",
                "core/admin/AdminDashboardSource.kt",
                "core/plugins/ServerPlugins.kt",
                "core/lists/SharedListsService.kt",
                "core/lists/WatchlistService.kt",
                "core/wrapped/WrappedService.kt",
                "core/settingssync/SettingsSyncService.kt",
                "core/quickconnect/QuickConnectSignIn.kt",
                "core/channels/ProgrammeGuide.kt",
                "core/channels/HomeChannels.kt",
                "core/channels/ChannelTuner.kt",
                "core/channels/ChannelManagement.kt",
                "app/ui/admin/AdminViewModel.kt",
                "app/ui/edit/EditArtworkViewModel.kt",
                "app/ui/edit/EditMetadataViewModel.kt",
                "app/ui/channels/Guide.kt",
                "app/ui/channels/ChannelEditing.kt",
                "app/ui/auth/AuthViewModel.kt",
                "app/ui/auth/AuthViewModelFactory.kt",
                "app/ui/settings/SignInTvDialog.kt",
            )

        private const val SEAM = "the seam itself"
        private const val NEW_ID = "makes a random id, asks nothing"
        private const val HEADER = "the name of a header; the request is Jellyfin's, from its connection()"

        val ALLOWED =
            mapOf(
                "core/server/MediaServerClient.kt: JellyfinClient" to SEAM,
                "core/server/MediaServerClient.kt: requireJellyfin()" to SEAM,
                "core/server/ActiveServerClient.kt: JellyfinClient" to SEAM,
                "core/server/ActiveServerClient.kt: jellyfin" to SEAM,
                "core/plex/PlexClient.kt: JellyfinClient" to "says that it has none",
                "app/di/ServiceLocator.kt: JellyfinClient" to "makes it, for what is Jellyfin's own",
                "app/di/ServiceLocator.kt: JellyfinClient.newDeviceId" to NEW_ID,
                "core/session/SessionManager.kt: JellyfinClient::newDeviceId" to NEW_ID,
                "core/downloads/DownloadUrlBuilder.kt: JellyfinClient.AUTHORIZATION_HEADER" to HEADER,
                "app/ui/player/TrickplayPreview.kt: JellyfinClient.AUTHORIZATION_HEADER" to HEADER,
                "app/ui/player/PlayerViewModel.kt: requireJellyfin()" to "channels",
                "app/ui/util/ImageUrls.kt: jellyfin.channelLogoUrl" to "channels",
                "app/ui/person/PersonViewModel.kt: jellyfin" to "the person pages, which only ask Jellyfin servers",
                "core/detail/ItemContextActions.kt: requireJellyfin().markFavorite" to "favorites",
                "core/detail/ItemContextActions.kt: requireJellyfin().removeFavorite" to "favorites",
                "core/detail/ItemContextActions.kt: requireJellyfin().refreshMetadata" to "refresh, for administrators",
                "app/ui/detail/DetailViewModel.kt: requireJellyfin().run" to "favorites",
                "app/ui/detail/DetailViewModel.kt: requireJellyfin().refreshMetadata" to "refresh, for administrators",
                "app/ui/detail/DetailViewModel.kt: requireJellyfin().deleteItem" to "delete, for administrators",
            )
    }
}

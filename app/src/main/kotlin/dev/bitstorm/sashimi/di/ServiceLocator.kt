package dev.bitstorm.sashimi.di

import android.content.Context
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dev.bitstorm.sashimi.BuildConfig
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.cast.CastService
import dev.bitstorm.sashimi.cast.Casting
import dev.bitstorm.sashimi.cast.GoogleCastDevices
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.cast.CastDevices
import dev.bitstorm.sashimi.core.cast.CastLedger
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastRelay
import dev.bitstorm.sashimi.core.cast.PrefsCastLedger
import dev.bitstorm.sashimi.core.cast.RelayRoute
import dev.bitstorm.sashimi.core.cast.endLastCast
import dev.bitstorm.sashimi.core.channels.ChannelManagement
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.core.channels.HomeChannels
import dev.bitstorm.sashimi.core.channels.ReminderAlarm
import dev.bitstorm.sashimi.core.channels.ServerClock
import dev.bitstorm.sashimi.core.deeplink.DeepLinkTarget
import dev.bitstorm.sashimi.core.deeplink.PendingDeepLink
import dev.bitstorm.sashimi.core.downloads.DownloadDatabase
import dev.bitstorm.sashimi.core.downloads.DownloadFileManager
import dev.bitstorm.sashimi.core.downloads.DownloadFolds
import dev.bitstorm.sashimi.core.downloads.DownloadManager
import dev.bitstorm.sashimi.core.downloads.DownloadRepository
import dev.bitstorm.sashimi.core.downloads.DownloadSchema
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesStore
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSync
import dev.bitstorm.sashimi.core.downloads.NetworkMonitor
import dev.bitstorm.sashimi.core.downloads.PlexDownloadEntries
import dev.bitstorm.sashimi.core.downloads.PrefsPlexDownloadRecordStore
import dev.bitstorm.sashimi.core.downloads.PrefsTierEncodeLedger
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.AndroidCodecCapabilities
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.PrefsThroughputPersistence
import dev.bitstorm.sashimi.core.playback.SustainedThroughputStore
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.plex.PlexAccountStore
import dev.bitstorm.sashimi.core.plex.PlexConnect
import dev.bitstorm.sashimi.core.plex.PlexConnectionPicker
import dev.bitstorm.sashimi.core.plex.PlexConnections
import dev.bitstorm.sashimi.core.plex.PlexIdentity
import dev.bitstorm.sashimi.core.plex.PlexServerAccess
import dev.bitstorm.sashimi.core.plex.PlexSignOut
import dev.bitstorm.sashimi.core.plex.PlexTrouble
import dev.bitstorm.sashimi.core.plex.PlexTvClient
import dev.bitstorm.sashimi.core.plex.SavedPlexServers
import dev.bitstorm.sashimi.core.plugins.ServerPlugins
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.core.remote.RemoteControlConnection
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.remote.RemoteMessageBoard
import dev.bitstorm.sashimi.core.remote.RemoteSessionKey
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.search.ServerSearch
import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import dev.bitstorm.sashimi.core.seerr.PlexPinSignIn
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.LocalNetwork
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.server.localNetworks
import dev.bitstorm.sashimi.core.session.EncryptedTokenStore
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.PrefsDownloadFoldStore
import dev.bitstorm.sashimi.core.session.PrefsHiddenSeriesStore
import dev.bitstorm.sashimi.core.session.PrefsHomeRowStore
import dev.bitstorm.sashimi.core.session.PrefsKeepNextEpisodesStore
import dev.bitstorm.sashimi.core.session.PrefsPlexPutBackStore
import dev.bitstorm.sashimi.core.session.PrefsRecentSearchStore
import dev.bitstorm.sashimi.core.session.PrefsReminderStore
import dev.bitstorm.sashimi.core.session.PrefsSeerrSettingsStore
import dev.bitstorm.sashimi.core.session.PrefsServerClockStore
import dev.bitstorm.sashimi.core.session.PrefsServerStore
import dev.bitstorm.sashimi.core.session.PrefsTrackMemoryStore
import dev.bitstorm.sashimi.core.session.PrefsWrappedHomeRowStore
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerScopedClients
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.SessionSnapshot
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.settingssync.AppSyncedSettings
import dev.bitstorm.sashimi.core.settingssync.JellyfinSettingsSyncTransport
import dev.bitstorm.sashimi.core.settingssync.PrefsSettingsSyncState
import dev.bitstorm.sashimi.core.settingssync.SettingsSyncService
import dev.bitstorm.sashimi.core.settingssync.SyncingHomeRowStore
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.core.util.appCoroutineScope
import dev.bitstorm.sashimi.core.util.retryWithBackoff
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.core.wrapped.WrappedHomeRowMemory
import dev.bitstorm.sashimi.core.wrapped.WrappedService
import dev.bitstorm.sashimi.herotrailer.HeroTrailerController
import dev.bitstorm.sashimi.reminders.AndroidReminderAlarm
import dev.bitstorm.sashimi.themesong.ThemeSongService
import dev.bitstorm.sashimi.ui.theme.ServerAccent
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Minimal hand-rolled DI. M1 has no need for a framework; a single process-wide
 * graph built from the Application context is enough. The JellyfinClient and
 * SessionManager are the Android analogues of the Swift `.shared` singletons.
 */
object ServiceLocator {
    private const val PREFS = "sashimi_device"
    private const val KEY_DEVICE_ID = "deviceId"

    /** The active server, whatever it runs: for screens, and for services every kind of server has. */
    lateinit var client: MediaServerClient
        private set

    /**
     * For what only Jellyfin has. Signed in to nothing while another kind of server is active, so
     * everything it is asked then fails without a request.
     */
    lateinit var jellyfin: JellyfinClient
        private set

    lateinit var session: SessionManager
        private set

    /** Sign-ins, sign-outs, server and user switches; what the account-bound services below follow. */
    private lateinit var sessionSnapshots: Flow<SessionSnapshot>

    /** Makes the clients for saved Plex servers and keeps them reachable. Says when plex.tv has given one up: [PlexConnections.trouble]. */
    lateinit var plexConnections: PlexConnections
        private set

    /** The one Plex account of this app: its Plex servers, Requests and the Watchlist share it. */
    lateinit var plexAccount: PlexAccountStore
        private set

    /** Whether adding a Plex server is offered, and with it the shared account. Off, everything is as it was without Plex. */
    val offersPlex: Boolean get() = (OFFERS_PLEX_SERVERS || BuildConfig.DEBUG) && session.canUsePlex

    /** Signing in with Plex and picking servers, or signing in to [target] again. A television has no web page: [strongPin] is false. */
    fun plexConnect(
        scope: CoroutineScope,
        strongPin: Boolean,
        target: ServerConfig?,
    ) = PlexConnect(
        accounts = plexAccount,
        signIn = plexSignIn,
        session = session,
        picker = { id -> PlexConnectionPicker.forServer(id, plexIdentity()) },
        scope = scope,
        strongPin = strongPin,
        target = target,
    )

    val plexSignOut: PlexSignOut by lazy { PlexSignOut(plexAccount, session, seerr, watchlistLinker) }

    private fun plexIdentity() = PlexIdentity(plexSignIn.clientIdentifier, AppVersion(BuildConfig.VERSION_NAME).number)

    /**
     * Clients for work tied to one saved server: the person filmography, a
     * detail route opened from it, and that title's playback, downloads and
     * theme song. Other servers get their own client; the shared [client]
     * always follows the active server and is never repointed.
     */
    lateinit var serverClients: ServerScopedClients
        private set

    /**
     * Whether the signed-in user is a Jellyfin administrator, which decides
     * whether Settings offers the server dashboard. Re-read on every launch,
     * sign-in (Quick Connect included) and server switch.
     */
    val adminGate = AdminGate()

    /** Settings › Server Plugins: kept here, so that the row in Settings and the page share one answer. */
    val serverPlugins by lazy { ServerPlugins(jellyfin, appScope + Dispatchers.Main, onNotAdmin = adminGate::forbidden) }

    /** Whether the session socket should be open: the app is foreground or something plays. */
    val remotePresence = RemoteControlPresence()

    /**
     * The active server's session socket: it makes this device controllable
     * from the server dashboard (Stop, Send a message). Commands arrive on
     * [RemoteControlConnection.commands]; the player handles Stop.
     */
    lateinit var remoteControl: RemoteControlConnection
        private set

    /** The server message on screen, drawn over everything by MainScreen and TvShell. */
    lateinit var remoteMessages: RemoteMessageBoard
        private set

    lateinit var homeRowSettings: HomeRowSettings
        private set

    /** Shared lists on the active server (playlists + subscriptions). */
    val sharedLists: dev.bitstorm.sashimi.core.lists.SharedListsService by lazy {
        dev.bitstorm.sashimi.core.lists
            .SharedListsService(jellyfin)
    }

    /** Series removed from Continue Watching, per server + user. */
    lateinit var continueWatchingHides: ContinueWatchingHides
        private set

    lateinit var recentSearchStore: RecentSearchStore
        private set

    lateinit var trackMemory: TrackMemory
        private set

    lateinit var appSettings: AppSettings
        private set

    /**
     * Playback, display and Home row settings synced across the user's
     * devices on the active server (WORK-106). Reconciles on foreground,
     * sign-in and server or user switch; pushes each local change.
     */
    lateinit var settingsSync: SettingsSyncService
        private set

    /**
     * The person's Seerr (Overseerr/Jellyseerr) account for requests. Not set
     * up means no request UI anywhere. Its cookie lives in the encrypted token
     * store, keyed per Jellyfin account and Seerr server.
     */
    lateinit var seerr: SeerrSession
        private set

    /** The signed-in user's Watchlist (Sashimi Lists plugin 0.2.0+; hidden without it). */
    val watchlist: dev.bitstorm.sashimi.core.lists.WatchlistService by lazy {
        dev.bitstorm.sashimi.core.lists
            .WatchlistService(jellyfin)
    }

    /**
     * The signed-in user's Wrapped (Sashimi Lists plugin 0.4.0+; a 404 hides it). Cleared on
     * sign-out and on a server or user switch, then re-read for the new session.
     */
    val wrapped: WrappedService by lazy { WrappedService(jellyfin) }

    /** The active server's time, by which its channels run. */
    var serverClock: ServerClock = ServerClock()
        private set

    /** What the active server's channels have on. */
    val channels: HomeChannels by lazy { HomeChannels(jellyfin, serverClock) }

    /** Changing the channels from the app: for administrators, on a server whose plugin has it. */
    val channelManagement: ChannelManagement by lazy {
        ChannelManagement(jellyfin, appScope, adminGate.isAdmin, onNotAdmin = adminGate::forbidden)
    }

    /** "Remind Me" in the channels' guide. For the main thread. */
    lateinit var reminders: ChannelReminders
        private set

    /** Shows the signed-in account's reminders, once it is known whose that is. */
    suspend fun useReminderAccount() {
        session.isRestoring.first { !it }
        serverClock.useAccount(accountKey())
        reminders.useAccount(accountKey())
    }

    /** Which Wrapped years this device hid from the Home row. */
    lateinit var wrappedHomeRow: WrappedHomeRowMemory
        private set

    /** Plex PIN sign-in for the Watchlist's Connect Plex; the same client id Requests uses. */
    lateinit var plexSignIn: PlexPinSignIn
        private set

    val watchlistLinker: dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker<UiText> by lazy {
        dev.bitstorm.sashimi.core.lists
            .WatchlistPlexLinker(
                watchlist,
                appScope,
                isAdmin = { adminGate.isAdmin.value },
                linkedNotice = uiText(R.string.plex_watchlist_linked),
            )
    }

    val watchlistConnectPlex: dev.bitstorm.sashimi.core.lists.WatchlistConnectPlex by lazy {
        dev.bitstorm.sashimi.core.lists
            .WatchlistConnectPlex(plexSignIn, watchlistLinker, plexAccount.takeIf { offersPlex })
    }

    lateinit var playbackEngine: PlaybackEngine
        private set

    /** Playing on a TV with Chromecast. Null where that can't be: on a TV itself, and without Play services. */
    var casting: Casting? = null
        private set

    /** The notification was tapped: the controls are wanted, once. */
    val wantsCastControls = MutableStateFlow(false)

    private fun isCasting(): Boolean = casting?.playback?.state?.value != null

    lateinit var networkMonitor: NetworkMonitor
        private set

    /** Where a sign-in looks for servers: the Wi-Fi and wired networks this device is on at that moment. */
    lateinit var localNetworks: () -> List<LocalNetwork>
        private set

    /** Volatile: written on the main thread, read by download workers on theirs. */
    @Volatile
    lateinit var downloadManager: DownloadManager
        private set

    /** For a download worker, which WorkManager may start before [init] is done. */
    val downloadManagerOrNull: DownloadManager? get() = if (::downloadManager.isInitialized) downloadManager else null

    lateinit var downloadFileManager: DownloadFileManager
        private set

    /** The shows and seasons folded in Downloads. */
    lateinit var downloadFolds: DownloadFolds
        private set

    /** Per-show "Keep next episodes downloaded" settings. */
    lateinit var keepNextEpisodes: KeepNextEpisodesStore
        private set

    /** Applies [keepNextEpisodes]: deletes watched episodes, queues the next ones. */
    lateinit var keepNextSync: KeepNextEpisodesSync
        private set

    /**
     * Owns theme-song playback and the show-visit state. App-level on purpose:
     * screens report intent to it and never touch the player themselves.
     */
    lateinit var themeSongs: ThemeSongService
        private set

    /**
     * Owns the detail-screen hero trailer: the player, which screen shows it,
     * and the server encode behind it. App-level like [themeSongs].
     */
    lateinit var heroTrailers: HeroTrailerController
        private set

    /**
     * Scope for work that must outlive the UI that started it -- a mutation the
     * user has already committed to must not be cancelled just because they
     * navigated away or the row scrolled out of view.
     */
    val appScope = appCoroutineScope()

    /**
     * A `sashimi://` deep link captured by [dev.bitstorm.sashimi.MainActivity]
     * that hasn't been consumed yet. Stashed here (rather than routed straight
     * into the NavHost) so a cold start while signed-out defers the link until
     * after authentication — the port of the iOS ContentView `pendingDeepLink`.
     */
    private val pendingLink = PendingDeepLink()
    val pendingDeepLink: StateFlow<String?> = pendingLink.link

    fun setPendingDeepLink(uri: String?) = pendingLink.set(uri)

    /** Takes the stashed link whether or not it resolves, so a bad one never lingers. */
    fun takePendingDeepLink(): DeepLinkTarget? = pendingLink.take()

    private val requestsAddressChecks = MutableStateFlow(0)

    /** Reads the Requests address the server sets again: an administrator can change it at any time. */
    fun checkRequestsAddress() = requestsAddressChecks.update { it + 1 }

    /**
     * The signed-in server + user ("serverId/userId"), or null when signed out:
     * the key for device-local memory that belongs to one account (#318).
     */
    private fun accountKey(): String? {
        if (!session.isAuthenticated.value) return null
        val server = session.activeServerId.value ?: return null
        val user = session.currentUser.value?.id ?: return null
        return "$server/$user"
    }

    /** [accountKey] of every saved server. */
    private fun savedAccountKeys(): List<String> = session.servers.value.map { "${it.id}/${it.userId}" }

    fun init(context: Context) {
        if (::client.isInitialized) return
        val app = context.applicationContext

        // The version the server dashboard shows for this device. Without it every
        // session reported the client's placeholder default, 0.1.0 (#163).
        jellyfin = JellyfinClient(deviceId = stableDeviceId(app), clientVersion = AppVersion(BuildConfig.VERSION_NAME).number)
        val serverStore = PrefsServerStore(app)
        // One instance for every sign-in and the Seerr cookie: two would race to
        // create the same encrypted file's keyset on first launch.
        val tokenStore = EncryptedTokenStore(app)
        val seerrSettings = PrefsSeerrSettingsStore(app)
        val plexTv = plexTvAddresses(app)
        val plexFactory = { id: String -> PlexPinClient(id, AppVersion(BuildConfig.VERSION_NAME).number, pinsUrl = plexTv.pins) }
        plexSignIn = PlexPinSignIn(seerrSettings, plexFactory, signInPage = plexTv.signInPage)
        plexAccount =
            PlexAccountStore(
                tokenStore,
                Dispatchers.IO,
            ) { PlexTvClient(it, plexIdentity(), userUrl = plexTv.user, resourcesUrl = plexTv.resources) }
        plexConnections = plexConnections(app)
        val active = ActiveServerClient(jellyfin, plexConnections)
        client = active
        session =
            SessionManager(
                gateway = jellyfin,
                serverStore = serverStore,
                tokenStore = tokenStore,
                scope = appScope,
                main = Dispatchers.Main,
                removedServers = serverStore,
                // The sign-in is gone from the store by then, and what a Plex server has prepared needs it.
                onServerRemoved = { server, credential ->
                    downloadManager.serverRemoved(server.id, credential?.let { serverClients.dedicated(server, it) })
                },
                onAccount = { seerr.useAccount(it) },
                onAccountGone = { account, signedOut -> seerr.forgetAccount(account, keepsAddress = signedOut) },
                // Goes on while the phone sleeps: a code can be approved on another device meanwhile.
                nowMillis = SystemClock::elapsedRealtime,
                plex = active,
            )
        sessionSnapshots = SessionSnapshot.of(session.isAuthenticated, session.activeServerId, session.currentUser)
        serverClients =
            ServerScopedClients(
                shared = client,
                activeServerId = { session.activeServerId.value },
                servers = { session.servers.value },
                credentialFor = session::credentialFor,
                unattributed = jellyfin,
                nobody = { JellyfinClient(deviceId = stableDeviceId(app), clientVersion = AppVersion(BuildConfig.VERSION_NAME).number) },
            ) { server, credential ->
                when (server.kind) {
                    ServerKind.JELLYFIN -> jellyfin.forServer(server.url, credential, server.userId)
                    // No handler: this may not be the active server.
                    ServerKind.PLEX -> plexConnections.create(server, credential, onTokenRefused = null)
                }
            }
        appScope.launch {
            sessionSnapshots.collectLatest { (auth) ->
                if (auth) refreshAdminGate() else adminGate.signedOut()
            }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            plexConnections.trouble.filterNotNull().collect { trouble ->
                val server = session.servers.value.firstOrNull { it.id == trouble.serverId }
                if (server != null && trouble.reason == PlexTrouble.NO_LONGER_SHARED) session.reportUnshared(server)
            }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            combine(session.isAuthenticated, session.activeServerId, session.servers) { isSignedIn, id, servers ->
                servers.firstOrNull { isSignedIn && it.id == id }?.kind ?: ServerKind.JELLYFIN
            }.collect { ServerAccent.kind = it }
        }
        homeRowSettings =
            HomeRowSettings(
                SyncingHomeRowStore(PrefsHomeRowStore(app, ::accountKey, ::savedAccountKeys)) { key ->
                    if (::settingsSync.isInitialized && offers { settingsSync }) settingsSync.localChanged(key)
                },
                ::accountKey,
            )
        // Each account keeps its own Home order (#318): show it as soon as the
        // session changes, not only at the next library reconcile. A stashed
        // deep link is dropped on sign-out or an account switch.
        appScope.launch(Dispatchers.Main) {
            sessionSnapshots.collect {
                homeRowSettings.accountChanged()
                pendingLink.accountChanged(accountKey())
            }
        }
        continueWatchingHides = ContinueWatchingHides(PrefsHiddenSeriesStore(app))
        recentSearchStore = RecentSearchStore(PrefsRecentSearchStore(app))
        trackMemory = TrackMemory(PrefsTrackMemoryStore(app))
        appSettings =
            AppSettings(
                app,
                serverIds = { session.servers.value.map { it.id } },
                account = ::accountKey,
                savedAccounts = ::savedAccountKeys,
            )
        startSettingsSync(app)
        seerr =
            SeerrSession(
                settings = seerrSettings,
                cookies = tokenStore,
                plexFactory = plexFactory,
                // Requests sign-in offers to link the Watchlist to the same Plex account (asked first: the server keeps the token).
                onPlexToken = { token -> if (offers { watchlist }) watchlistLinker.autoLinkInBackground(token) },
                savedAccounts = { session.servers.value.map { it.account } },
                plexAccount = plexAccount.takeIf { offersPlex },
            )
        // For each server and account: a stored cookie is checked with the request server (without
        // one it stays off the network), and the Requests address the Jellyfin server sets (Sashimi
        // Lists 0.3.0) is read; none when signed out, on Plex or the plugin is older. Not before the saved
        // accounts are known: a sign-in kept by an earlier version may belong to one of them.
        appScope.launch(Dispatchers.Main) {
            session.isRestoring.first { !it }
            combine(sessionSnapshots, requestsAddressChecks) { session, _ -> session }.collectLatest { (auth) ->
                coroutineScope {
                    launch { seerr.restore() }
                    seerr.syncServerSetAddress { if (auth && offers { watchlist }) watchlist.config()?.requestsUrl else null }
                }
            }
        }
        serverClock = ServerClock(PrefsServerClockStore(app))
        startWrapped(app)
        startReminders(app)
        startChannelManagement()
        networkMonitor = NetworkMonitor(app)
        localNetworks = { localNetworks(app) }
        // Unconfined: known the moment it changes, before the next request goes out.
        appScope.launch(Dispatchers.Unconfined) {
            networkMonitor.network.drop(1).collect { network ->
                plexConnections.networkChanged(session.activeServerId.value.takeIf { network != null })
            }
        }
        startRemoteControl()
        playbackEngine =
            PlaybackEngine(
                client,
                DeviceProfileBuilder(
                    AndroidCodecCapabilities(
                        app,
                        dev.bitstorm.sashimi.ui.util
                            .isTelevision(app),
                    ) {
                        dev.bitstorm.sashimi.playback.RoutedAudioOutput
                            .read(app)
                    },
                ),
                throughput = SustainedThroughputStore(PrefsThroughputPersistence(app)),
                linkKind = networkMonitor::linkKind,
            )
        // Measure the active server's link at sign-in, on a server switch and when
        // the network returns, not only when the player opens: otherwise the first
        // remote title started on the unmeasured default.
        appScope.launch {
            playbackEngine.prewarmOn(session.serverUrl, networkMonitor.isOnline) {
                appSettings.maxBitrate.value == 0 && offers { adaptiveQuality }
            }
        }
        themeSongs = ThemeSongService(app, serverClients::clientFor, appSettings, appScope, ::isCasting)

        heroTrailers =
            HeroTrailerController(
                context = app,
                client = { client },
                engine = { playbackEngine },
                activeServerId = { session.activeServerId.value },
                settings = appSettings,
                network = networkMonitor,
                themeIsPlaying = themeSongs.isPlaying,
                themeEnding = themeSongs.endingNaturally,
                appScope = appScope,
                isCasting = ::isCasting,
            )
        downloadFileManager = DownloadFileManager(app)
        // Read from the store, not the session: the migration runs on the first
        // query, which can beat the session restore.
        val db =
            DownloadDatabase.open(app, legacyServerId = {
                // Older than any other kind of server.
                val jellyfinIds = serverStore.loadServers().filter { it.kind == ServerKind.JELLYFIN }.map { it.id }
                DownloadSchema.legacyServerId(serverStore.getActiveServerId(), jellyfinIds)
            })
        downloadFolds = DownloadFolds(PrefsDownloadFoldStore(app))
        keepNextEpisodes = KeepNextEpisodesStore(PrefsKeepNextEpisodesStore(app))
        downloadManager =
            DownloadManager(
                context = app,
                repository = DownloadRepository(db.downloadDao()),
                fileManager = downloadFileManager,
                clientFor = serverClients::forRecord,
                networkMonitor = networkMonitor,
                authenticated = session.isAuthenticated,
                scope = appScope,
                tierEncodes = PrefsTierEncodeLedger(app),
                removedServers = serverStore,
                plexEntries = PlexDownloadEntries(PrefsPlexDownloadRecordStore(app)),
                allowsMobileData = appSettings.downloadOverMobileData,
                deletesWatched = appSettings.deleteDownloadsAfterWatching,
                episodeLetters = { app.resources.episodeLetters() },
                keepNext = keepNextEpisodes,
            )
        startKeepNextEpisodes(app)
        startCasting(app)
    }

    /**
     * Wrapped follows the session: dropped on sign-out, and on a server or user switch dropped
     * before the new session's is read, so the old user's never shows for the new one.
     */
    private fun startWrapped(app: Context) {
        wrappedHomeRow = WrappedHomeRowMemory(PrefsWrappedHomeRowStore(app), ::accountKey)
        // Main, like the Seerr collector above: the clear runs on the thread the UI reads and refreshes from.
        appScope.launch(Dispatchers.Main) {
            sessionSnapshots.collectLatest { (auth) ->
                channels.clear()
                channelManagement.clear()
                wrapped.clear()
                wrappedHomeRow.accountChanged()
                if (auth && offers { this.wrapped }) wrapped.refresh(force = true)
            }
        }
    }

    private fun startCasting(app: Context) {
        val isTv =
            dev.bitstorm.sashimi.ui.util
                .isTelevision(app)
        val devices = if (isTv) null else GoogleCastDevices.ifAvailable(app)
        val ledger = PrefsCastLedger(app)
        if (devices != null) startCasting(app, devices, ledger)
        appScope.launch {
            session.isRestoring.first { !it }
            endLastCast(ledger, serverClients::dedicated, playbackEngine::withClient)
        }
    }

    @VisibleForTesting
    internal fun startCasting(
        app: Context,
        devices: CastDevices,
        ledger: CastLedger,
        commands: () -> Flow<RemoteCommand> = { remoteControl.commands },
    ) {
        val route = RelayRoute(app) { appSettings.downloadOverMobileData.value }
        val playback =
            CastPlayback(
                devices = devices,
                startRelay = { tv -> CastRelay.start(tv, localNetworks(), route::client) },
                isStillAt = { tv, url ->
                    localNetworks().firstOrNull { it.contains(tv) }?.address?.hostAddress == url.toHttpUrlOrNull()?.host
                },
                engineFor = playbackEngine::withClient,
                settings = appSettings,
                trackMemory = trackMemory,
                ledger = ledger,
                presence = remotePresence,
                keepNext = keepNextSync,
                hides = continueWatchingHides,
                scope = appScope + Dispatchers.Main.immediate,
                now = SystemClock::elapsedRealtime,
                refusals = route.refusals,
            )
        casting = Casting(devices, playback)
        appScope.launch(Dispatchers.Main.immediate) {
            // The notification, and what keeps this device awake to hand the TV its video. From when the TV is picked: once
            // it is connected the app may be out of sight, and Android doesn't let it begin then.
            playback.isInUse.filter { it }.collect { CastService.start(app) }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            // Stop on the server's dashboard. The socket is the active server's.
            commands().filter { it == RemoteCommand.Stop }.collect {
                if (playback.state.value?.serverId == session.activeServerId.value) playback.stop(bringsBack = false)
            }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            combine(session.isAuthenticated, session.servers, session.isRestoring) { isSignedIn, servers, isRestoring ->
                if (isRestoring) null else servers.map { it.id }.takeIf { isSignedIn }.orEmpty()
            }.filterNotNull().collect { servers ->
                playback.state.value?.let { if (it.serverId !in servers) playback.stop(bringsBack = false) }
            }
        }
    }

    /** A TV has no notifications to look at: there a reminder only shows while the app is open. */
    private fun startReminders(app: Context) {
        val isTv =
            dev.bitstorm.sashimi.ui.util
                .isTelevision(app)
        reminders = ChannelReminders(PrefsReminderStore(app), if (isTv) ReminderAlarm.None else AndroidReminderAlarm(app), serverClock)
        appScope.launch(Dispatchers.Main) { sessionSnapshots.collect { useReminderAccount() } }
        appScope.launch(Dispatchers.Main) { serverClock.isAhead.collect { reminders.clockChanged() } }
    }

    private fun startChannelManagement() {
        appScope.launch(Dispatchers.Main) {
            combine(adminGate.isAdmin, session.activeServerId, networkMonitor.isOnline, ::Triple).collectLatest { (isAdmin, _, isOnline) ->
                if (isAdmin && isOnline && offers { channels }) retryWithBackoff { channelManagement.check() }
            }
        }
        appScope.launch(Dispatchers.Main) { channelManagement.changes.collect { channels.load() } }
        appScope.launch(Dispatchers.Main) { channelManagement.deleted.collect(reminders::forgetChannel) }
    }

    /**
     * Settings sync: a change in the app is pushed; the app coming to the
     * foreground, signing in and switching server or user reconcile.
     */
    private fun startSettingsSync(app: Context) {
        settingsSync =
            SettingsSyncService(
                transport = JellyfinSettingsSyncTransport(jellyfin),
                local = AppSyncedSettings(appSettings, homeRowSettings),
                state = PrefsSettingsSyncState(app, ::accountKey),
                scope = appScope,
                main = Dispatchers.Main,
            )
        // Every account, one on a server without settings sync too: what it changes is its own.
        appScope.launch(Dispatchers.Main) { sessionSnapshots.collect { appSettings.accountChanged() } }
        appSettings.onSyncedSettingChanged = { key -> if (offers { settingsSync }) settingsSync.localChanged(key) }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    if (session.isAuthenticated.value && offers { settingsSync }) settingsSync.reconcileInBackground()
                }
            },
        )
        appScope.launch {
            sessionSnapshots.collectLatest { (auth) ->
                if (auth && offers { settingsSync }) runCatchingCancellable { settingsSync.reconcile() }
            }
        }
    }

    /**
     * Keep next episodes downloaded. Triggers, as on Apple: app foreground
     * (MainActivity), the network coming back, a download completing, and a
     * player closing (PlayerViewModel). The sync itself is debounced.
     */
    private fun startKeepNextEpisodes(app: Context) {
        keepNextSync =
            KeepNextEpisodesSync(
                store = keepNextEpisodes,
                clientFor = { serverId -> serverClients.clientFor(serverId)?.takeIf { it.capabilities.keepNextEpisodes } },
                downloads = { downloadManager.downloads.value },
                enqueue = { items, quality, serverId -> downloadManager.enqueueDownloads(items, quality, serverId, byKeepNext = true) },
                delete = { downloadManager.deleteForKeepNext(it) },
                isOnline = { networkMonitor.isOnline.value && session.isAuthenticated.value },
                scope = appScope,
            )
        appScope.launch {
            networkMonitor.isOnline
                .drop(1)
                .filter { it }
                .collect { keepNextSync.scheduleSync() }
        }
        appScope.launch {
            downloadManager.downloads
                .map { rows -> rows.count { it.isComplete } }
                .distinctUntilChanged()
                .drop(1)
                .collect { keepNextSync.scheduleSync() }
        }
    }

    /**
     * Opens the socket for the active server's signed-in user while
     * [remotePresence] wants it, and routes DisplayMessage to the board. The
     * socket follows [jellyfin], which has no target while the active server is of another kind.
     */
    private fun startRemoteControl() {
        remoteMessages = RemoteMessageBoard(appScope)
        remoteControl =
            RemoteControlConnection(
                connector = jellyfin.remoteSocketConnector(),
                resolveTarget = jellyfin::remoteTarget,
                registerCapabilities = { jellyfin.reportCapabilities() },
            )
        val keys =
            combine(
                session.isAuthenticated,
                session.activeServerId,
                session.currentUser,
                remotePresence.wanted,
                networkMonitor.isOnline,
            ) { auth, server, user, wanted, online ->
                RemoteSessionKey.of(auth, server, user?.id, wanted, online)
            }
        appScope.launch { remoteControl.run(keys) }
        // Not of [keys]: a message stays up when the connection drops.
        val person =
            combine(session.isAuthenticated, session.activeServerId, session.currentUser) { auth, server, user ->
                RemoteSessionKey.of(auth, server, user?.id, wanted = true, online = true)
            }
        appScope.launch { remoteMessages.follow(person, remoteControl.received) }
    }

    /** The clients for the saved Plex servers. */
    private fun plexConnections(app: Context): PlexConnections {
        val saved =
            object : SavedPlexServers {
                override fun all() = session.servers.value

                override fun server(serverId: String) = session.servers.value.firstOrNull { it.id == serverId }

                override fun requestsServer() = seerr.serverUrl.value

                override suspend fun update(
                    serverId: String,
                    change: (PlexServerInfo) -> PlexServerInfo,
                ) = session.updatePlexServer(serverId, change)

                override suspend fun saveToken(
                    serverId: String,
                    token: String,
                ) = session.savePlexToken(serverId, token)
            }
        return PlexConnections(
            saved,
            access = { PlexServerAccess(plexAccount, { id -> PlexConnectionPicker.forServer(id, plexIdentity()) }) },
            version = AppVersion(BuildConfig.VERSION_NAME).number,
            scope = appScope,
            putBacks = PrefsPlexPutBackStore(app),
            plexPass = { plexAccount.plexPass(it) },
            nowMillis = SystemClock::elapsedRealtime,
        )
    }

    /** Whether the active server is of a kind that has this. Nothing of what it hasn't runs meanwhile. */
    private inline fun offers(what: ServerCapabilities.() -> Boolean): Boolean = session.capabilities.value.what()

    /** Re-reads the admin flag for the active server's user. */
    suspend fun refreshAdminGate() {
        if (offers { dashboard }) adminGate.refresh { jellyfin.getCurrentUser() } else adminGate.signedOut()
    }

    /** Asks every saved server, each as its own user. */
    fun serverSearch(): ServerSearch =
        ServerSearch(
            shared = client,
            servers = { session.servers.value },
            activeServerId = { session.activeServerId.value },
            credentialFor = { session.credentialFor(it.id) },
            clientFor = serverClients::dedicated,
        )

    /**
     * The per-server client for a saved server, or null when that server is no
     * longer saved or has no token (signed out, or dropped by a past expiry).
     */
    fun clientForServer(serverId: String): MediaServerClient? = serverClients.dedicated(serverId)

    /**
     * The client to play a title from [serverId] with: the shared client for
     * the active server (or null), that server's own client otherwise. Null when
     * that server is no longer saved or has no token. A download, from [downloadServerId], always has one.
     */
    fun playbackClientFor(
        serverId: String?,
        downloadServerId: String? = null,
    ): MediaServerClient? = serverClients.forPlayback(serverId, downloadServerId)

    /** Whose download of [itemId] plays when the route doesn't say, or null when there is none. */
    fun downloadServerFor(itemId: String): String? = downloadManager.serverOfPlayable(itemId, session.activeServerId.value)

    /** The server a title is played from, by what the route says of it. */
    fun playbackServerId(
        serverId: String?,
        downloadServerId: String?,
    ): String? = serverId ?: downloadServerId ?: session.activeServerId.value

    /** A UUID generated once per install and reused (mirrors the Swift deviceId). */
    private fun stableDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = JellyfinClient.newDeviceId()
        prefs.edit { putString(KEY_DEVICE_ID, id) }
        return id
    }
}

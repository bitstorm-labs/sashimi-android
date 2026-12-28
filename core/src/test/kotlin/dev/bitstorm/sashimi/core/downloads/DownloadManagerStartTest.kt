package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.session.InMemoryRemovedServers
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/**
 * The manager starts working while it is still being made. On a real dispatcher that is a race; here
 * everything it launches runs at once, inside the constructor, up to the first thing it has to wait for.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadManagerStartTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val failures = mutableListOf<Throwable>()
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> failures += e })
    private lateinit var db: DownloadDatabase

    /** A table that never makes anybody wait. */
    private class ImmediateDao(
        dao: DownloadDao,
        private val rows: MutableList<DownloadedItemEntity>,
    ) : DownloadDao by dao {
        override fun observeAll() = flowOf(rows.toList())

        override suspend fun getAll() = rows.toList()

        override suspend fun get(
            serverId: String,
            itemId: String,
        ) = rows.find { it.serverId == serverId && it.itemId == itemId }

        override suspend fun delete(
            serverId: String,
            itemId: String,
        ) {
            rows.removeAll { it.serverId == serverId && it.itemId == itemId }
        }
    }

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        db = Room.inMemoryDatabaseBuilder(context, DownloadDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun `a server removed just before the last run ended is cleared as the manager is made`() {
        val row =
            DownloadedItemEntity(
                itemId = "item-1",
                name = "Movie",
                itemType = "Movie",
                status = DownloadStatus.QUEUED.wireName,
                quality = DownloadQuality.ORIGINAL.wireName,
                dateAdded = 1,
                serverId = "server-a",
            )
        val rows = mutableListOf(row)
        val files = DownloadFileManager(context)
        val partial = files.partialFile(row.key).apply { parentFile!!.mkdirs() }.apply { writeText("half a film") }

        DownloadManager(
            context = context,
            repository = DownloadRepository(ImmediateDao(db.downloadDao(), rows)),
            fileManager = files,
            clientFor = { null },
            networkMonitor = NetworkMonitor(context),
            authenticated = MutableStateFlow(false),
            scope = scope,
            tierEncodes = InMemoryTierEncodeLedger(),
            removedServers = InMemoryRemovedServers().apply { add("server-a") },
        )

        assertEquals(emptyList<Throwable>(), failures)
        assertEquals(emptyList<DownloadedItemEntity>(), rows)
        assertEquals(false, partial.exists())
    }
}

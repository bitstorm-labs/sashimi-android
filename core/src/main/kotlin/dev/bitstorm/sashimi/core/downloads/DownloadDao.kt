package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    /** Reactive stream of every download row, newest-added first (drives the UI). */
    @Query("SELECT * FROM downloaded_items ORDER BY dateAdded DESC")
    fun observeAll(): Flow<List<DownloadedItemEntity>>

    @Query("SELECT * FROM downloaded_items ORDER BY dateAdded DESC")
    suspend fun getAll(): List<DownloadedItemEntity>

    @Query("SELECT * FROM downloaded_items WHERE serverId = :serverId AND itemId = :itemId")
    suspend fun get(
        serverId: String,
        itemId: String,
    ): DownloadedItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DownloadedItemEntity)

    @Query("DELETE FROM downloaded_items WHERE serverId = :serverId AND itemId = :itemId")
    suspend fun delete(
        serverId: String,
        itemId: String,
    )

    @Query("DELETE FROM downloaded_items")
    suspend fun deleteAll()

    @Query(
        "UPDATE downloaded_items SET status = :status, progress = :progress, " +
            "downloadedBytes = :downloadedBytes, totalBytes = :totalBytes " +
            "WHERE serverId = :serverId AND itemId = :itemId",
    )
    suspend fun updateProgress(
        serverId: String,
        itemId: String,
        status: String,
        progress: Double,
        downloadedBytes: Long,
        totalBytes: Long,
    )

    @Query(
        "UPDATE downloaded_items SET status = :status, errorMessage = :error " +
            "WHERE serverId = :serverId AND itemId = :itemId",
    )
    suspend fun updateStatus(
        serverId: String,
        itemId: String,
        status: String,
        error: String?,
    )

    @Query(
        "UPDATE downloaded_items SET localPositionTicks = :ticks, pendingProgressSync = 1 " +
            "WHERE serverId = :serverId AND itemId = :itemId",
    )
    suspend fun savePlaybackPosition(
        serverId: String,
        itemId: String,
        ticks: Long,
    )

    @Query("UPDATE downloaded_items SET chaptersJson = :chapters WHERE serverId = :serverId AND itemId = :itemId")
    suspend fun saveChapters(
        serverId: String,
        itemId: String,
        chapters: String,
    )

    @Query("UPDATE downloaded_items SET subtitlesJson = :subtitlesJson WHERE serverId = :serverId AND itemId = :itemId")
    suspend fun saveSubtitles(
        serverId: String,
        itemId: String,
        subtitlesJson: String?,
    )

    /** The user asked for it too: it is theirs from now on. */
    @Query("UPDATE downloaded_items SET queuedByKeepNext = 0 WHERE serverId = :serverId AND itemId = :itemId")
    suspend fun noteByHand(
        serverId: String,
        itemId: String,
    )

    /** Only when it is still at [ticks], which its server was told: a position saved meanwhile hasn't been. How many were. */
    @Query(
        "UPDATE downloaded_items SET pendingProgressSync = 0 " +
            "WHERE serverId = :serverId AND itemId = :itemId AND localPositionTicks = :ticks",
    )
    suspend fun clearSyncFlag(
        serverId: String,
        itemId: String,
        ticks: Long,
    ): Int
}

@Database(entities = [DownloadedItemEntity::class], version = DownloadDatabase.VERSION, exportSchema = false)
abstract class DownloadDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao

    companion object {
        /** The schema version. A bump needs a migration in [migrations]; a test checks every version has a path. */
        const val VERSION = 6

        const val NAME = "sashimi_downloads.db"

        /**
         * The app's download database. There is deliberately no destructive
         * fallback: a schema bump without a migration would drop every row, and
         * the orphan sweep in DownloadManager would then delete the user's
         * downloaded media from disk with them. Failing to open is recoverable
         * by shipping the migration; a wiped offline library is not.
         */
        fun open(
            context: Context,
            legacyServerId: () -> String,
            name: String = NAME,
        ): DownloadDatabase =
            Room
                .databaseBuilder(context, DownloadDatabase::class.java, name)
                .addMigrations(*migrations(legacyServerId).toTypedArray())
                .build()

        /** Every migration, oldest first; see [migration3To4] for [legacyServerId]. */
        fun migrations(legacyServerId: () -> String): List<Migration> =
            listOf(MIGRATION_1_2, MIGRATION_2_3, migration3To4(legacyServerId), MIGRATION_4_5, MIGRATION_5_6)

        /**
         * Adds [DownloadedItemEntity.subtitlesJson]. Version 1 never reached a
         * tagged release, but a database left at it must still open.
         */
        val MIGRATION_1_2: Migration =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE downloaded_items ADD COLUMN subtitlesJson TEXT")
                }
            }

        /**
         * Adds [DownloadedItemEntity.serverId]. A real migration, not a
         * destructive one: dropping the rows would let the orphan sweep in
         * DownloadManager delete the user's downloaded files along with them.
         */
        val MIGRATION_2_3: Migration =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE downloaded_items ADD COLUMN serverId TEXT")
                }
            }

        /** Adds [DownloadedItemEntity.chaptersJson]. */
        val MIGRATION_4_5: Migration =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE downloaded_items ADD COLUMN chaptersJson TEXT")
                }
            }

        /** Adds [DownloadedItemEntity.queuedByKeepNext]. */
        val MIGRATION_5_6: Migration =
            object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE downloaded_items ADD COLUMN queuedByKeepNext INTEGER")
                }
            }

        /**
         * Re-keys downloads by server + item id (#86); see
         * [DownloadSchema.migration3To4]. [legacyServerId] is read when the
         * migration runs, not when it is built: it names the server stamped on
         * rows that predate downloads carrying one.
         */
        fun migration3To4(legacyServerId: () -> String): Migration =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    DownloadSchema.migration3To4(legacyServerId()).forEach { statement ->
                        if (statement.args.isEmpty()) {
                            db.execSQL(statement.sql)
                        } else {
                            db.execSQL(statement.sql, statement.args.toTypedArray())
                        }
                    }
                }
            }
    }
}

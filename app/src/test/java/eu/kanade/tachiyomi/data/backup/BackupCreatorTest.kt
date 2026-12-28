package eu.kanade.tachiyomi.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.toBackupReadingStat
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.SourceManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import okio.buffer
import okio.gzip
import okio.source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStat
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.storage.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class BackupCreatorTest {

    private val context = mockk<Context>(relaxed = true)
    private val uri = mockk<Uri>()
    private val appDatabase = mockk<AppDatabase>()
    private val categoryRepository = mockk<CategoryRepository>(relaxed = true)
    private val chapterRepository = mockk<ChapterRepository>(relaxed = true)
    private val historyRepository = mockk<HistoryRepository>(relaxed = true)
    private val mangaRepository = mockk<MangaRepository>(relaxed = true)
    private val mergeMangaRepository = mockk<MergeMangaRepository>(relaxed = true)
    private val readingHistoryStatRepository = mockk<ReadingHistoryStatRepository>(relaxed = true)
    private val trackRepository = mockk<TrackRepository>(relaxed = true)
    private val sourceManager = mockk<SourceManager>(relaxed = true)
    private val trackManager = mockk<TrackManager>(relaxed = true)
    private val storageManager = mockk<StorageManager>(relaxed = true)

    private lateinit var outputStream: ByteArrayOutputStream

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(appDatabase)
        Injekt.addSingleton(categoryRepository)
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(historyRepository)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(readingHistoryStatRepository)
        Injekt.addSingleton(trackRepository)
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(storageManager)

        mockkStatic("androidx.room.RoomDatabaseKt")
        val transaction = slot<suspend () -> Unit>()
        coEvery { appDatabase.withTransaction(capture(transaction)) } coAnswers
            {
                transaction.captured.invoke()
            }

        outputStream = ByteArrayOutputStream()
        val uniFile =
            mockk<UniFile>(relaxed = true) {
                every { isFile } returns true
                every { this@mockk.uri } returns this@BackupCreatorTest.uri
                every { openOutputStream() } returns outputStream
            }
        mockkStatic(UniFile::class)
        every { UniFile.fromUri(context, uri) } returns uniFile

        mockkConstructor(BackupFileValidator::class)
        every { anyConstructed<BackupFileValidator>().validate(context, uri) } returns
            BackupFileValidator.Results(emptyList(), false)

        val favManga =
            Manga.create("/title/fav-1", "Fav Manga", 1L).apply {
                id = 1L
                favorite = true
            }
        coEvery { mangaRepository.getFavoriteMangaList() } returns listOf(favManga)
        coEvery { categoryRepository.getCategories() } returns emptyList()
    }

    @After
    fun tearDown() {
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given BACKUP_HISTORY flag set when createBackup then exports all reading stats`() =
        runTest {
            // Given
            val orphanStat =
                ReadingHistoryStat(
                    id = 99L,
                    mangaUrl = "/title/orphan",
                    mangaId = null,
                    mangaTitle = "Orphan",
                    chapterUrl = "/chapter/orphan-1",
                    chapterId = null,
                    chapterNumber = 1f,
                    chapterName = "Ch. 1",
                    scanlator = null,
                    readDate = "2026-12-27",
                    firstReadAt = 1_000L,
                    lastReadAt = 2_000L,
                    timeRead = 500L,
                    completed = true,
                    hiddenFromFeed = false,
                )
            coEvery { readingHistoryStatRepository.getAllStats() } returns listOf(orphanStat)

            // When
            BackupCreator(context)
                .createBackup(uri, flags = BackupConst.BACKUP_HISTORY, isAutoBackup = false)

            // Then
            val decoded = decodeWrittenBackup()
            assertEquals(listOf(orphanStat.toBackupReadingStat()), decoded.backupReadingStats)
            coVerify(exactly = 1) { readingHistoryStatRepository.getAllStats() }
        }

    @Test
    fun `given BACKUP_HISTORY flag unset when createBackup then omits reading stats`() = runTest {
        // When
        BackupCreator(context)
            .createBackup(uri, flags = BackupConst.BACKUP_CHAPTER, isAutoBackup = false)

        // Then
        val decoded = decodeWrittenBackup()
        assertTrue(decoded.backupReadingStats.isEmpty())
        coVerify(exactly = 0) { readingHistoryStatRepository.getAllStats() }
    }

    private fun decodeWrittenBackup(): Backup {
        val raw =
            ByteArrayInputStream(outputStream.toByteArray()).source().gzip().buffer().use {
                it.readByteArray()
            }
        return ProtoBuf.decodeFromByteArray(Backup.serializer(), raw)
    }
}

package dev.sagor.mika

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import dev.sagor.mika.cache.CacheStorage
import dev.sagor.mika.data.radio.RadioBrowserApi
import dev.sagor.mika.model.RadioStation
import dev.sagor.mika.ui.viewmodel.RadioViewModel
import dev.sagor.mika.util.AppStorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RadioConcurrencyAndCacheMigrationRobolectricTest {

    @Test
    fun radioViewModel_rapidFavoriteTaps_trackLatestResolvingStationAndCancelOnDirectPlay() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = RadioViewModel(app)
        assertNull(vm.resolvingStationUuid.value)

        val favA = RadioStation(
            stationUuid = "fav-a",
            name = "Station A",
            streamUrl = "https://stream.example.com/a.mp3"
        )
        val favB = RadioStation(
            stationUuid = "fav-b",
            name = "Station B",
            streamUrl = "https://stream.example.com/b.mp3"
        )
        val browseStation = RadioStation(
            stationUuid = "browse-c",
            name = "Station C",
            streamUrl = "https://stream.example.com/c.mp3"
        )

        vm.refreshAndPlayFavorite(favA)
        assertEquals("fav-a", vm.resolvingStationUuid.value)

        vm.refreshAndPlayFavorite(favB)
        assertEquals("fav-b", vm.resolvingStationUuid.value)

        // Playing a direct Browse/Search station cancels the pending favorite resolve and clears resolving state
        vm.playStation(browseStation, listOf(browseStation))
        assertNull(vm.resolvingStationUuid.value)
    }

    @Test
    fun radioBrowserApi_resolveStationClickUrl_cancellationStopsRetryLoop() = runBlocking {
        val hostHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/json/url/") { exchange ->
            hostHits.incrementAndGet()
            try {
                Thread.sleep(600L)
            } catch (_: InterruptedException) {
                exchange.close()
                return@createContext
            }
            val body = """{"ok":true,"url":"https://stream.example.com/live.mp3"}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val api = RadioBrowserApi(hosts = listOf(baseUrl, baseUrl))
            val deferred = async(Dispatchers.IO) {
                api.resolveStationClickUrl("slow-uuid")
            }
            delay(80L)
            deferred.cancel()
            var cancelled = false
            try {
                deferred.await()
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
            assertTrue(hostHits.get() <= 1)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cacheStorage_migrateFallbackToAppRoot_movesAllSubfoldersWithoutOverwritingOrDuplicating() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fallbackBase = Files.createTempDirectory("mika_fallback_test").toFile()
        val appRoot = Files.createTempDirectory("mika_root_test").toFile()
        try {
            // Seed all 4 fallback folders with files (+ nested dir + existing collision)
            val fallbackBackup = File(fallbackBase, "backup").apply { mkdirs() }
            val fallbackLyrics = File(fallbackBase, "custom_lyrics").apply { mkdirs() }
            val fallbackBackgrounds = File(fallbackBase, "backgrounds").apply { mkdirs() }
            val fallbackArtworks = File(fallbackBase, "artworks").apply { mkdirs() }

            File(fallbackBackup, "snap_1.zip").writeText("backup-zip-content")
            File(fallbackLyrics, "101.lrc").writeText("[00:01.00] lyric line")
            File(fallbackBackgrounds, "player_bg_custom_1.jpg").writeText("bg-image-bytes")
            val nestedArtworkDir = File(fallbackArtworks, "album").apply { mkdirs() }
            File(nestedArtworkDir, "cover_1.jpg").writeText("artwork-bytes")

            // Collision: destination already has non-empty file -> must NOT be overwritten, fallback duplicate deleted
            val rootBackups = File(appRoot, AppStorageManager.SUBFOLDER_BACKUPS).apply { mkdirs() }
            File(rootBackups, "existing.zip").writeText("keep-existing-content")
            File(fallbackBackup, "existing.zip").writeText("old-fallback-duplicate")

            // No-op when rootDir is null (permission not granted)
            val noopResult = CacheStorage.migrateFallbackToAppRootIfGrantedSync(
                context = context,
                fallbackBaseDir = fallbackBase,
                rootDir = null
            )
            assertEquals(0, noopResult.migratedCount)
            assertTrue(File(fallbackBackup, "snap_1.zip").exists())

            // Run migration when granted
            val result = CacheStorage.migrateFallbackToAppRootIfGrantedSync(
                context = context,
                fallbackBaseDir = fallbackBase,
                rootDir = appRoot
            )
            assertEquals(4, result.migratedCount)
            assertEquals(1, result.removedDuplicates)

            // Verify all migrated files exist in Mika Player/<Subfolder>
            assertEquals(
                "backup-zip-content",
                File(appRoot, "${AppStorageManager.SUBFOLDER_BACKUPS}/snap_1.zip").readText()
            )
            assertEquals(
                "[00:01.00] lyric line",
                File(appRoot, "${AppStorageManager.SUBFOLDER_LYRICS}/101.lrc").readText()
            )
            assertEquals(
                "bg-image-bytes",
                File(appRoot, "${AppStorageManager.SUBFOLDER_BACKGROUNDS}/player_bg_custom_1.jpg").readText()
            )
            assertEquals(
                "artwork-bytes",
                File(appRoot, "${AppStorageManager.SUBFOLDER_ARTWORKS}/album/cover_1.jpg").readText()
            )

            // Existing destination file was preserved
            assertEquals(
                "keep-existing-content",
                File(rootBackups, "existing.zip").readText()
            )

            // Nothing remains duplicated or left behind in old fallback directories
            assertFalse(fallbackBackup.exists())
            assertFalse(fallbackLyrics.exists())
            assertFalse(fallbackBackgrounds.exists())
            assertFalse(fallbackArtworks.exists())
        } finally {
            fallbackBase.deleteRecursively()
            appRoot.deleteRecursively()
        }
    }

    @Test
    fun videoScanner_sourceNoLongerCallsExternalFilesDirMovies() {
        val scannerFile = File("src/main/java/dev/sagor/mika/media/VideoScanner.kt")
        assertTrue(scannerFile.isFile)
        val content = scannerFile.readText()
        assertFalse(
            "VideoScanner must not call getExternalFilesDir(Environment.DIRECTORY_MOVIES)",
            content.contains("getExternalFilesDir(Environment.DIRECTORY_MOVIES)")
        )
        assertTrue(
            "VideoScanner should keep scanning public Movies directory",
            content.contains("getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)")
        )
        assertEquals("Movies", Environment.DIRECTORY_MOVIES)
    }
}

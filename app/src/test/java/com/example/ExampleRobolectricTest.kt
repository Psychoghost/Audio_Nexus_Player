package com.example

import android.content.Context
import android.media.AudioFormat
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.audio.AudioNexusAudioEngine
import com.example.audio.AudioTrackOutputHelper
import com.example.audio.PcmResampler
import com.example.data.StationRepository
import com.example.model.AudioNexusLibrary
import com.example.model.AudioTrackItem
import com.example.model.deduplicated
import com.example.model.isDuplicateOf
import com.example.model.EqualizerState
import com.example.model.MusicOrganizationMode
import com.example.model.SkinRegistry
import com.example.ui.screens.EqualizerScreen
import com.example.util.AudioFileInspector
import com.example.util.DacCapabilityInfo
import com.example.util.DacCapabilityInspector
import com.example.util.DacDeviceReport
import com.example.util.MusicFolderScanner
import com.example.util.NativeBitDepthMode
import com.example.util.SampleRateMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `read string from context matches app name Audio Nexus`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Audio Nexus", appName)
    }

    @Test
    fun `default stock tracks are removed from player library`() {
        // User requested that any audio files that come stock in the player be removed
        val tracks = AudioNexusLibrary.defaultTracks
        assertTrue("Stock demo audio tracks must be removed", tracks.isEmpty())
    }

    @Test
    fun `curated radio stations contains only NewCity Radio`() {
        val streams = AudioNexusLibrary.curatedStreams
        assertEquals("Curated radio stations must only contain NewCity Radio", 1, streams.size)
        val newCityRadio = streams[0]
        assertEquals("NewCity Radio", newCityRadio.title)
        assertEquals("https://s3.free-shoutcast.com/stream/18246", newCityRadio.uri)
        assertEquals("SHOUTCAST v2", newCityRadio.format)
    }

    @Test
    fun `playlist parser parses m3u with tvg-logo artwork`() {
        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://example.com/artwork.png",Future Synthwave 24/7
            https://stream.example.com/synthwave.mp3
        """.trimIndent()

        val parsed = com.example.util.PlaylistFileParser.parseContent(sampleM3u, "synthwave.m3u")
        assertEquals(1, parsed.tracks.size)
        val track = parsed.tracks[0]
        assertEquals("Future Synthwave 24/7", track.title)
        assertEquals("https://stream.example.com/synthwave.mp3", track.uri)
        assertEquals("https://example.com/artwork.png", track.artworkUri)
        assertTrue(track.isStream)
    }

    @Test
    fun `playlist parser parses pls playlist`() {
        val samplePls = """
            [playlist]
            NumberOfEntries=1
            File1=https://live.stream.org/audio.aac
            Title1=Deep Space Ambient
            Length1=-1
            Version=2
        """.trimIndent()

        val parsed = com.example.util.PlaylistFileParser.parseContent(samplePls, "ambient.pls")
        assertEquals(1, parsed.tracks.size)
        val track = parsed.tracks[0]
        assertEquals("Deep Space Ambient", track.title)
        assertEquals("https://live.stream.org/audio.aac", track.uri)
        assertTrue(track.isStream)
    }

    @Test
    fun `station repository persists custom shoutcast stations and playlist`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        val testStation = AudioTrackItem(
            id = "test_custom_stream_101",
            title = "Chillout Cyber Lounge",
            artist = "Retro FM",
            album = "Live Webcast",
            uri = "https://stream.example.com/chillout",
            isStream = true,
            format = "SHOUTCAST",
            streamGenre = "Chillout",
            folderName = "Internet Radio Streams"
        )

        repo.saveStation(testStation)
        val saved = repo.getSavedStations()
        assertTrue("Must contain saved test station", saved.any { it.uri == testStation.uri })

        // Test playlist persistence
        val testPlaylist = listOf(testStation)
        repo.savePlaylist(testPlaylist)
        val loadedPlaylist = repo.getSavedPlaylist()
        assertEquals(1, loadedPlaylist.size)
        assertEquals(testStation.title, loadedPlaylist[0].title)

        // Clean up
        repo.removeStation(testStation.id)
    }

    @Test
    fun `organizeTracks groups correctly by song artist album and format`() {
        val sampleTracks = listOf(
            AudioTrackItem(
                id = "track_1",
                title = "Alpha Resonance",
                artist = "Nexus Sound Labs",
                album = "Hi-Res Audio Reference Vol. 1",
                uri = "content://audio/1",
                format = "FLAC",
                sampleRate = "96 kHz",
                bitDepth = "24-bit",
                folderName = "Studio Masters",
                trackNumber = 1
            ),
            AudioTrackItem(
                id = "track_2",
                title = "Beta Horizon",
                artist = "Vector Wave",
                album = "Cyber Sessions",
                uri = "content://audio/2",
                format = "WAV",
                sampleRate = "192 kHz",
                bitDepth = "32-bit float",
                folderName = "Cyberpunk",
                trackNumber = 2
            )
        )

        // Test By Artist
        val byArtist = MusicFolderScanner.organizeTracks(sampleTracks, MusicOrganizationMode.BY_ARTIST)
        assertTrue("Must group by artist", byArtist.containsKey("Nexus Sound Labs"))
        assertTrue("Artist group must contain tracks", byArtist["Nexus Sound Labs"]!!.isNotEmpty())

        // Test By Album
        val byAlbum = MusicFolderScanner.organizeTracks(sampleTracks, MusicOrganizationMode.BY_ALBUM)
        assertTrue("Must group by album", byAlbum.keys.any { it.contains("Hi-Res Audio Reference Vol. 1") })

        // Test By Format
        val byFormat = MusicFolderScanner.organizeTracks(sampleTracks, MusicOrganizationMode.BY_GENRE_FORMAT)
        assertTrue("Must group by format", byFormat.keys.any { it.startsWith("FLAC") })

        // Test By Folder
        val byFolder = MusicFolderScanner.organizeTracks(sampleTracks, MusicOrganizationMode.BY_FOLDER)
        assertTrue("Must group by folder", byFolder.keys.any { it.contains("Studio Masters") })
    }

    @Test
    fun `equalizer presets contain 10 bands with valid range`() {
        assertEquals(10, EqualizerState.FREQUENCY_LABELS.size)
        assertEquals(10, EqualizerState.CENTER_FREQUENCIES_HZ.size)

        EqualizerState.PRESETS.forEach { (presetName, bands) ->
            assertEquals("Preset $presetName must have 10 bands", 10, bands.size)
            bands.forEach { gain ->
                assertTrue("Gain $gain must be within -12dB to +12dB", gain in -12.0f..12.0f)
            }
        }
    }

    @Test
    fun `audio nexus skin registry contains all retro skins`() {
        val skins = SkinRegistry.allSkins
        assertTrue(skins.size >= 6)
        val classic = skins.find { it.id == "audio_nexus_classic" }
        assertNotNull(classic)
        assertEquals("Classic", classic?.name)
    }

    @Test
    fun `webamp skin museum catalog is populated`() {
        val catalog = SkinRegistry.downloadableCatalog
        assertTrue("Downloadable catalog must not be empty", catalog.isNotEmpty())
        val matrix = catalog.find { it.id == "matrix_code" }
        assertNotNull(matrix)
        assertEquals("Matrix Digital Rain", matrix?.name)
    }

    @Test
    fun `album art helper generates high quality retro artwork bitmap`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bitmap = com.example.util.AlbumArtHelper.getAlbumArtBitmap(context, null, 140)
        assertNotNull("Artwork bitmap must not be null", bitmap)
        assertEquals(140, bitmap.width)
        assertEquals(140, bitmap.height)
    }

    @Test
    fun `album art helper generates radio station artwork instantly without blocking`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val stream = AudioTrackItem(
            id = "test_sc2_stream",
            title = "Chillout Cyber Lounge",
            artist = "Retro FM",
            album = "Live Webcast",
            uri = "https://stream.example.com/chillout",
            isStream = true,
            format = "SHOUTCAST v2",
            streamGenre = "Chillout",
            folderName = "Internet Radio Streams"
        )
        val bitmap = com.example.util.AlbumArtHelper.getAlbumArtBitmap(context, stream, 160)
        assertNotNull("Radio station artwork must not be null", bitmap)
        assertEquals(160, bitmap.width)
        assertEquals(160, bitmap.height)
    }

    @Test
    fun `album art helper shares instant fallback bitmaps across tracks of same format`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val trackA = AudioTrackItem(
            id = "local_flac_a",
            title = "Track A",
            artist = "Artist A",
            uri = "/nonexistent/a.flac",
            format = "FLAC"
        )
        val trackB = AudioTrackItem(
            id = "local_flac_b",
            title = "Track B",
            artist = "Artist B",
            uri = "/nonexistent/b.flac",
            format = "FLAC"
        )
        val placeholderA = com.example.util.AlbumArtHelper.getInstantPlaceholderBitmap(context, trackA, 96)
        val placeholderB = com.example.util.AlbumArtHelper.getInstantPlaceholderBitmap(context, trackB, 96)
        assertTrue("Fallback bitmaps of the same format should be shared to prevent cache thrashing", placeholderA === placeholderB)

        // Calling getAlbumArtBitmap on a track without embedded art marks it resolved in negative cache
        com.example.util.AlbumArtHelper.getAlbumArtBitmap(context, trackA, 96)
        assertTrue("Track without embedded art should be marked resolved", com.example.util.AlbumArtHelper.isArtworkResolved(trackA, 96))
    }

    @Test
    fun `skin and theme settings persist across launches`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        repo.saveSkinId("cyberpunk_neon")
        assertEquals("cyberpunk_neon", repo.getSavedSkinId())

        repo.saveSkinScale(1.5f)
        assertEquals(1.5f, repo.getSavedSkinScale(), 0.001f)

        repo.saveVisualizerType("OSCILLOSCOPE")
        assertEquals("OSCILLOSCOPE", repo.getSavedVisualizerType())

        // Revert to classic for test cleanliness
        repo.saveSkinId("audio_nexus_classic")
        repo.saveSkinScale(1.0f)
    }

    @Test
    fun `equalizer state defaults to off and persists when turned on and off`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        assertFalse("EqualizerState must default to disabled", EqualizerState().isEnabled)
        assertFalse("Fresh StationRepository must default EQ to disabled", repo.getSavedEqualizerState().isEnabled)

        val offState = EqualizerState(
            isEnabled = false,
            preampDb = -2.5f,
            activePreset = "Rock"
        )
        repo.saveEqualizerState(offState)

        val restored = repo.getSavedEqualizerState()
        assertEquals("Equalizer must remain disabled when turned off", false, restored.isEnabled)
        assertEquals(-2.5f, restored.preampDb, 0.001f)
        assertEquals("Rock", restored.activePreset)
    }

    @Test
    fun `shoutcast v2 helper resolves base endpoint`() = kotlinx.coroutines.test.runTest {
        val resolved = com.example.util.ShoutcastV2Helper.resolveDirectStreamUrl("http://stream.example.com:8000")
        assertEquals("http://stream.example.com:8000/stream/1/", resolved)
    }

    @Test
    fun `audio nexus widget provider updates without crash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testTrack = AudioTrackItem(
            id = "test_widget_track",
            title = "Starlight Lossless",
            artist = "Nexus Studio",
            uri = "content://audio/1",
            format = "FLAC"
        )
        com.example.widget.AudioNexusWidgetProvider.updateAllWidgets(context, testTrack, isPlaying = true, positionMs = 45000L)
        assertEquals("Starlight Lossless", com.example.widget.AudioNexusWidgetProvider.lastTrack?.title)
        assertTrue(com.example.widget.AudioNexusWidgetProvider.lastIsPlaying)
    }

    @Test
    fun `playback service channel is configured`() {
        assertEquals("audionexus_playback_channel_v3", com.example.service.AudioNexusPlaybackService.CHANNEL_ID)
    }

    @Test
    fun `user custom playlists start empty by default`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)
        // Clear any previous playlists to test default state
        repo.saveUserPlaylists(emptyList())
        val playlists = repo.getUserPlaylists()
        assertTrue("User playlists must start completely empty by default", playlists.isEmpty())
    }

    @Test
    fun `user can create, populate, and delete custom playlists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        // 1. Create a new playlist
        val created = repo.createUserPlaylist("Synthwave Nights")
        assertEquals("Synthwave Nights", created.name)
        assertTrue(created.tracks.isEmpty())

        // Verify retrieval
        var allPlaylists = repo.getUserPlaylists()
        assertEquals(1, allPlaylists.size)
        assertEquals("Synthwave Nights", allPlaylists[0].name)

        // 2. Add tracks to playlist
        val track1 = AudioTrackItem(
            id = "synth_track_1",
            title = "Midnight Drive",
            artist = "Timecop",
            uri = "content://audio/101",
            format = "FLAC"
        )
        repo.addTracksToPlaylist(created.id, listOf(track1))

        allPlaylists = repo.getUserPlaylists()
        assertEquals(1, allPlaylists[0].tracks.size)
        assertEquals("Midnight Drive", allPlaylists[0].tracks[0].title)

        // 3. Remove track
        repo.removeTrackFromPlaylist(created.id, 0)
        allPlaylists = repo.getUserPlaylists()
        assertTrue(allPlaylists[0].tracks.isEmpty())

        // 4. Delete playlist
        repo.deleteUserPlaylist(created.id)
        allPlaylists = repo.getUserPlaylists()
        assertTrue(allPlaylists.isEmpty())
    }

    @Test
    fun `audio nexus tabs include both MUSIC and PLAYLIST`() {
        val tabs = com.example.viewmodel.AudioNexusTab.values().map { it.name }
        assertTrue("Tabs must contain MUSIC", tabs.contains("MUSIC"))
        assertTrue("Tabs must contain PLAYLIST", tabs.contains("PLAYLIST"))
    }

    @Test
    fun `wallpaper color extractor extracts dynamic palette and preserves black LCD`() {
        val bitmap = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(30, 15, 60))

        val theme = com.example.util.WallpaperColorExtractor.extractSkinThemeFromBitmap(bitmap, "Cyber Sunset")
        assertEquals("Cyber Sunset", theme.name)
        assertEquals(androidx.compose.ui.graphics.Color.Black, theme.lcdBg)
        assertNotNull(theme.accentColor)
        assertNotNull(theme.windowBg)
    }

    @Test
    fun `custom color presets can be saved, named, retrieved, and deleted in StationRepository`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        val preset = com.example.model.SkinRegistry.AudioNexusClassic.copy(
            id = "test_preset_cyber",
            name = "My Neon Cyber Theme",
            description = "Custom user preset"
        )

        repo.saveCustomTheme(preset)
        val savedList = repo.getCustomThemes()
        assertTrue(savedList.any { it.id == "test_preset_cyber" && it.name == "My Neon Cyber Theme" })

        repo.deleteCustomTheme("test_preset_cyber")
        val afterDelete = repo.getCustomThemes()
        assertTrue(afterDelete.none { it.id == "test_preset_cyber" })
    }

    @Test
    fun `audio nexus tabs include BLUETOOTH next to COLORS`() {
        val tabs = com.example.viewmodel.AudioNexusTab.values().map { it.name }
        assertTrue("Tabs must contain BLUETOOTH", tabs.contains("BLUETOOTH"))
        assertTrue("Tabs must contain COLORS", tabs.contains("COLORS"))
    }

    @Test
    fun `bluetooth audio codecs list contains all 9 requested codecs`() {
        val codecs = com.example.util.AudioCodec.values().map { it.displayName }
        assertTrue("Must support SBC", codecs.contains("SBC"))
        assertTrue("Must support AAC", codecs.contains("AAC"))
        assertTrue("Must support aptX", codecs.contains("aptX"))
        assertTrue("Must support aptX HD", codecs.contains("aptX HD"))
        assertTrue("Must support aptX Adaptive", codecs.contains("aptX Adaptive"))
        assertTrue("Must support aptX Lossless", codecs.contains("aptX Lossless"))
        assertTrue("Must support LDAC", codecs.contains("LDAC"))
        assertTrue("Must support LHDC", codecs.contains("LHDC"))
        assertTrue("Must support LC3", codecs.contains("LC3"))
        assertEquals(9, com.example.util.AudioCodec.values().size)
    }

    @Test
    fun `bluetooth codec helper applies headphone preset and disables unsupported codecs`() {
        val sonyPreset = com.example.util.BluetoothCodecHelper.PRESET_PROFILES.first { it.label.contains("Sony") }
        com.example.util.BluetoothCodecHelper.applyPresetProfile(sonyPreset)
        val state = com.example.util.BluetoothCodecHelper.deviceState.value

        assertTrue("Connected must be true", state.isConnected)
        assertEquals(com.example.util.AudioCodec.LDAC, state.activeCodec)
        assertTrue("LDAC must be supported", state.supportedCodecs.contains(com.example.util.AudioCodec.LDAC))
        assertTrue("AAC must be supported", state.supportedCodecs.contains(com.example.util.AudioCodec.AAC))
        assertTrue("SBC must be supported", state.supportedCodecs.contains(com.example.util.AudioCodec.SBC))
        assertFalse("aptX HD should be unsupported on Sony XM5", state.supportedCodecs.contains(com.example.util.AudioCodec.APTX_HD))
    }

    @Test
    fun `bluetooth codec helper selectActiveCodec updates active codec and triggers renegotiation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sonyPreset = com.example.util.BluetoothCodecHelper.PRESET_PROFILES.first { it.label.contains("Sony") }
        com.example.util.BluetoothCodecHelper.applyPresetProfile(sonyPreset)

        com.example.util.BluetoothCodecHelper.selectActiveCodec(com.example.util.AudioCodec.AAC, context)
        val state = com.example.util.BluetoothCodecHelper.deviceState.value
        assertEquals(com.example.util.AudioCodec.AAC, state.activeCodec)
        assertEquals("256–320 kbps", state.bitrateInfo)
    }

    @Test
    fun `bluetooth battery reporting pulls battery percentage from operating system broadcasts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.util.BluetoothCodecHelper.init(context)

        val batteryIntent = android.content.Intent("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED").apply {
            putExtra("android.bluetooth.device.extra.BATTERY_LEVEL", 78)
        }
        context.sendBroadcast(batteryIntent)

        val preset = com.example.util.BluetoothCodecHelper.PRESET_PROFILES.first()
        com.example.util.BluetoothCodecHelper.applyPresetProfile(preset)
        val state = com.example.util.BluetoothCodecHelper.deviceState.value
        assertNotNull(state.batteryPercent)
        assertTrue(state.batteryPercent!! in 0..100)
    }

    @Test
    fun `disabling bluetooth broadcast immediately updates state to disabled and disconnected`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.util.BluetoothCodecHelper.init(context)

        // Simulate preset active first
        val preset = com.example.util.BluetoothCodecHelper.PRESET_PROFILES.first()
        com.example.util.BluetoothCodecHelper.applyPresetProfile(preset)
        assertTrue(com.example.util.BluetoothCodecHelper.deviceState.value.isConnected)

        // Broadcast Bluetooth turned off
        val offIntent = android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            putExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, android.bluetooth.BluetoothAdapter.STATE_OFF)
        }
        com.example.util.BluetoothCodecHelper.handleBroadcast(context, offIntent)

        val state = com.example.util.BluetoothCodecHelper.deviceState.value
        assertFalse("Device must not be connected when Bluetooth is disabled", state.isConnected)
        assertFalse("Bluetooth must be disabled", state.isBluetoothEnabled)
        assertEquals("Bluetooth is Disabled", state.deviceName)
    }

    @Test
    fun `duplicate detection prevents identical tracks, encoded URIs, and matching title artist entries`() {
        val trackA = AudioTrackItem(
            id = "track_101",
            title = "Midnight Odyssey.flac",
            artist = "Timecop",
            uri = "content://media/external/audio/media/101",
            durationMs = 240000L
        )

        // Same URI, different ID
        val trackWithSameUri = AudioTrackItem(
            id = "track_999",
            title = "Other Name",
            artist = "Other Artist",
            uri = "content://media/external/audio/media/101"
        )
        assertTrue("Tracks with identical URI must be duplicates", trackA.isDuplicateOf(trackWithSameUri))

        // Same Title and Artist without file extension
        val trackNormalized = AudioTrackItem(
            id = "track_202",
            title = "Midnight Odyssey",
            artist = "timecop",
            uri = "file:///storage/emulated/0/Music/Midnight%20Odyssey.flac",
            durationMs = 241000L // within 4-second tolerance
        )
        assertTrue("Normalized Title+Artist with extension stripped must be duplicate", trackA.isDuplicateOf(trackNormalized))

        // Decoded URI matching
        val trackEncoded1 = AudioTrackItem(
            id = "id_1",
            title = "Song A",
            artist = "Artist A",
            uri = "file:///storage/emulated/0/Music/Song%20A.mp3"
        )
        val trackEncoded2 = AudioTrackItem(
            id = "id_2",
            title = "Song A",
            artist = "Artist A",
            uri = "file:///storage/emulated/0/Music/Song A.mp3"
        )
        assertTrue("Decoded URIs matching must be identified as duplicate", trackEncoded1.isDuplicateOf(trackEncoded2))

        // List deduplication
        val listWithDuplicates = listOf(trackA, trackNormalized, trackWithSameUri)
        val deduplicated = listWithDuplicates.deduplicated()
        assertEquals("Duplicate entries must be collapsed into one", 1, deduplicated.size)
    }

    @Test
    fun `user custom playlist creation prevents duplicate playlist names`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        // Clear existing
        repo.saveUserPlaylists(emptyList())

        val p1 = repo.createUserPlaylist("Favorites")
        val p2 = repo.createUserPlaylist("favorites") // Case insensitive check
        val p3 = repo.createUserPlaylist("  Favorites  ") // Trimmed check

        val all = repo.getUserPlaylists()
        assertEquals("Must not allow duplicate playlist names", 1, all.size)
        assertEquals(p1.id, p2.id)
        assertEquals(p1.id, p3.id)

        // Clean up
        repo.deleteUserPlaylist(p1.id)
    }

    @Test
    fun `auto sync music settings persist in station repository`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        assertTrue("Auto sync must be enabled by default", repo.isAutoSyncMusicEnabled())

        repo.setAutoSyncMusicEnabled(false)
        assertFalse(repo.isAutoSyncMusicEnabled())

        repo.setAutoSyncMusicEnabled(true)
        assertTrue(repo.isAutoSyncMusicEnabled())

        val testTimestamp = 1731234567L
        repo.setLastMediaScanTimestamp(testTimestamp)
        assertEquals(testTimestamp, repo.getLastMediaScanTimestamp())
    }

    @Test
    fun `radio streams are never considered duplicates of local audio tracks`() {
        val stream = AudioTrackItem(
            id = "stream_newcity_radio",
            title = "NewCity Radio",
            artist = "NewCity Radio Live",
            uri = "https://s3.free-shoutcast.com/stream/18246",
            isStream = true,
            durationMs = 0L
        )

        val localSong = AudioTrackItem(
            id = "media_101",
            title = "NewCity Radio", // Same title
            artist = "NewCity Radio Live", // Same artist
            uri = "content://media/external/audio/media/101",
            isStream = false,
            durationMs = 180000L
        )

        assertFalse("Stream and local song must never be duplicates", stream.isDuplicateOf(localSong))
        assertFalse("Local song and stream must never be duplicates", localSong.isDuplicateOf(stream))

        val mixed = listOf(localSong, stream)
        val deduplicated = mixed.deduplicated()
        assertEquals("Both local song and stream must be preserved in deduplicated list", 2, deduplicated.size)
    }

    @Test
    fun `playing radio stream adds and plays the exact radio station`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioNexusAudioEngine.getInstance(context)

        val localSong1 = AudioTrackItem(
            id = "song_1",
            title = "Midnight Odyssey",
            artist = "Timecop",
            uri = "content://media/external/audio/media/1",
            isStream = false,
            durationMs = 200000L
        )
        val localSong2 = AudioTrackItem(
            id = "song_2",
            title = "Synthetic Love",
            artist = "Timecop",
            uri = "content://media/external/audio/media/2",
            isStream = false,
            durationMs = 210000L
        )
        engine.setPlaylist(listOf(localSong1, localSong2), startIndex = 0, playImmediately = false)

        val stream = AudioTrackItem(
            id = "stream_newcity",
            title = "NewCity Radio",
            artist = "NewCity Radio Live",
            uri = "https://s3.free-shoutcast.com/stream/18246",
            isStream = true
        )

        engine.playStream(stream)

        assertEquals("Current track must be the exact radio stream", stream.uri, engine.currentTrack?.uri)
        assertTrue("Current track must be flagged as a stream", engine.currentTrack?.isStream == true)
        assertEquals("Current track title must match stream title", "NewCity Radio", engine.currentTrack?.title)
    }

    @Test
    fun `deduplicated preserves distinct songs with percent-encoded SAF URIs and cross-folder filenames`() {
        val safTrack1 = AudioTrackItem(
            id = "saf_1",
            title = "Track 1 (Remix)",
            artist = "Local Artist",
            album = "Vault A",
            uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FTrack%201%20%28Remix%29.flac",
            folderName = "Music",
            durationMs = 0L
        )
        val safTrack2 = AudioTrackItem(
            id = "saf_2",
            title = "Track 2 (Remix)",
            artist = "Local Artist",
            album = "Vault A",
            uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2FTrack%202%20%28Remix%29.flac",
            folderName = "Music",
            durationMs = 0L
        )
        val crossFolder1 = AudioTrackItem(
            id = "cf_1",
            title = "Intro",
            artist = "Artist One",
            album = "Album Alpha",
            uri = "content://audio/album1/01.flac",
            folderName = "Album Alpha",
            durationMs = 120000L
        )
        val crossFolder2 = AudioTrackItem(
            id = "cf_2",
            title = "Outro",
            artist = "Artist Two",
            album = "Album Beta",
            uri = "content://audio/album2/01.flac",
            folderName = "Album Beta",
            durationMs = 150000L
        )
        val zeroDurA = AudioTrackItem(
            id = "zd_1",
            title = "Session Take",
            artist = "Studio",
            album = "Vol 1",
            uri = "content://audio/vol1/take.wav",
            folderName = "Vol 1",
            durationMs = 0L
        )
        val zeroDurB = AudioTrackItem(
            id = "zd_2",
            title = "Session Take",
            artist = "Studio",
            album = "Vol 2",
            uri = "content://audio/vol2/take.wav",
            folderName = "Vol 2",
            durationMs = 0L
        )

        val result = listOf(safTrack1, safTrack2, crossFolder1, crossFolder2, zeroDurA, zeroDurB).deduplicated()
        assertEquals("All 6 distinct tracks must survive deduplication", 6, result.size)
        assertFalse(safTrack1.isDuplicateOf(safTrack2))
        assertFalse(crossFolder1.isDuplicateOf(crossFolder2))
        assertFalse(zeroDurA.isDuplicateOf(zeroDurB))
    }

    @Test
    fun `station repository saves and restores more than 1000 tracks without truncation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        val largePlaylist = (1..1200).map { i ->
            AudioTrackItem(
                id = "large_track_$i",
                title = "Song Number $i",
                artist = "Artist ${(i % 50) + 1}",
                album = "Album ${(i % 20) + 1}",
                uri = "content://media/external/audio/media/$i",
                durationMs = 180000L + i,
                folderName = "Music",
                trackNumber = i
            )
        }

        repo.savePlaylist(largePlaylist)
        val restored = repo.getSavedPlaylist()
        assertEquals("Full 1200-track playlist must persist without 1000-track cap", 1200, restored.size)
        assertEquals("Song Number 1200", restored.last().title)

        // Clean up saved playlist
        repo.savePlaylist(emptyList())
    }

    @Test
    fun `organizeIndexedTracks preserves every track and original index even on colliding IDs`() {
        val tracks = listOf(
            0 to AudioTrackItem(
                id = "shared_id",
                title = "Zeta Wave",
                artist = "Synth",
                album = "Alpha",
                uri = "content://audio/zeta",
                folderName = "FolderA"
            ),
            1 to AudioTrackItem(
                id = "shared_id",
                title = "Alpha Echo",
                artist = "Synth",
                album = "Alpha",
                uri = "content://audio/alpha",
                folderName = "FolderA"
            ),
            2 to AudioTrackItem(
                id = "unique_3",
                title = "123 Beat",
                artist = "Drum",
                album = "Beta",
                uri = "content://audio/123",
                folderName = "FolderB"
            )
        )

        MusicOrganizationMode.values().forEach { mode ->
            val grouped = MusicFolderScanner.organizeIndexedTracks(tracks, mode)
            val flattened = grouped.values.flatten()
            assertEquals("Mode $mode must preserve all 3 tracks", 3, flattened.size)
            assertEquals("Mode $mode must preserve original indices", setOf(0, 1, 2), flattened.map { it.first }.toSet())
        }
    }

    private fun buildSyntheticWaveHeaderBytes(
        audioFormatCode: Int,
        channels: Int,
        sampleRateHz: Int,
        bitsPerSample: Int,
        dataSize: Int,
        includeJunkChunk: Boolean = false
    ): ByteArray {
        val byteRate = sampleRateHz * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeLeInt(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun writeLeShort(v: Int) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())

        writeAscii("RIFF")
        writeLeInt(36 + dataSize + if (includeJunkChunk) 12 else 0)
        writeAscii("WAVE")
        if (includeJunkChunk) {
            writeAscii("JUNK")
            writeLeInt(4)
            writeLeInt(0)
        }
        writeAscii("fmt ")
        writeLeInt(16)
        writeLeShort(audioFormatCode)
        writeLeShort(channels)
        writeLeInt(sampleRateHz)
        writeLeInt(byteRate)
        writeLeShort(blockAlign)
        writeLeShort(bitsPerSample)
        writeAscii("data")
        writeLeInt(dataSize)
        return out.toByteArray()
    }

    @Test
    fun `audio file inspector parses 16-bit, 24-bit, and 32-bit float wave headers accurately`() {
        // 16-bit / 44.1 kHz stereo WAV (2 seconds = 352,800 bytes)
        val wav16 = buildSyntheticWaveHeaderBytes(1, 2, 44100, 16, 352_800)
        val info16 = AudioFileInspector.parseWaveHeader(ByteArrayInputStream(wav16), wav16.size + 352_800L)
        assertNotNull(info16)
        assertEquals("WAV", info16!!.detectedFormat)
        assertEquals(44100, info16.sampleRateHz)
        assertEquals(16, info16.bitsPerSample)
        assertFalse(info16.isFloatPcm)
        assertEquals(1_411_200, info16.bitrateBps)
        assertEquals(2000L, info16.durationMs)

        // 24-bit / 96 kHz stereo WAV with leading JUNK chunk (3 seconds = 1,728,000 bytes)
        val wav24 = buildSyntheticWaveHeaderBytes(1, 2, 96000, 24, 1_728_000, includeJunkChunk = true)
        val info24 = AudioFileInspector.parseWaveHeader(ByteArrayInputStream(wav24), wav24.size + 1_728_000L)
        assertNotNull(info24)
        assertEquals(96000, info24!!.sampleRateHz)
        assertEquals(24, info24.bitsPerSample)
        assertFalse(info24.isFloatPcm)
        assertEquals(4_608_000, info24.bitrateBps)
        assertEquals(3000L, info24.durationMs)

        // 32-bit IEEE Float / 192 kHz stereo WAV (1 second = 1,536,000 bytes)
        val wav32f = buildSyntheticWaveHeaderBytes(3, 2, 192000, 32, 1_536_000)
        val info32f = AudioFileInspector.parseWaveHeader(ByteArrayInputStream(wav32f), wav32f.size + 1_536_000L)
        assertNotNull(info32f)
        assertEquals(192000, info32f!!.sampleRateHz)
        assertEquals(32, info32f.bitsPerSample)
        assertTrue("IEEE format 3 + 32-bit must be flagged as float PCM", info32f.isFloatPcm)
        assertEquals(12_288_000, info32f.bitrateBps)
        assertEquals(1000L, info32f.durationMs)
    }

    @Test
    fun `audio file inspector parses ID3-prefixed 24-bit 88_2kHz FLAC STREAMINFO accurately`() {
        val sampleRate = 88200
        val channelsMinusOne = 1 // 2ch
        val bpsMinusOne = 23 // 24-bit
        val totalSamples = 88200L * 10L // 10 seconds
        val packed: Long =
            ((sampleRate.toLong() and 0xFFFFFL) shl 44) or
                ((channelsMinusOne.toLong() and 0x7L) shl 41) or
                ((bpsMinusOne.toLong() and 0x1FL) shl 36) or
                (totalSamples and 0xFFFFFFFFFL)

        val streamInfo = ByteArray(34)
        for (i in 0..7) {
            streamInfo[10 + i] = ((packed ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }

        val out = ByteArrayOutputStream()
        // Empty 10-byte ID3v2 header (size = 0)
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 0))
        // fLaC magic + last metadata block header (type=0 STREAMINFO, isLast=0x80, length=34)
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x80.toByte(), 0x00, 0x00, 34))
        out.write(streamInfo)

        val headerBytes = out.toByteArray()
        val totalFileSize = headerBytes.size + 3_000_000L // 3 MB encoded FLAC frames -> 2,400 kbps over 10s
        val parsed = AudioFileInspector.parseContainerHeader(
            ByteArrayInputStream(headerBytes),
            hintFormat = "FLAC",
            fileSizeBytes = totalFileSize
        )

        assertNotNull(parsed)
        assertEquals("FLAC", parsed!!.detectedFormat)
        assertEquals(88200, parsed.sampleRateHz)
        assertEquals(24, parsed.bitsPerSample)
        assertEquals(2, parsed.channelCount)
        assertEquals(10_000L, parsed.durationMs)
        assertEquals(2_400_000, parsed.bitrateBps)
    }

    @Test
    fun `audio track item reports clean format, high-res flag, channels, and formatted size`() {
        val hiRes = AudioTrackItem(
            id = "hi_res_1",
            title = "Master Track",
            artist = "Studio",
            uri = "file:///music/master.flac",
            format = "FLAC 32b Float",
            sampleRate = "96 kHz",
            bitDepth = "24-bit",
            bitrate = "4608 kbps",
            fileSizeBytes = 52_428_800L, // 50.0 MB
            channelCount = 6,
            sampleRateHz = 96000,
            bitsPerSample = 24,
            bitrateBps = 4_608_000
        )

        assertEquals("FLAC", hiRes.cleanFormatLabel)
        assertEquals("5.1 CH", hiRes.channelLayoutLabel)
        assertTrue(hiRes.isHighRes)
        assertEquals("50.0 MB", hiRes.formattedFileSize)
        assertEquals("FLAC • 24-bit • 96 kHz • 4608 kbps • 50.0 MB", hiRes.technicalSpecs)

        val stdCd = AudioTrackItem(
            id = "cd_1",
            title = "Red Book",
            artist = "Artist",
            uri = "file:///music/cd.mp3",
            format = "MP3",
            sampleRate = "44.1 kHz",
            bitDepth = "16-bit",
            bitrate = "320 kbps",
            fileSizeBytes = 8_388_608L, // 8.00 MB
            channelCount = 2,
            sampleRateHz = 44100,
            bitsPerSample = 16,
            bitrateBps = 320_000
        )

        assertFalse(stdCd.isHighRes)
        assertEquals("STEREO", stdCd.channelLayoutLabel)
        assertEquals("8.00 MB", stdCd.formattedFileSize)
    }

    @Test
    fun `station repository persists numeric track metadata and native bit depth mode`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = StationRepository.getInstance(context)

        val hiResTrack = AudioTrackItem(
            id = "repo_hi_res_1",
            title = "Studio Master",
            artist = "Reference",
            uri = "content://audio/999",
            format = "WAV",
            sampleRate = "192 kHz",
            bitDepth = "32-bit Float",
            bitrate = "12288 kbps",
            fileSizeBytes = 120_000_000L,
            channelCount = 2,
            sampleRateHz = 192000,
            bitsPerSample = 32,
            bitrateBps = 12_288_000
        )

        repo.savePlaylist(listOf(hiResTrack))
        val restored = repo.getSavedPlaylist()
        assertEquals(1, restored.size)
        val item = restored[0]
        assertEquals(120_000_000L, item.fileSizeBytes)
        assertEquals(192000, item.sampleRateHz)
        assertEquals(32, item.bitsPerSample)
        assertEquals(12_288_000, item.bitrateBps)
        assertEquals(2, item.channelCount)

        repo.setNativeBitDepthMode(NativeBitDepthMode.PCM_24.name)
        assertEquals(NativeBitDepthMode.PCM_24.name, repo.getNativeBitDepthMode())
        repo.setNativeBitDepthMode(NativeBitDepthMode.AUTO.name)
        assertEquals(NativeBitDepthMode.AUTO.name, repo.getNativeBitDepthMode())

        repo.savePlaylist(emptyList())
    }

    @Test
    fun `dac capability inspector distinguishes 16-bit-only internal DAC vs 24-bit and 32-bit DACs`() {
        val internal16Only = DacCapabilityInspector.buildSummary(
            reports = listOf(
                DacDeviceReport(
                    id = 1,
                    name = "Phone Internal Codec",
                    typeLabel = "INTERNAL DAC",
                    isInternalPhoneDac = true,
                    isWiredOrUsb = false,
                    encodings = setOf(AudioFormat.ENCODING_PCM_16BIT),
                    sampleRates = listOf(44100, 48000),
                    supportsBitPerfectMixer = false
                )
            ),
            nativeSampleRateHz = 48000,
            nativeFramesPerBuffer = 256
        )

        assertTrue(internal16Only.supports16Bit)
        assertFalse("16-bit internal DAC must report 24-bit unavailable", internal16Only.supports24BitNative)
        assertFalse("16-bit internal DAC must report 32-bit unavailable", internal16Only.supports32BitNative)

        val hiResDac = DacCapabilityInspector.buildSummary(
            reports = listOf(
                DacDeviceReport(
                    id = 2,
                    name = "FiiO USB-C DAC",
                    typeLabel = "USB DAC",
                    isInternalPhoneDac = false,
                    isWiredOrUsb = true,
                    encodings = setOf(
                        AudioFormat.ENCODING_PCM_16BIT,
                        AudioFormat.ENCODING_PCM_24BIT_PACKED,
                        AudioFormat.ENCODING_PCM_32BIT,
                        AudioFormat.ENCODING_PCM_FLOAT
                    ),
                    sampleRates = listOf(44100, 48000, 96000, 192000),
                    supportsBitPerfectMixer = true
                )
            ),
            nativeSampleRateHz = 96000,
            nativeFramesPerBuffer = 256
        )

        assertTrue(hiResDac.supports24BitNative)
        assertTrue(hiResDac.supports32BitIntNative)
        assertTrue(hiResDac.supports32BitFloatNative)
        assertTrue(hiResDac.supports32BitNative)
        assertTrue(hiResDac.supportsBitPerfectUsbMixer)

        val cands24 = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 24,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_24,
            dacInfo = hiResDac,
            isBitPerfect = true,
            is32BitFloatPreferred = false
        )
        assertEquals(AudioFormat.ENCODING_PCM_24BIT_PACKED, cands24.first())

        val cands32 = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 32,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_32,
            dacInfo = hiResDac,
            isBitPerfect = true,
            is32BitFloatPreferred = true
        )
        assertEquals(AudioFormat.ENCODING_PCM_32BIT, cands32.first())

        val cands16 = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 16,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_16,
            dacInfo = internal16Only,
            isBitPerfect = true,
            is32BitFloatPreferred = false
        )
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, cands16.first())

        val unsupported24 = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 16,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_24,
            dacInfo = internal16Only,
            isBitPerfect = true,
            is32BitFloatPreferred = false
        )
        assertFalse(
            "Unsupported 24-bit mode on 16-bit DAC must not schedule ENCODING_PCM_24BIT_PACKED",
            unsupported24.contains(AudioFormat.ENCODING_PCM_24BIT_PACKED)
        )

        val hiResOnlyDac = DacCapabilityInspector.buildSummary(
            reports = listOf(
                DacDeviceReport(
                    id = 3,
                    name = "Studio 24/32-Only DAC",
                    typeLabel = "USB DAC",
                    isInternalPhoneDac = false,
                    isWiredOrUsb = true,
                    encodings = setOf(
                        AudioFormat.ENCODING_PCM_24BIT_PACKED,
                        AudioFormat.ENCODING_PCM_32BIT
                    ),
                    sampleRates = listOf(96000),
                    supportsBitPerfectMixer = true
                )
            )
        )
        assertFalse("DAC without PCM 16-bit encoding must set supports16Bit = false", hiResOnlyDac.supports16Bit)
        val fallback16 = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 16,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_16,
            dacInfo = hiResOnlyDac,
            isBitPerfect = true,
            is32BitFloatPreferred = false
        )
        assertEquals(AudioFormat.ENCODING_PCM_24BIT_PACKED, fallback16.first())
    }

    @Test
    fun `equalizer screen greys out and disables 24-bit and 32-bit options when DAC lacks support`() {
        val limitedDac = DacCapabilityInfo(
            internalDacName = "Basic Phone DAC",
            activeOutputName = "Phone Speaker",
            activeOutputTypeLabel = "INTERNAL DAC",
            supports16Bit = true,
            supports24BitNative = false,
            supports32BitIntNative = false,
            supports32BitFloatNative = false
        )

        var selectedMode = NativeBitDepthMode.AUTO
        var floatToggled = false

        composeTestRule.setContent {
            EqualizerScreen(
                equalizerState = EqualizerState(),
                skin = SkinRegistry.AudioNexusClassic,
                onBandChange = { _, _ -> },
                onPreampChange = {},
                onPresetSelect = {},
                onBassBoostChange = {},
                onVirtualizerChange = {},
                onToggleEnabled = {},
                onResetFlat = {},
                dacCapabilities = limitedDac,
                nativeBitDepthMode = selectedMode,
                onSelectNativeBitDepthMode = { selectedMode = it },
                onToggle32BitFloat = { floatToggled = true }
            )
        }

        composeTestRule.onNodeWithTag("native_bit_depth_16bit")
            .performScrollTo()
            .assertIsEnabled()
        composeTestRule.onNodeWithTag("native_bit_depth_24bit")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        composeTestRule.onNodeWithTag("native_bit_depth_32bit")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        composeTestRule.onNodeWithTag("toggle_32bit_float_button")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()

        assertEquals(NativeBitDepthMode.AUTO, selectedMode)
        assertFalse(floatToggled)
    }

    @Test
    fun `equalizer screen enables 24-bit and 32-bit options when internal or USB DAC supports them`() {
        val hiResDac = DacCapabilityInfo(
            internalDacName = "Quad ESS Sabre DAC",
            activeOutputName = "3.5mm Phone Analog DAC",
            activeOutputTypeLabel = "WIRED JACK",
            supports16Bit = true,
            supports24BitNative = true,
            supports32BitIntNative = true,
            supports32BitFloatNative = true
        )

        var selectedMode = NativeBitDepthMode.AUTO
        var floatToggled = false

        composeTestRule.setContent {
            EqualizerScreen(
                equalizerState = EqualizerState(),
                skin = SkinRegistry.AudioNexusClassic,
                onBandChange = { _, _ -> },
                onPreampChange = {},
                onPresetSelect = {},
                onBassBoostChange = {},
                onVirtualizerChange = {},
                onToggleEnabled = {},
                onResetFlat = {},
                dacCapabilities = hiResDac,
                nativeBitDepthMode = selectedMode,
                onSelectNativeBitDepthMode = { selectedMode = it },
                onToggle32BitFloat = { floatToggled = true }
            )
        }

        composeTestRule.onNodeWithTag("native_bit_depth_16bit")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(NativeBitDepthMode.PCM_16, selectedMode)

        composeTestRule.onNodeWithTag("native_bit_depth_24bit")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(NativeBitDepthMode.PCM_24, selectedMode)

        composeTestRule.onNodeWithTag("native_bit_depth_32bit")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(NativeBitDepthMode.PCM_32, selectedMode)

        composeTestRule.onNodeWithTag("toggle_32bit_float_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertTrue(floatToggled)
    }

    @Test
    fun `equalizer screen greys out and disables 16-bit option when DAC omits 16-bit encoding`() {
        val no16Dac = DacCapabilityInfo(
            internalDacName = "Phone DAC",
            activeOutputName = "24-Bit Direct USB DAC",
            activeOutputTypeLabel = "USB DAC",
            supports16Bit = false,
            supports24BitNative = true,
            supports32BitIntNative = true,
            supports32BitFloatNative = false
        )

        var selectedMode = NativeBitDepthMode.AUTO

        composeTestRule.setContent {
            EqualizerScreen(
                equalizerState = EqualizerState(),
                skin = SkinRegistry.AudioNexusClassic,
                onBandChange = { _, _ -> },
                onPreampChange = {},
                onPresetSelect = {},
                onBassBoostChange = {},
                onVirtualizerChange = {},
                onToggleEnabled = {},
                onResetFlat = {},
                dacCapabilities = no16Dac,
                nativeBitDepthMode = selectedMode,
                onSelectNativeBitDepthMode = { selectedMode = it }
            )
        }

        composeTestRule.onNodeWithTag("native_bit_depth_16bit")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        assertEquals(NativeBitDepthMode.AUTO, selectedMode)

        composeTestRule.onNodeWithTag("native_bit_depth_24bit")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(NativeBitDepthMode.PCM_24, selectedMode)
    }

    @Test
    fun `32-bit native and auto native candidate negotiation matches DAC and float preference cleanly`() {
        val full32Dac = DacCapabilityInspector.buildSummary(
            reports = listOf(
                DacDeviceReport(
                    id = 10,
                    name = "Desktop USB DAC",
                    typeLabel = "USB DAC",
                    isInternalPhoneDac = false,
                    isWiredOrUsb = true,
                    encodings = setOf(
                        AudioFormat.ENCODING_PCM_16BIT,
                        AudioFormat.ENCODING_PCM_24BIT_PACKED,
                        AudioFormat.ENCODING_PCM_32BIT,
                        AudioFormat.ENCODING_PCM_FLOAT
                    ),
                    sampleRates = listOf(44100, 48000, 96000, 192000),
                    supportsBitPerfectMixer = true
                )
            )
        )

        // When 32-Bit Native is selected with 32-bit float enabled on 16/24-bit source, Float comes first
        val floatPrefCands = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 24,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_32,
            dacInfo = full32Dac,
            isBitPerfect = true,
            is32BitFloatPreferred = true
        )
        assertEquals(AudioFormat.ENCODING_PCM_FLOAT, floatPrefCands.first())

        // When 32-Bit Native is selected with NATIVE PCM (is32BitFloatPreferred = false), 32-bit Int comes first
        val intPrefCands = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 24,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.PCM_32,
            dacInfo = full32Dac,
            isBitPerfect = true,
            is32BitFloatPreferred = false
        )
        assertEquals(AudioFormat.ENCODING_PCM_32BIT, intPrefCands.first())

        // Typical phone DAC reporting 16-bit + 32-bit Float (without 24-bit packed):
        // AUTO mode for a 24-bit FLAC must widen losslessly to 32-bit Float without attempting unsupported 24-bit packed
        val phoneFloatDac = DacCapabilityInspector.buildSummary(
            reports = listOf(
                DacDeviceReport(
                    id = 11,
                    name = "Phone Internal Mixer",
                    typeLabel = "INTERNAL DAC",
                    isInternalPhoneDac = true,
                    isWiredOrUsb = false,
                    encodings = setOf(
                        AudioFormat.ENCODING_PCM_16BIT,
                        AudioFormat.ENCODING_PCM_FLOAT
                    ),
                    sampleRates = listOf(48000),
                    supportsBitPerfectMixer = false
                )
            )
        )
        val autoOnPhone = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 24,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.AUTO,
            dacInfo = phoneFloatDac,
            isBitPerfect = true,
            is32BitFloatPreferred = true
        )
        assertFalse(
            "AUTO mode must not propose ENCODING_PCM_24BIT_PACKED when DAC lacks 24-bit packed support",
            autoOnPhone.contains(AudioFormat.ENCODING_PCM_24BIT_PACKED)
        )
        assertEquals(AudioFormat.ENCODING_PCM_FLOAT, autoOnPhone.first())
    }

    @Test
    fun `lcd screen marquee displays full hi-res track title and specs without truncation`() {
        val hiResTrack = AudioTrackItem(
            id = "marquee_hires_1",
            title = "Symphony No. 9 in D Minor Finale Master",
            artist = "London Philharmonic Orchestra",
            uri = "content://audio/symphony9.flac",
            format = "FLAC",
            sampleRate = "96 kHz",
            bitDepth = "24-bit",
            bitrate = "4608 kbps",
            fileSizeBytes = 50_541_363L, // ~48.2 MB
            channelCount = 2,
            sampleRateHz = 96000,
            bitsPerSample = 24,
            bitrateBps = 4_608_000,
            durationMs = 420_000L
        )

        composeTestRule.setContent {
            com.example.ui.components.AudioNexusLcdScreen(
                skin = SkinRegistry.AudioNexusClassic,
                track = hiResTrack,
                isPlaying = true,
                positionMs = 15_000L,
                durationMs = 420_000L,
                showRemaining = false,
                visualizerType = com.example.model.VisualizerType.SPECTRUM_BARS,
                visualizerBands = List(20) { 0.5f },
                peakBands = List(20) { 0.7f },
                onToggleTimeMode = {},
                onToggleVisualizerType = {}
            )
        }

        val expectedSnippet = "Symphony No. 9 in D Minor Finale Master (London Philharmonic Orchestra) • FLAC 24-bit 96 kHz • 4608 kbps • 48.2 MB • "
        composeTestRule.onNodeWithTag("lcd_marquee_text")
            .assertTextContains(expectedSnippet, substring = false)
    }

    @Test
    fun `pcm resampler accurately downsamples 192kHz to 48kHz and upsamples 44_1kHz to 96kHz`() {
        // 1. Downsample 192 kHz stereo -> 48 kHz stereo (4:1 ratio) across chunked streaming
        val downsampler = PcmResampler(
            sourceSampleRateHz = 192000,
            targetSampleRateHz = 48000,
            channelCount = 2
        )
        assertFalse(downsampler.isBypass)

        val srcFramesTotal = 19200 // 100 ms of 192 kHz
        val chunkFrames = 2400
        var totalDownFrames = 0
        var maxSample = 0f
        var frameIdx = 0
        while (frameIdx < srcFramesTotal) {
            val n = minOf(chunkFrames, srcFramesTotal - frameIdx)
            val input = FloatArray(n * 2)
            for (i in 0 until n) {
                val t = (frameIdx + i).toDouble() / 192000.0
                val v = (0.75 * kotlin.math.sin(2.0 * Math.PI * 1000.0 * t)).toFloat()
                input[i * 2] = v
                input[i * 2 + 1] = -v
            }
            val produced = downsampler.process(input, n)
            totalDownFrames += produced
            val outBuf = downsampler.lastOutputBuffer
            for (k in 0 until produced * 2) {
                val sample = outBuf[k]
                assertFalse("Resampled output must never be NaN", sample.isNaN())
                maxSample = maxOf(maxSample, kotlin.math.abs(sample))
            }
            frameIdx += n
        }
        // Expected ~4800 frames minus filter tail (~halfTaps/ratio)
        assertTrue("Downsampled output frame count ($totalDownFrames) must be close to 4800", totalDownFrames in 4740..4820)
        assertTrue("Downsampled 1kHz sine amplitude must be preserved cleanly ($maxSample)", maxSample in 0.60f..0.85f)

        // 2. Upsample 44.1 kHz stereo -> 96 kHz stereo (~2.177x ratio)
        val upsampler = PcmResampler(
            sourceSampleRateHz = 44100,
            targetSampleRateHz = 96000,
            channelCount = 2
        )
        assertFalse(upsampler.isBypass)
        val upInputFrames = 4410 // 100 ms of 44.1 kHz
        val upIn = FloatArray(upInputFrames * 2)
        for (i in 0 until upInputFrames) {
            val t = i.toDouble() / 44100.0
            val v = (0.65 * kotlin.math.sin(2.0 * Math.PI * 440.0 * t)).toFloat()
            upIn[i * 2] = v
            upIn[i * 2 + 1] = v
        }
        val upOutFrames = upsampler.process(upIn, upInputFrames)
        assertTrue("Upsampled 44.1->96 kHz frame count ($upOutFrames) must be near 9600", upOutFrames in 9540..9620)
    }

    @Test
    fun `sample rate candidate resolver supports manual upsampling, downsampling, and auto cap`() {
        val standard48Dac = DacCapabilityInfo(
            internalDacName = "Standard 48 kHz DAC",
            activeOutputName = "Phone Speaker",
            activeOutputTypeLabel = "INTERNAL DAC",
            nativeSampleRateHz = 48000,
            supportedSampleRates = listOf(44100, 48000)
        )
        val hiRes192Dac = DacCapabilityInfo(
            internalDacName = "Hi-Res DAC",
            activeOutputName = "USB-C Reference DAC",
            activeOutputTypeLabel = "USB DAC",
            nativeSampleRateHz = 96000,
            supportedSampleRates = listOf(44100, 48000, 88200, 96000, 176400, 192000)
        )

        // Explicit 48 kHz downsample target for an unsupported 192 kHz file puts 48000 first
        val downsampleRates = AudioTrackOutputHelper.resolveCandidateSampleRates(
            sourceSampleRateHz = 192000,
            sampleRateMode = SampleRateMode.HZ_48000,
            dacInfo = standard48Dac
        )
        assertEquals(48000, downsampleRates.first())

        // Explicit 96 kHz upsample target for a 44.1 kHz file puts 96000 first
        val upsampleRates = AudioTrackOutputHelper.resolveCandidateSampleRates(
            sourceSampleRateHz = 44100,
            sampleRateMode = SampleRateMode.HZ_96000,
            dacInfo = hiRes192Dac
        )
        assertEquals(96000, upsampleRates.first())

        // MATCH_DAC_MAX on 192 kHz DAC targets 192000 first
        val dacMaxRates = AudioTrackOutputHelper.resolveCandidateSampleRates(
            sourceSampleRateHz = 44100,
            sampleRateMode = SampleRateMode.MATCH_DAC_MAX,
            dacInfo = hiRes192Dac
        )
        assertEquals(192000, dacMaxRates.first())
    }

    @Test
    fun `equalizer screen enables 44_1 and 48kHz downsampling while gating unsupported 96 and 192kHz on 48kHz DAC`() {
        val std48Dac = DacCapabilityInfo(
            internalDacName = "Phone 48 kHz Codec",
            activeOutputName = "Phone Speaker",
            activeOutputTypeLabel = "INTERNAL DAC",
            nativeSampleRateHz = 48000,
            supportedSampleRates = listOf(44100, 48000)
        )
        var selectedRateMode = SampleRateMode.AUTO

        composeTestRule.setContent {
            EqualizerScreen(
                equalizerState = EqualizerState(),
                skin = SkinRegistry.AudioNexusClassic,
                onBandChange = { _, _ -> },
                onPreampChange = {},
                onPresetSelect = {},
                onBassBoostChange = {},
                onVirtualizerChange = {},
                onToggleEnabled = {},
                onResetFlat = {},
                dacCapabilities = std48Dac,
                sampleRateMode = selectedRateMode,
                onSelectSampleRateMode = { selectedRateMode = it }
            )
        }

        composeTestRule.onNodeWithTag("sample_rate_mode_44100")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(SampleRateMode.HZ_44100, selectedRateMode)

        composeTestRule.onNodeWithTag("sample_rate_mode_48000")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(SampleRateMode.HZ_48000, selectedRateMode)

        composeTestRule.onNodeWithTag("sample_rate_mode_96000")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        assertEquals(SampleRateMode.HZ_48000, selectedRateMode)

        composeTestRule.onNodeWithTag("sample_rate_mode_192000")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        assertEquals(SampleRateMode.HZ_48000, selectedRateMode)
    }

    @Test
    fun `isValidNormalizedFloatPcm accepts true float audio and rejects mislabeled 16-bit int PCM`() {
        // 1. Real normalized 24-bit/32-bit IEEE-754 float stereo sine wave
        val realFloatBuf = ByteBuffer.allocate(256 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 256) {
            val s = (0.8f * kotlin.math.sin(2.0 * Math.PI * i / 32.0).toFloat())
            realFloatBuf.putFloat(s)
        }
        assertTrue(
            "Valid [-0.8..0.8] float PCM must pass validation",
            AudioTrackOutputHelper.isValidNormalizedFloatPcm(realFloatBuf.array(), realFloatBuf.capacity())
        )

        // 2. Digital silence (all zeroes) must also pass validation
        val silentBuf = ByteArray(512)
        assertTrue(
            "All-zero float silence must pass validation",
            AudioTrackOutputHelper.isValidNormalizedFloatPcm(silentBuf, silentBuf.size)
        )

        // 3. Mislabeled 16-bit signed integer PCM (as emitted by buggy OEM codecs despite KEY_PCM_ENCODING)
        val mislabeledInt16Buf = ByteBuffer.allocate(256 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 512) {
            val pcm16 = (16000.0 * kotlin.math.sin(2.0 * Math.PI * i / 44.1)).toInt().toShort()
            mislabeledInt16Buf.putShort(pcm16)
        }
        assertFalse(
            "Raw 16-bit signed integer PCM reinterpreted as float must be rejected to prevent static bursts",
            AudioTrackOutputHelper.isValidNormalizedFloatPcm(mislabeledInt16Buf.array(), mislabeledInt16Buf.capacity())
        )
    }

    @Test
    fun `audio file inspector parses WAVE_FORMAT_EXTENSIBLE 0xFFFE 24-bit WAV header accurately`() {
        val sampleRate = 96000
        val channels = 2
        val bitsPerSample = 24
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = 1_152_000 // 2 seconds at 96kHz 24-bit stereo
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeLeInt(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun writeLeShort(v: Int) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())

        writeAscii("RIFF")
        writeLeInt(4 + 48 + 8 + dataSize)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeLeInt(40) // WAVEFORMATEXTENSIBLE size
        writeLeShort(0xFFFE) // WAVE_FORMAT_EXTENSIBLE
        writeLeShort(channels)
        writeLeInt(sampleRate)
        writeLeInt(byteRate)
        writeLeShort(blockAlign)
        writeLeShort(bitsPerSample)
        writeLeShort(22) // cbSize
        writeLeShort(24) // wValidBitsPerSample
        writeLeInt(0x03) // dwChannelMask
        writeLeShort(1) // KSDATAFORMAT_SUBTYPE_PCM tag = 1
        out.write(ByteArray(14)) // Remaining SubFormat GUID bytes
        writeAscii("data")
        writeLeInt(dataSize)

        val header = out.toByteArray()
        val parsed = AudioFileInspector.parseWaveHeader(ByteArrayInputStream(header), header.size + dataSize.toLong())
        assertNotNull(parsed)
        assertEquals("WAV", parsed!!.detectedFormat)
        assertEquals(96000, parsed.sampleRateHz)
        assertEquals(24, parsed.bitsPerSample)
        assertFalse(parsed.isFloatPcm)
        assertEquals(4_608_000, parsed.bitrateBps)
        assertEquals(2000L, parsed.durationMs)
    }

    @Test
    fun `24-bit 96kHz track on 16-32bit 48kHz internal phone DAC negotiates 32-bit widening and 48kHz downsample`() {
        val boldN4Dac = DacCapabilityInspector.buildSummary(
            reports = listOf(
                DacDeviceReport(
                    id = 21,
                    name = "Bold N4",
                    typeLabel = "INTERNAL DAC",
                    isInternalPhoneDac = true,
                    isWiredOrUsb = false,
                    encodings = setOf(
                        AudioFormat.ENCODING_PCM_16BIT,
                        AudioFormat.ENCODING_PCM_32BIT,
                        AudioFormat.ENCODING_PCM_FLOAT
                    ),
                    sampleRates = listOf(44100, 48000),
                    supportsBitPerfectMixer = false
                )
            ),
            nativeSampleRateHz = 48000,
            nativeFramesPerBuffer = 256
        )

        val encodings = AudioTrackOutputHelper.resolveCandidateEncodings(
            sourceBitsPerSample = 24,
            sourceIsFloat = false,
            nativeMode = NativeBitDepthMode.AUTO,
            dacInfo = boldN4Dac,
            isBitPerfect = true,
            is32BitFloatPreferred = true
        )
        assertFalse(
            "Must not schedule unsupported ENCODING_PCM_24BIT_PACKED on phone without packed-24 encoding",
            encodings.contains(AudioFormat.ENCODING_PCM_24BIT_PACKED)
        )
        assertEquals(AudioFormat.ENCODING_PCM_32BIT, encodings.first())

        val rates = AudioTrackOutputHelper.resolveCandidateSampleRates(
            sourceSampleRateHz = 96000,
            sampleRateMode = SampleRateMode.MATCH_DAC_MAX,
            dacInfo = boldN4Dac
        )
        assertEquals(48000, rates.first())
    }

    @Test
    fun `version 1 visualizer ballistics delivers instant attack, linear decay, eq response, and continuous animClock motion`() {
        val dt = 0.016f
        val fixedRandom = FloatArray(40) { 0.5f }
        val smooth = FloatArray(20) { 0.04f }
        val peaks = FloatArray(20) { 0.04f }

        // 1. Instant attack on beat peak (animClock = 0.125s -> sin(4*pi*0.125) = 1.0 -> strong bass pulse)
        val eqFlatOff = EqualizerState(isEnabled = false)
        val (firstBands, firstPeaks) = AudioNexusAudioEngine.stepBuild1VisualizerFrame(
            bandSmooth = smooth,
            currentPeaks = peaks,
            animClockSec = 0.125,
            dt = dt,
            volume = 0.85f,
            eqState = eqFlatOff,
            randomValues = fixedRandom
        )
        assertEquals(20, firstBands.size)
        assertTrue("Bass band must snap upward immediately on attack", firstBands[0] > 0.65f)
        assertEquals("Peak cap matches bar on upward attack", firstBands[0], firstPeaks[0], 0.0001f)

        // 2. Linear decay ballistics when signal drops: 2.6f * dt per frame, peak decays 0.5f * dt
        val dropSmooth = FloatArray(20) { 0.90f }
        val dropPeaks = FloatArray(20) { 0.90f }
        val (decayedBands, decayedPeaks) = AudioNexusAudioEngine.stepBuild1VisualizerFrame(
            bandSmooth = dropSmooth,
            currentPeaks = dropPeaks,
            animClockSec = 0.375, // beat = -1.0 -> minimum bass target
            dt = dt,
            volume = 0.85f,
            eqState = eqFlatOff,
            randomValues = fixedRandom
        )
        assertEquals(
            "Bar must decay linearly by 2.6f * dt when target drops below current level",
            0.90f - (2.6f * dt),
            decayedBands[0],
            0.0001f
        )
        assertEquals(
            "Peak marker must decay linearly by 0.5f * dt",
            0.90f - (0.5f * dt),
            decayedPeaks[0],
            0.0001f
        )

        // 3. Continuous 60 FPS animClock motion ensures adjacent 16ms frames advance smoothly
        val s1 = FloatArray(20) { 0.04f }
        val p1 = FloatArray(20) { 0.04f }
        val s2 = FloatArray(20) { 0.04f }
        val p2 = FloatArray(20) { 0.04f }
        val (frameA, _) = AudioNexusAudioEngine.stepBuild1VisualizerFrame(s1, p1, 1.000, dt, 0.85f, eqFlatOff, fixedRandom)
        val (frameB, _) = AudioNexusAudioEngine.stepBuild1VisualizerFrame(s2, p2, 1.016, dt, 0.85f, eqFlatOff, fixedRandom)
        val anyDelta = (0 until 20).any { kotlin.math.abs(frameA[it] - frameB[it]) > 0.001f }
        assertTrue("Advancing animClock by 16ms must produce continuous frame-to-frame motion", anyDelta)

        // 4. Enabling EQ with boost dynamically amplifies the corresponding visualizer bands
        val eqBoosted = EqualizerState(
            isEnabled = true,
            preampDb = 3.0f,
            bands = List(10) { if (it == 0) 6.0f else 0.0f },
            bassBoostStrength = 50
        )
        val (noEqBands, _) = AudioNexusAudioEngine.stepBuild1VisualizerFrame(
            FloatArray(20) { 0.04f }, FloatArray(20) { 0.04f }, 0.375, dt, 0.70f, eqFlatOff, fixedRandom
        )
        val (boostedBands, _) = AudioNexusAudioEngine.stepBuild1VisualizerFrame(
            FloatArray(20) { 0.04f }, FloatArray(20) { 0.04f }, 0.375, dt, 0.70f, eqBoosted, fixedRandom
        )
        assertTrue("Boosted EQ bass band must raise visualizer bar amplitude", boostedBands[0] > noEqBands[0])
    }

    @Test
    fun `dynamics processing enforces 10-band Post-EQ aligned with graphic equalizer bands and no 5-band MBC`() {
        val specs = com.example.audio.DynamicsProcessingBallisticsEngine.BAND_SPECS
        assertEquals(10, specs.size)
        assertEquals(31, specs[0].centerFreqHz)
        assertEquals(1000, specs[5].centerFreqHz)
        assertEquals(4000, specs[7].centerFreqHz)
        assertEquals(16000, specs[9].centerFreqHz)

        val eqState = EqualizerState(
            isEnabled = true,
            preampDb = 1.5f,
            bands = listOf(4f, 3f, 1f, 0f, -1f, 0f, 1f, 2.5f, 3f, 3.5f),
            bassBoostStrength = 0
        )
        val controller = com.example.audio.DynamicsProcessingController()
        val dpConfig = controller.buildDynamicsConfig(channelCount = 2, eqState = eqState)
        assertFalse("5-band MBC must be disabled", dpConfig.isMbcInUse)
        assertTrue(dpConfig.isPostEqInUse)
        assertEquals(10, dpConfig.postEqBandCount)

        val postEqCh0 = dpConfig.getPostEqByChannelIndex(0)
        assertEquals(5.5f, postEqCh0.getBand(0).gain, 0.01f)
        assertEquals(4.0f, postEqCh0.getBand(7).gain, 0.01f)

        // Verify live 10-band visualizer response steps up on attack and decays smoothly
        val state = com.example.audio.DynamicBallisticsState()
        state.reset()
        val liveEnergies10 = FloatArray(10) { idx -> if (idx == 1) 0.90f else 0.30f }
        val snap = com.example.audio.DynamicsProcessingBallisticsEngine.stepVisualizerFrame(
            state = state,
            bandEnergies10 = liveEnergies10,
            eqState = eqState,
            dtSec = 0.016f,
            isPlaying = true,
            signalSource = com.example.audio.VisualizerSignalSource.LIVE_PCM_FFT
        )
        assertEquals(10, snap.bands.size)
        assertEquals(0.90f, snap.bands[1].liveEnergy, 0.001f)
        assertEquals("LIVE SONG FFT", snap.signalSourceLabel)

        // Safe lifecycle guards on audioSessionId == 0
        assertFalse("Session 0 must be rejected safely", controller.attachToSession(0, 2, eqState, false))
        assertFalse(controller.isAttached)
        controller.detachAndRelease()
        assertEquals(0, controller.currentSessionId)
    }

    @Test
    fun `equalizer screen displays 10-band visualizer and presets while omitting 5-band and ballistic menu cards`() {
        val eqState = EqualizerState(isEnabled = true)
        composeTestRule.setContent {
            EqualizerScreen(
                equalizerState = eqState,
                skin = SkinRegistry.AudioNexusClassic,
                onBandChange = { _, _ -> },
                onPreampChange = {},
                onPresetSelect = {},
                onBassBoostChange = {},
                onVirtualizerChange = {},
                onToggleEnabled = {},
                onResetFlat = {}
            )
        }

        composeTestRule.onNodeWithTag("eq_10band_visualizer").assertExists()
        composeTestRule.onNodeWithTag("eq_presets_dropdown").assertExists()
        composeTestRule.onNodeWithTag("dynamics_eq_visualizer").assertDoesNotExist()
        composeTestRule.onNodeWithTag("dynamics_ballistics_sliders_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ballistic_sensitivity_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ballistic_attack_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("ballistic_release_slider").assertDoesNotExist()
    }

    @Test
    fun `pcm spectrum analyzer tracks real song frequencies, dynamics, 24bit PCM, and silence accurately`() {
        var fakeNow = 1000L
        val analyzer = com.example.audio.PcmSpectrumAnalyzer(clockProvider = { fakeNow })
        val sampleRate = 48000
        val frames = 1024

        // 1. 62 Hz 24-bit signed little-endian stereo bass sine wave (10-band index 1)
        val bassBytes24 = ByteArray(frames * 2 * 3)
        for (n in 0 until frames) {
            val s = kotlin.math.sin(2.0 * Math.PI * 62.0 * n / sampleRate) * 0.75
            val v24 = (s * 8388607.0).toInt().coerceIn(-8388608, 8388607)
            for (ch in 0 until 2) {
                val off = (n * 2 + ch) * 3
                bassBytes24[off] = (v24 and 0xFF).toByte()
                bassBytes24[off + 1] = ((v24 ushr 8) and 0xFF).toByte()
                bassBytes24[off + 2] = ((v24 ushr 16) and 0xFF).toByte()
            }
        }
        val bassSnap = analyzer.analyzePcmBytes(
            bytes = bassBytes24,
            length = bassBytes24.size,
            sampleRateHz = sampleRate,
            channelCount = 2,
            bitsPerSample = 24,
            isFloat = false,
            isBigEndian = false
        )
        assertTrue(bassSnap.isFresh(fakeNow))
        assertEquals(10, bassSnap.bands10.size)
        assertTrue("62Hz bass signal must drive 62Hz band 1 strongly", bassSnap.bands10[1] > 0.65f)
        assertTrue(
            "Pure 62Hz signal must keep 4kHz band 7 much lower than 62Hz",
            bassSnap.bands10[7] < bassSnap.bands10[1] * 0.35f
        )

        // 2. Compare quiet vs loud 4 kHz IEEE float stereo passage (10-band index 7)
        analyzer.reset()
        fakeNow = 2000L
        val quiet4kSamples = FloatArray(frames * 2) { idx ->
            val n = idx / 2
            (kotlin.math.sin(2.0 * Math.PI * 4000.0 * n / sampleRate) * 0.04).toFloat()
        }
        val quiet4kSnap = analyzer.analyzeFloatSamples(quiet4kSamples, frames, sampleRate, 2)

        analyzer.reset()
        fakeNow = 2050L
        val loud4kSamples = FloatArray(frames * 2) { idx ->
            val n = idx / 2
            (kotlin.math.sin(2.0 * Math.PI * 4000.0 * n / sampleRate) * 0.75).toFloat()
        }
        val loud4kSnap = analyzer.analyzeFloatSamples(loud4kSamples, frames, sampleRate, 2)

        assertTrue("4kHz signal must drive 4kHz band 7 strongly", loud4kSnap.bands10[7] > 0.65f)
        assertTrue(
            "Pure 4kHz signal must leave 62Hz band 1 much lower",
            loud4kSnap.bands10[1] < loud4kSnap.bands10[7] * 0.35f
        )
        assertTrue(
            "Loud 4kHz chorus must measure higher than quiet 4kHz intro",
            loud4kSnap.bands10[7] > quiet4kSnap.bands10[7] + 0.25f
        )

        // 3. Digital silence decays snapshot bands to 0
        analyzer.reset()
        fakeNow = 3000L
        val silentSnap = analyzer.analyzeFloatSamples(FloatArray(frames * 2), frames, sampleRate, 2)
        assertEquals(0f, silentSnap.bands10[1], 0.0001f)
        assertEquals(0f, silentSnap.bands20[10], 0.0001f)
    }

    @Test
    fun `radio stream approximator adapts spectrum weights to genre, bitrate, and live ICY title`() {
        val technoTrack = AudioTrackItem(
            id = "st1",
            title = "DI.FM Club Techno",
            artist = "Shoutcast",
            uri = "https://stream.example.com/techno",
            isStream = true,
            streamGenre = "Techno",
            bitrateBps = 192000
        )
        val chillTrack = AudioTrackItem(
            id = "st2",
            title = "SomaFM Groove Salad",
            artist = "Shoutcast",
            uri = "https://stream.example.com/chill",
            isStream = true,
            streamGenre = "Ambient Chill",
            bitrateBps = 64000
        )

        val technoProfile = com.example.audio.RadioStreamApproximator.buildProfile(technoTrack, "Artist A - Warehouse Beat")
        val chillProfile = com.example.audio.RadioStreamApproximator.buildProfile(chillTrack, "Artist B - Soft Dawn")
        val technoSongB = com.example.audio.RadioStreamApproximator.buildProfile(technoTrack, "Artist C - Another Track")

        assertTrue("Techno BPM should exceed chill/ambient BPM", technoProfile.bpm > chillProfile.bpm)
        assertTrue("Techno sub-bass weight should exceed chill weight", technoProfile.subBassWeight > chillProfile.subBassWeight)
        assertTrue("Higher bitrate stream should preserve more air energy", technoProfile.airWeight > chillProfile.airWeight)
        assertTrue("Different live ICY titles must shift stream phase/BPM seed", technoProfile.seedPhase != technoSongB.seedPhase)

        val sampleA = com.example.audio.RadioStreamApproximator.sampleRawSpectrumTargets(technoProfile, 1.0)
        val sampleB = com.example.audio.RadioStreamApproximator.sampleRawSpectrumTargets(technoProfile, 5.25)
        assertEquals(20, sampleA.bands20.size)
        assertEquals(10, sampleA.bands10.size)
        assertTrue(sampleA.bands20.all { it in 0f..1f })
        assertTrue(sampleA.bands10.all { it in 0f..1f })
        assertTrue(
            "Approximated stream must vary dynamically across bars",
            (0 until 10).any { kotlin.math.abs(sampleA.bands10[it] - sampleB.bands10[it]) > 0.01f }
        )
    }

    @Test
    fun `measured spectrum frame preserves version 1 instant attack and linear decay ballistics`() {
        val dt = 0.016f
        val smooth = FloatArray(20) { 0.85f }
        val peaks = FloatArray(20) { 0.85f }
        val silentBands = FloatArray(20) { 0f }

        val (decayedBands, decayedPeaks) = AudioNexusAudioEngine.stepMeasuredSpectrumFrame(
            measuredBands20 = silentBands,
            bandSmooth = smooth,
            currentPeaks = peaks,
            dt = dt,
            volume = 0.85f,
            eqState = EqualizerState(isEnabled = false)
        )
        assertEquals(0.85f - 2.6f * dt, decayedBands[0], 0.0001f)
        assertEquals(0.85f - 0.5f * dt, decayedPeaks[0], 0.0001f)
    }

    @Test
    fun `user playlist add dialog supports adding tracks by song album and artist`() {
        val playlist = com.example.model.UserCustomPlaylist(
            id = "pl_1",
            name = "Road Trip",
            tracks = emptyList()
        )
        val libraryTracks = listOf(
            AudioTrackItem(
                id = "t1",
                title = "Neon Dawn",
                artist = "Alpha Wave",
                album = "Midnight Drive",
                uri = "content://audio/t1",
                trackNumber = 1
            ),
            AudioTrackItem(
                id = "t2",
                title = "Streetlights",
                artist = "Alpha Wave",
                album = "Midnight Drive",
                uri = "content://audio/t2",
                trackNumber = 2
            ),
            AudioTrackItem(
                id = "t3",
                title = "Solar Flare",
                artist = "Beta Horizon",
                album = "Starlight",
                uri = "content://audio/t3",
                trackNumber = 1
            )
        )
        var addedResult: List<AudioTrackItem> = emptyList()

        composeTestRule.setContent {
            com.example.ui.screens.UserPlaylistScreen(
                playlists = listOf(playlist),
                availableTracks = libraryTracks,
                skin = SkinRegistry.allSkins.first(),
                onCreatePlaylist = {},
                onDeletePlaylist = {},
                onPlayPlaylist = {},
                onAddTracksToPlaylist = { _, tracks -> addedResult = tracks },
                onRemoveTrackFromPlaylist = { _, _ -> }
            )
        }
        composeTestRule.waitForIdle()

        // Open Add dialog
        composeTestRule.onNodeWithTag("btn_add_songs_pl_1").performClick()
        composeTestRule.waitForIdle()

        // Verify Song, Album, Artist mode tabs exist
        composeTestRule.onNodeWithTag("add_mode_song").assertExists()
        composeTestRule.onNodeWithTag("add_mode_album").assertExists()
        composeTestRule.onNodeWithTag("add_mode_artist").assertExists()

        // Switch to ALBUM mode: album checkbox bulk-selects all songs, and user can uncheck any song they don't want
        composeTestRule.onNodeWithTag("add_mode_album").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_album_header_0").assertExists()
        composeTestRule.onNodeWithTag("add_album_checkbox_0").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_confirm_add_tracks").assertTextContains("ADD TO PLAYLIST (2)")

        // Uncheck the second song in "Midnight Drive" because user doesn't want it
        composeTestRule.onNodeWithTag("add_to_playlist_list")
            .performScrollToNode(hasTestTag("add_album_0_song_1"))
        composeTestRule.onNodeWithTag("add_album_0_song_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_confirm_add_tracks").assertTextContains("ADD TO PLAYLIST (1)")

        // Collapsing the album header hides its songs cleanly
        composeTestRule.onNodeWithTag("add_to_playlist_list")
            .performScrollToNode(hasTestTag("add_album_header_0"))
        composeTestRule.onNodeWithTag("add_album_header_0").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_album_0_song_0").assertDoesNotExist()

        // Switch to ARTIST mode: artist checkbox bulk-selects artist's tracks before confirming
        composeTestRule.onNodeWithTag("add_mode_artist").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_to_playlist_list")
            .performScrollToNode(hasTestTag("add_artist_checkbox_1"))
        composeTestRule.onNodeWithTag("add_artist_checkbox_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btn_confirm_add_tracks").assertTextContains("ADD TO PLAYLIST (2)")

        // Confirm bulk adding the 2 curated tracks to playlist
        composeTestRule.onNodeWithTag("btn_confirm_add_tracks").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, addedResult.size)
        assertEquals(listOf("t1", "t3"), addedResult.map { it.id })
    }

    @Test
    fun `user playlist edit dialog supports renaming reordering and removing tracks`() {
        val t1 = AudioTrackItem(id = "e1", title = "First Song", artist = "Artist A", album = "Alb 1", uri = "content://e1")
        val t2 = AudioTrackItem(id = "e2", title = "Second Song", artist = "Artist B", album = "Alb 2", uri = "content://e2")
        val t3 = AudioTrackItem(id = "e3", title = "Third Song", artist = "Artist C", album = "Alb 3", uri = "content://e3")
        val existingPlaylist = com.example.model.UserCustomPlaylist(
            id = "pl_edit_1",
            name = "Old Name",
            tracks = listOf(t1, t2, t3)
        )
        var savedName = ""
        var savedTracks: List<AudioTrackItem> = emptyList()

        composeTestRule.setContent {
            com.example.ui.screens.UserPlaylistScreen(
                playlists = listOf(existingPlaylist),
                availableTracks = listOf(t1, t2, t3),
                skin = SkinRegistry.allSkins.first(),
                onCreatePlaylist = {},
                onDeletePlaylist = {},
                onPlayPlaylist = {},
                onAddTracksToPlaylist = { _, _ -> },
                onRemoveTrackFromPlaylist = { _, _ -> },
                onUpdatePlaylist = { _, newName, tracks ->
                    savedName = newName
                    savedTracks = tracks
                }
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btn_edit_playlist_pl_edit_1").performClick()
        composeTestRule.waitForIdle()

        // Rename playlist
        composeTestRule.onNodeWithTag("input_edit_playlist_name").performTextReplacement("Evening Mix")
        composeTestRule.waitForIdle()

        // Move First Song down (order becomes t2, t1, t3)
        composeTestRule.onNodeWithTag("btn_edit_move_down_0").performClick()
        composeTestRule.waitForIdle()

        // Remove Third Song (index 2 -> order becomes t2, t1)
        composeTestRule.onNodeWithTag("edit_playlist_tracks_list")
            .performScrollToNode(hasTestTag("btn_edit_remove_track_2"))
        composeTestRule.onNodeWithTag("btn_edit_remove_track_2").performClick()
        composeTestRule.waitForIdle()

        // Save changes
        composeTestRule.onNodeWithTag("btn_save_edit_playlist").performClick()
        composeTestRule.waitForIdle()

        assertEquals("Evening Mix", savedName)
        assertEquals(listOf("e2", "e1"), savedTracks.map { it.id })
    }
}

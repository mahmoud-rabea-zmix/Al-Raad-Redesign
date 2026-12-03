package com.alraad.feature.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.alraad.feature.player.impl.HlsAudioCompanionDataSourceFactory
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Probe order of the audio companion: captured siblings first, guessed master names last. */
@RunWith(RobolectricTestRunner::class)
class HlsAudioCompanionDataSourceTest {
    private val directory = "https://cdn.example/v/"
    private val videoUrl = directory + "chunklist_hls1080p.m3u8?t=1"
    private val audioUrl = directory + "chunklist_audio0.m3u8?t=1"
    private val masterUrl = directory + "playlist-hls.m3u8?t=1"
    private val videoPlaylist = "#EXTM3U\n#EXTINF:6,\nseg1.ts\n#EXTINF:6,\nseg2.ts\n"
    private val audioPlaylist = "#EXTM3U\n#EXTINF:6,\nseg1.aac\n#EXTINF:6,\nseg2.aac\n"
    private val master =
        listOf(
            "#EXTM3U",
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"en\",DEFAULT=YES,URI=\"chunklist_audio0.m3u8\"",
            "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO=\"aud\"",
            "chunklist_hls1080p.m3u8",
        ).joinToString("\n")

    @Test
    fun `captured audio sibling pairs the stream without probing guessed master names`() {
        val payloads = mapOf(videoUrl to videoPlaylist, audioUrl to audioPlaylist)
        val opened = mutableListOf<String>()

        val merged = openAndRead(videoUrl, listOf(audioUrl), payloads, opened)

        assertTrue(merged.contains("GROUP-ID=\"alraad-audio\""))
        assertTrue(merged.contains(videoUrl))
        assertEquals(listOf(videoUrl, audioUrl), opened)
    }

    @Test
    fun `captured master supplies the audio rendition and real variant attributes`() {
        val payloads = mapOf(videoUrl to videoPlaylist, masterUrl to master)
        val opened = mutableListOf<String>()

        val merged = openAndRead(videoUrl, listOf(masterUrl), payloads, opened)

        assertTrue(merged.contains("TYPE=AUDIO"))
        assertTrue(merged.contains("RESOLUTION=1920x1080"))
        assertEquals(listOf(videoUrl, masterUrl), opened)
    }

    @Test
    fun `captured master keeps every variant so quality can switch`() {
        val twoVariant =
            master + "\n#EXT-X-STREAM-INF:BANDWIDTH=1000000,AUDIO=\"aud\"\nchunklist_hls480p.m3u8"
        val payloads = mapOf(videoUrl to videoPlaylist, masterUrl to twoVariant)
        val opened = mutableListOf<String>()

        val merged = openAndRead(videoUrl, listOf(masterUrl), payloads, opened)

        assertTrue(merged.contains("chunklist_hls480p.m3u8"))
        assertTrue(merged.contains("RESOLUTION=1920x1080"))
        assertTrue(merged.contains(videoUrl))
        assertEquals(listOf(videoUrl, masterUrl), opened)
    }

    @Test
    fun `without captured siblings the usual master names are probed`() {
        val guessed = directory + "playlist.m3u8?t=1"
        val payloads = mapOf(videoUrl to videoPlaylist, guessed to master)
        val opened = mutableListOf<String>()

        val merged = openAndRead(videoUrl, emptyList(), payloads, opened)

        assertTrue(merged.contains("TYPE=AUDIO"))
        assertTrue(opened.contains(guessed))
    }

    private fun openAndRead(
        selected: String,
        siblings: List<String>,
        payloads: Map<String, String>,
        opened: MutableList<String>,
    ): String {
        val factory =
            HlsAudioCompanionDataSourceFactory(
                RecordingFactory(payloads, opened),
                selected,
                siblings,
                null,
            )
        val spec = DataSpec.Builder().setUri(selected).build()
        return DataSourceInputStream(factory.createDataSource(), spec).use { String(it.readBytes()) }
    }

    /** Serves [payloads] by exact URL, records every opened URL; unknown URLs act as HTTP failures. */
    private class RecordingFactory(
        private val payloads: Map<String, String>,
        private val opened: MutableList<String>,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            object : DataSource {
                private var data: ByteArray = ByteArray(0)
                private var position = 0

                override fun open(dataSpec: DataSpec): Long {
                    val url = dataSpec.uri.toString()
                    opened.add(url)
                    val text = payloads[url] ?: throw IOException("unexpected URL: $url")
                    data = text.toByteArray(Charsets.UTF_8)
                    position = 0
                    return data.size.toLong()
                }

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    val remaining = data.size - position
                    if (remaining == 0) return -1
                    val count = minOf(length, remaining)
                    System.arraycopy(data, position, buffer, offset, count)
                    position += count
                    return count
                }

                override fun addTransferListener(transferListener: TransferListener) = Unit

                override fun getUri(): Uri? = null

                override fun close() = Unit
            }
    }
}

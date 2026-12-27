// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import java.io.File
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkycamDownloadTest {
    @get:Rule val cache = TemporaryFolder()
    private val directory get() = File(cache.root, "skycam")
    private val url = "https://192.168.1.100:9420/clip/" + "x".repeat(43) + ".mp4"
    private val mp4 = ByteArray(70_000).also { "ftyp".toByteArray().copyInto(it, 4) }

    private fun response(
        status: Int = 200,
        mime: String = "video/mp4",
        size: Long = mp4.size.toLong(),
        data: ByteArray = mp4,
        onRead: () -> Unit = {},
    ): Call {
        val body = object : ResponseBody() {
            private val buffer = Buffer().write(data)
            override fun contentLength() = size
            override fun contentType() = mime.toMediaType()
            override fun source(): BufferedSource {
                onRead()
                return buffer
            }
        }
        return OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("test")
                .body(body)
                .build()
        }.build().newCall(Request.Builder().url(url).build())
    }

    private fun failure(call: () -> Call): IOException {
        val error = assertThrows(IOException::class.java) {
            runBlocking { cacheSkycamClip(cache.root, call) }
        }
        assertTrue(directory.listFiles().isNullOrEmpty())
        assertFalse(error.message.orEmpty().contains(url))
        assertNull(error.cause)
        return error
    }

    @Test
    fun `each view owns a separate temporary MP4 with no link in its filename`() = runBlocking {
        val first = cacheSkycamClip(cache.root) { response() }
        val second = cacheSkycamClip(cache.root) { response() }
        assertNotEquals(first, second)
        assertEquals(directory, first.parentFile)
        assertEquals("mp4", first.extension)
        assertFalse(first.name.contains("x".repeat(43)))
        assertArrayEquals(mp4, first.readBytes())
        assertArrayEquals(mp4, second.readBytes())
    }

    @Test
    fun `untrusted input never creates a cache file`() {
        assertThrows(IOException::class.java) {
            runBlocking { loadSkycamClip(cache.root, "$url?other") }
        }
        assertFalse(directory.exists())
    }

    @Test
    fun `rejects redirects wrong type bad signature and invalid sizes without leftovers`() {
        failure { response(status = 302) }
        failure { response(mime = "text/html") }
        failure { response(data = ByteArray(mp4.size)) }
        failure { response(size = -1) }
        failure { response(size = 23) }
        failure { response(size = 96L * 1024 * 1024 + 1) }
        failure { response(size = mp4.size - 1L) }
        failure { response(size = mp4.size + 1L) }
    }

    @Test
    fun `expired TLS and transport failures are sanitized`() {
        assertTrue(failure { response(status = 404) }.message.orEmpty().contains("expired"))
        assertTrue(failure { throw SSLHandshakeException(url) }.message.orEmpty().contains("certificate"))
        failure { response(onRead = { throw IOException(url) }) }
    }

    @Test
    fun `cancelling the view cancels the call and removes the unfinished clip`() = runBlocking {
        lateinit var call: Call
        val download = launch {
            val job = coroutineContext.job
            call = response(onRead = { job.cancel() })
            cacheSkycamClip(cache.root) { call }
        }
        download.join()
        assertTrue(download.isCancelled)
        assertTrue(call.isCanceled())
        assertTrue(directory.listFiles().isNullOrEmpty())
    }
}

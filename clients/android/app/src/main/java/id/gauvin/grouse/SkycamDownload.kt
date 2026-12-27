// SPDX-License-Identifier: AGPL-3.0-or-later

package id.gauvin.grouse

import java.io.File
import java.io.IOException
import java.net.Proxy
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

private const val MAX_CLIP_BYTES = 96L * 1024 * 1024
private const val UNAVAILABLE = "Could not load this clip. Check your home network and try again."

// Hydrogen uses a self-signed leaf. This pin applies only to clip requests, and OkHttp
// still checks the certificate's IP address against the approved URL.
private object SkycamTrust : X509TrustManager {
    private const val LEAF_SHA256 = "cffa9412ee32b874fd276d238667211161a45e5e676ea4700a5c1895b67958dc"

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException()
        leaf.checkValidity()
        if (leaf.encoded.toByteString().sha256().hex() != LEAF_SHA256) throw CertificateException()
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
        throw CertificateException()
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

private val skycamClient by lazy {
    val tls = SSLContext.getInstance("TLS").apply {
        init(emptyArray(), arrayOf(SkycamTrust), null)
    }
    OkHttpClient.Builder()
        .sslSocketFactory(tls.socketFactory, SkycamTrust)
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
}

internal suspend fun loadSkycamClip(cacheDir: File, url: String): File {
    if (!isSkycamClipUrl(url)) throw IOException(UNAVAILABLE)
    return cacheSkycamClip(cacheDir) {
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").build()
        skycamClient.newCall(request)
    }
}

private class ExpiredClip : IOException("This SkyCam link has expired. Ask Goose for a fresh clip.")

internal suspend fun cacheSkycamClip(cacheDir: File, newCall: () -> Call): File {
    // The caller can be cancelled after the last write but before Dispatchers.IO
    // hands the file back. Keep ownership until that handoff completes.
    var pending: File? = null
    try {
        val clip = withContext(Dispatchers.IO) {
            val call = newCall()
            suspendCancellableCoroutine<File> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                continuation.resumeWith(runCatching {
                    call.execute().use { response ->
                        if (response.code == 404) throw ExpiredClip()
                        val directory = File(cacheDir, "skycam")
                        directory.mkdirs()
                        val file = File.createTempFile("clip-", ".mp4", directory)
                        pending = file
                        response.writeClip(file)
                        file
                    }
                })
            }
        }
        pending = null
        return clip
    } catch (error: Exception) {
        currentCoroutineContext().ensureActive()
        throw when (error) {
            is ExpiredClip -> error
            is SSLHandshakeException, is SSLPeerUnverifiedException ->
                IOException("Could not verify the SkyCam certificate.")
            else -> IOException(UNAVAILABLE)
        }
    } finally {
        pending?.delete()
    }
}

private fun Response.writeClip(file: File) {
    val video = body ?: throw IOException()
    val size = video.contentLength()
    if (code != 200 || video.contentType()?.toString() != "video/mp4" || size !in 24L..MAX_CLIP_BYTES) {
        throw IOException()
    }
    val source = video.source()
    if (!source.rangeEquals(4L, "ftyp".encodeUtf8())) throw IOException()
    file.outputStream().use { output ->
        val buffer = ByteArray(64 * 1024)
        var remaining = size
        while (true) {
            val count = source.read(buffer)
            if (count == -1) break
            remaining -= count
            if (remaining < 0) throw IOException()
            output.write(buffer, 0, count)
        }
        if (remaining != 0L) throw IOException()
    }
}

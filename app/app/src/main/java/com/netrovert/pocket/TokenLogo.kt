package com.netrovert.pocket

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 1.4.2: small round token logo in the 38 dp circle that used to show two-letter initials.
 * The initials stay underneath as the placeholder while loading and as the fallback when there is no URL or the load fails.
 * In-house loader on the OkHttp already in the app: memory cache (LruCache) + disk cache (app cache dir), downscaled to 96 px.
 */
object LogoLoader {
    private const val PX = 96
    private const val DISK_MAX_BYTES = 8L * 1024 * 1024
    private val mem = object : LruCache<String, ImageBitmap>(3 * 1024 * 1024) {
        override fun sizeOf(key: String, v: ImageBitmap) = v.width * v.height * 4
    }
    private val failed = HashMap<String, Long>()          // url -> time of last failure (retry after 10 min)
    private val gate = Semaphore(4)
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    }

    fun cached(url: String): ImageBitmap? = mem.get(url)

    suspend fun load(ctx: Context, url: String): ImageBitmap? {
        mem.get(url)?.let { return it }
        synchronized(failed) { failed[url]?.let { if (System.currentTimeMillis() - it < 10 * 60_000L) return null } }
        return gate.withPermit {
            mem.get(url)?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                val img = runCatching {
                    val dir = File(ctx.cacheDir, "logos").apply { mkdirs() }
                    val f = File(dir, sha(url))
                    var bytes: ByteArray? = if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7 * 86_400_000L) f.readBytes() else null
                    var bmp = bytes?.let { decode(it) }
                    if (bmp == null) {
                        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                            if (!r.isSuccessful) return@use
                            val b = r.body ?: return@use
                            if (b.contentLength() > 3_000_000L) return@use
                            bytes = b.bytes()
                        }
                        bmp = bytes?.let { decode(it) }
                        if (bmp != null) { f.writeBytes(bytes!!); trim(dir) }
                    }
                    bmp?.asImageBitmap()
                }.getOrNull()
                if (img != null) mem.put(url, img) else synchronized(failed) { failed[url] = System.currentTimeMillis() }
                img
            }
        }
    }

    /** Decodes downscaled so the longest side is about PX (logos are small circles). */
    internal fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= PX) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun trim(dir: File) {
        val fs = dir.listFiles() ?: return
        var total = fs.sumOf { it.length() }
        if (total <= DISK_MAX_BYTES) return
        for (f in fs.sortedBy { it.lastModified() }) { if (total <= DISK_MAX_BYTES) break; total -= f.length(); f.delete() }
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

@Composable
fun TokenLogo(symbol: String, url: String?) {
    val ctx = LocalContext.current.applicationContext
    var img by remember(url) { mutableStateOf(url?.let { LogoLoader.cached(it) }) }
    LaunchedEffect(url) { if (url != null && img == null) img = LogoLoader.load(ctx, url) }
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(50)).background(C.card2), contentAlignment = Alignment.Center) {
        Text(symbol.take(2).uppercase(), color = C.orange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        img?.let { Image(it, null, Modifier.fillMaxSize().clip(RoundedCornerShape(50)), contentScale = ContentScale.Crop) }
    }
}

package watch.katsodi.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import watch.katsodi.app.data.api.ApiClient
import watch.katsodi.app.data.api.ApiPath
import watch.katsodi.app.domain.ApiResult
import watch.katsodi.app.domain.ImageRules
import java.io.ByteArrayOutputStream

/**
 * Chat pictures and profile media: fetched with the bearer token, decoded
 * off the main thread with size limits, kept in memory only (never on disk).
 */
class PrivateImages(private val api: ApiClient) {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val missing = HashSet<String>()

    fun cached(key: String): ImageBitmap? = cache.get(key)

    fun isMissing(key: String) = synchronized(missing) { key in missing }

    suspend fun chatImage(messageId: String, maxSide: Int = 1600) = load(ApiPath.of("chat-images", messageId), maxSide)

    suspend fun avatar(userId: String) = load(ApiPath.of("profile-media", userId, "avatar"), 256)

    suspend fun banner(userId: String) = load(ApiPath.of("profile-media", userId, "banner"), 1600)

    private suspend fun load(path: ApiPath, maxSide: Int): ImageBitmap? {
        val key = path.value
        cache.get(key)?.let { return it }
        if (isMissing(key)) return null
        val bytes = when (val result = api.getBytes(path)) {
            is ApiResult.Ok -> result.value
            is ApiResult.Failed -> {
                if (result.error.status == 404) synchronized(missing) { missing.add(key) }
                return null
            }
        }
        val bitmap = withContext(Dispatchers.Default) { decode(bytes, maxSide) } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    fun clear() {
        cache.evictAll()
        synchronized(missing) { missing.clear() }
    }

    companion object {
        /** Malformed or oversized pictures fail closed. */
        fun decode(bytes: ByteArray, maxSide: Int): ImageBitmap? {
            if (ImageRules.contentType(bytes) == null) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            if (bounds.outWidth > ImageRules.MAX_SIDE * 4 || bounds.outHeight > ImageRules.MAX_SIDE * 4) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > minOf(maxSide, ImageRules.MAX_SIDE)) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }
    }
}

/** A picture the user picked, ready to send. */
class PreparedImage(val bytes: ByteArray, val contentType: String, val width: Int, val height: Int)

object ImagePrep {
    /**
     * Reads a picked picture, checks its first bytes, and re-encodes it as
     * JPEG (which drops EXIF, including location) small enough for [maxBytes].
     * Null when it is not a JPEG, PNG or WebP picture or cannot be decoded.
     */
    suspend fun forUpload(context: Context, uri: Uri, maxBytes: Int, maxSide: Int = 2048): PreparedImage? =
        withContext(Dispatchers.IO) {
            val original = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > 32 * 1024 * 1024) return@withContext null
                }
                out.toByteArray()
            } ?: return@withContext null
            if (ImageRules.contentType(original) == null) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(original, 0, original.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@withContext null
            val scale = minOf(1.0, maxSide.toDouble() / maxOf(decoded.width, decoded.height))
            val bitmap = if (scale < 1.0) {
                Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true)
            } else {
                decoded
            }
            var quality = 88
            var encoded: ByteArray
            do {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                encoded = out.toByteArray()
                quality -= 12
            } while (encoded.size > maxBytes && quality >= 40)
            if (encoded.size > maxBytes) return@withContext null
            PreparedImage(encoded, "image/jpeg", bitmap.width, bitmap.height)
        }
}

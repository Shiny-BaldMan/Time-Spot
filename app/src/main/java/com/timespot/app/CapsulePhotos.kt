package com.timespot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Shared rules for capsule photos: how many, how big, and where they are stored. */
object CapsulePhotos {
    const val MAX_PHOTOS = 5
    const val MAX_EDGE = 1600
    const val JPEG_QUALITY = 80
    const val MAX_BYTES = 5L * 1024 * 1024

    /** Size after shrinking so the longer edge is at most [maxEdge]. Smaller images are unchanged. */
    fun scaledSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest
        return (width * scale).roundToInt() to (height * scale).roundToInt()
    }

    /** Largest power-of-two decode sample size that still keeps the longer edge at least [maxEdge]. */
    fun sampleSizeFor(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Int {
        val longest = max(width, height)
        var sample = 1
        while (longest / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    fun storagePath(ownerUid: String, capsuleId: String, index: Int): String {
        require(index in 0 until MAX_PHOTOS) { "사진은 최대 ${MAX_PHOTOS}장까지예요." }
        return "capsules/$ownerUid/$capsuleId/$index.jpg"
    }

    /** Keeps only as many newly picked items as there is room for; the flag says whether any were dropped. */
    fun <T> acceptPicked(currentCount: Int, picked: List<T>): Pair<List<T>, Boolean> {
        val room = (MAX_PHOTOS - currentCount).coerceAtLeast(0)
        return picked.take(room) to (picked.size > room)
    }

    /**
     * Reads `photoPaths` defensively: older capsules have none, and anything that is not one of
     * this capsule's own photo paths (empty, foreign, out of range) is dropped.
     */
    fun photoPathsFrom(raw: Any?, ownerUid: String, capsuleId: String): List<String> {
        val allowed = (0 until MAX_PHOTOS).map { storagePath(ownerUid, capsuleId, it) }.toSet()
        return (raw as? List<*>)?.filterIsInstance<String>()?.filter { it in allowed }?.distinct()?.take(MAX_PHOTOS)
            ?: emptyList()
    }

    /** Decodes [uri], applies EXIF rotation, shrinks to [MAX_EDGE] and encodes as JPEG. */
    fun compress(context: Context, uri: Uri): ByteArray {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("사진을 읽을 수 없어요.")
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight) }
        val decoded = resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException("사진을 읽을 수 없어요.")
        val rotation = resolver.openInputStream(uri).use { stream ->
            if (stream == null) 0 else ExifInterface(stream).rotationDegrees
        }
        val (targetW, targetH) = scaledSize(decoded.width, decoded.height)
        val matrix = Matrix().apply {
            postScale(targetW.toFloat() / decoded.width, targetH.toFloat() / decoded.height)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val output = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        return ByteArrayOutputStream().use { bytes ->
            output.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bytes)
            if (output !== decoded) output.recycle()
            decoded.recycle()
            bytes.toByteArray()
        }
    }
}

package com.timespot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import java.util.concurrent.Executor

/**
 * Compose-screen photo picking: the "+ 사진 추가 (n/5)" button plus a row of removable thumbnails.
 * The caller owns the button (so it keeps the app's button style) and launches the picker.
 */
class PhotoPickerRow(
    private val context: Context,
    private val addButton: MaterialButton,
    /** Thumbnails are decoded here: picker items can be large or even cloud-backed. */
    private val decoder: Executor
) {
    val uris = mutableListOf<Uri>()
    private val thumbnails = HashMap<Uri, Bitmap?>()
    private val loading = HashSet<Uri>()
    private val main = Handler(Looper.getMainLooper())
    private val thumbs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    val view: HorizontalScrollView = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(thumbs)
    }

    init { render() }

    /** Adds what fits; returns true when some picks were dropped because the capsule is full. */
    fun add(picked: List<Uri>): Boolean {
        val (kept, trimmed) = CapsulePhotos.acceptPicked(uris.size, picked)
        uris.addAll(kept)
        render()
        return trimmed
    }

    fun setEnabled(enabled: Boolean) {
        setAddEnabled(enabled && uris.size < CapsulePhotos.MAX_PHOTOS)
        for (i in 0 until thumbs.childCount) (thumbs.getChildAt(i) as FrameLayout).getChildAt(1).isEnabled = enabled
    }

    /** The app's buttons use a fixed text color, so dim the whole button to show it is off. */
    private fun setAddEnabled(enabled: Boolean) {
        addButton.isEnabled = enabled
        addButton.alpha = if (enabled) 1f else 0.45f
    }

    private fun render() {
        addButton.text = "+ 사진 추가 (${uris.size}/${CapsulePhotos.MAX_PHOTOS})"
        setAddEnabled(uris.size < CapsulePhotos.MAX_PHOTOS)
        thumbs.removeAllViews()
        view.visibility = if (uris.isEmpty()) View.GONE else View.VISIBLE
        val size = context.dp(72)
        uris.forEachIndexed { index, uri ->
            val frame = FrameLayout(context)
            frame.addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    setColor(context.getColor(R.color.spot_border))
                    cornerRadius = context.dp(12).toFloat()
                }
                clipToOutline = true
                setImageBitmap(thumbnails[uri])
                contentDescription = "선택한 사진 ${index + 1}"
            }, FrameLayout.LayoutParams(size, size))
            frame.addView(TextView(context).apply {
                text = "✕"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(170, 0, 0, 0))
                }
                contentDescription = "사진 ${index + 1} 빼기"
                setOnClickListener {
                    uris.removeAt(index)
                    render()
                }
            }, FrameLayout.LayoutParams(context.dp(24), context.dp(24), Gravity.TOP or Gravity.END).apply {
                setMargins(0, context.dp(4), context.dp(4), 0)
            })
            thumbs.addView(frame, LinearLayout.LayoutParams(size, size).apply { marginEnd = context.dp(8) })
            if (uri !in thumbnails && loading.add(uri)) {
                decoder.execute {
                    val bitmap = thumbnail(uri, size)
                    main.post {
                        loading.remove(uri)
                        thumbnails[uri] = bitmap
                        if (uri in uris) render()
                    }
                }
            }
        }
    }

    private fun thumbnail(uri: Uri, edge: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = CapsulePhotos.sampleSizeFor(bounds.outWidth, bounds.outHeight, edge)
        }
        val bitmap = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: return@runCatching null
        val rotation = context.contentResolver.openInputStream(uri).use { stream ->
            if (stream == null) 0 else androidx.exifinterface.media.ExifInterface(stream).rotationDegrees
        }
        if (rotation == 0) bitmap
        else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
            android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }.getOrNull()
}

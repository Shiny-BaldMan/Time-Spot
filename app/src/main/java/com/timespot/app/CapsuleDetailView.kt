package com.timespot.app

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.text.SimpleDateFormat
import java.util.Locale

/** Everything the detail screen shows, for both trial (local) and signed-in (cloud) capsules. */
data class CapsuleDetail(
    val title: String,
    /** Nickname of the friend who shared it; null for my own capsule. */
    val sharedBy: String?,
    val place: String,
    val content: String,
    val opensAtMillis: Long,
    val createdAtMillis: Long?,
    /** Storage paths (cloud) or absolute file paths (trial). */
    val photoRefs: List<String>,
    val isOwn: Boolean
)

/** Loads one photo's bytes; calls [done] on the main thread with null on failure. */
fun interface PhotoLoader {
    fun load(ref: String, done: (ByteArray?) -> Unit)
}

object CapsuleDetailText {
    fun metaLine(createdAt: Long?, opensAt: Long): String {
        val day = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA)
        val minute = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREA)
        val opened = "${minute.format(opensAt)} 열림"
        return if (createdAt == null) opened else "${day.format(createdAt)} 묻음 · $opened"
    }

    fun sharedChip(nickname: String) = "${nickname}님이 공유한 캡슐"

    fun lockedPhotoHint(count: Int, isOwn: Boolean): String? =
        if (count > 0 && isOwn) "사진 ${count}장이 함께 잠겨 있어요" else null

    fun pageLabel(index: Int, total: Int) = "${index + 1}/$total"

    /** A locked capsule never requests its photos; friends' reads would be refused anyway. */
    fun photosToLoad(detail: CapsuleDetail, now: Long): List<String> =
        if (detail.opensAtMillis > now) emptyList() else detail.photoRefs
}

/** Draws an opened capsule into [body]: chip, title, place, dates, photos, then the story card. */
fun renderOpenDetail(activity: AppCompatActivity, body: LinearLayout, detail: CapsuleDetail, loader: PhotoLoader) {
    val ink = activity.getColor(R.color.spot_ink)
    val muted = activity.getColor(R.color.spot_muted)

    detail.sharedBy?.let { nickname ->
        body.addView(TextView(activity).apply {
            text = CapsuleDetailText.sharedChip(nickname)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(activity.getColor(R.color.spot_accent))
            setPadding(activity.dp(12), activity.dp(6), activity.dp(12), activity.dp(6))
            background = GradientDrawable().apply {
                setColor(activity.getColor(R.color.spot_open_soft))
                cornerRadius = activity.dp(20).toFloat()
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = activity.dp(4); bottomMargin = activity.dp(10) })
    }
    body.addView(TextView(activity).apply {
        text = detail.title
        textSize = 26f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ink)
    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(10) })
    if (detail.place.isNotBlank()) body.addView(TextView(activity).apply {
        text = "📍 ${detail.place}"
        textSize = 16f
        setTextColor(ink)
    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(4) })
    body.addView(TextView(activity).apply {
        text = "🗓 ${CapsuleDetailText.metaLine(detail.createdAtMillis, detail.opensAtMillis)}"
        textSize = 14f
        setTextColor(muted)
    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(18) })

    val refs = CapsuleDetailText.photosToLoad(detail, System.currentTimeMillis())
    if (refs.isNotEmpty()) addPhotoPager(activity, body, refs, loader)

    body.addView(LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(activity.dp(18), activity.dp(16), activity.dp(18), activity.dp(18))
        background = GradientDrawable().apply {
            setColor(activity.getColor(R.color.spot_surface))
            setStroke(activity.dp(1), activity.getColor(R.color.spot_border))
            cornerRadius = activity.dp(14).toFloat()
        }
        addView(TextView(activity).apply {
            text = "남긴 이야기"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(muted)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(8) })
        addView(TextView(activity).apply {
            text = detail.content
            textSize = 17f
            setTextColor(ink)
            setLineSpacing(0f, 1.4f)
            setTextIsSelectable(true)
        })
    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = activity.dp(12) })
}

/** Photos of one opened capsule, shared by the inline pager and the full-screen viewer as they load. */
class PhotoSet(size: Int) {
    val bitmaps = arrayOfNulls<Bitmap>(size)
    val failed = BooleanArray(size)
    val adapters = mutableListOf<RecyclerView.Adapter<*>>()
    val size get() = bitmaps.size
    fun changed(index: Int) = adapters.forEach { it.notifyItemChanged(index) }
}

private fun addPhotoPager(activity: AppCompatActivity, body: LinearLayout, refs: List<String>, loader: PhotoLoader) {
    val photos = PhotoSet(refs.size)
    val adapter = PhotoAdapter(photos, fit = false) { index -> showPhotoViewer(activity, photos, index) }
    photos.adapters.add(adapter)
    val pager = ViewPager2(activity).apply {
        this.adapter = adapter
        background = GradientDrawable().apply {
            setColor(activity.getColor(R.color.spot_border))
            cornerRadius = activity.dp(14).toFloat()
        }
        clipToOutline = true
    }
    body.addView(pager, LinearLayout.LayoutParams(-1, activity.dp(240)))
    // 4:3, measured from the real width once laid out.
    pager.post { pager.layoutParams = pager.layoutParams.apply { height = pager.width * 3 / 4 } }

    val indicator = TextView(activity).apply {
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(activity.getColor(R.color.spot_muted))
        visibility = if (refs.size > 1) View.VISIBLE else View.GONE
    }
    fun showPage(index: Int) {
        val dots = (0 until refs.size).joinToString(" ") { if (it == index) "●" else "○" }
        indicator.text = "$dots   ${CapsuleDetailText.pageLabel(index, refs.size)}"
    }
    showPage(0)
    pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) = showPage(position)
    })
    body.addView(indicator, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(8) })
    body.addView(View(activity), LinearLayout.LayoutParams(-1, activity.dp(14)))

    val edge = activity.resources.displayMetrics.widthPixels
    refs.forEachIndexed { index, ref ->
        loader.load(ref) { bytes ->
            if (activity.isFinishing || activity.isDestroyed) return@load
            photos.bitmaps[index] = bytes?.let { decodeForWidth(it, edge) }
            photos.failed[index] = photos.bitmaps[index] == null
            photos.changed(index)
        }
    }
}

private fun decodeForWidth(bytes: ByteArray, edge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = CapsulePhotos.sampleSizeFor(bounds.outWidth, bounds.outHeight, edge) }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** Full-screen photo viewer: black background, swipe between photos, close button. */
fun showPhotoViewer(activity: AppCompatActivity, photos: PhotoSet, start: Int) {
    val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    val bitmaps = photos.bitmaps
    val label = TextView(activity).apply {
        textSize = 14f
        setTextColor(Color.WHITE)
        text = CapsuleDetailText.pageLabel(start, bitmaps.size)
        visibility = if (bitmaps.size > 1) View.VISIBLE else View.GONE
    }
    val pager = ViewPager2(activity).apply {
        adapter = PhotoAdapter(photos, fit = true) { }.also { live -> photos.adapters.add(live) }
        setCurrentItem(start, false)
        registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) { label.text = CapsuleDetailText.pageLabel(position, bitmaps.size) }
        })
    }
    val root = FrameLayout(activity).apply {
        setBackgroundColor(Color.BLACK)
        addView(pager, FrameLayout.LayoutParams(-1, -1))
        addView(label, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(activity.dp(20), activity.dp(48), 0, 0)
        })
        addView(TextView(activity).apply {
            text = "✕ 닫기"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(activity.dp(16), activity.dp(10), activity.dp(16), activity.dp(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(120, 255, 255, 255))
                cornerRadius = activity.dp(20).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(0, activity.dp(40), activity.dp(16), 0)
        })
    }
    dialog.setOnDismissListener { photos.adapters.remove(pager.adapter) }
    dialog.setContentView(root)
    dialog.show()
}

private class PhotoAdapter(
    private val photos: PhotoSet,
    private val fit: Boolean,
    private val onTap: (Int) -> Unit
) : RecyclerView.Adapter<PhotoAdapter.Holder>() {
    class Holder(val frame: FrameLayout, val image: ImageView, val status: TextView) : RecyclerView.ViewHolder(frame)

    override fun getItemCount() = photos.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context: Context = parent.context
        val image = ImageView(context).apply {
            scaleType = if (fit) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        }
        val status = TextView(context).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(if (fit) Color.LTGRAY else context.getColor(R.color.spot_muted))
        }
        val frame = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(-1, -1)
            addView(image, FrameLayout.LayoutParams(-1, -1))
            addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        return Holder(frame, image, status)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val bitmap = photos.bitmaps[position]
        holder.image.setImageBitmap(bitmap)
        holder.image.contentDescription = "캡슐 사진 ${position + 1}"
        holder.status.visibility = if (bitmap == null) View.VISIBLE else View.GONE
        holder.status.text = if (photos.failed[position]) "사진을 불러오지 못했어요" else "사진을 불러오는 중…"
        holder.frame.setOnClickListener { if (bitmap != null) onTap(position) }
    }
}

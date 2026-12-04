package com.timespot.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.text.SimpleDateFormat

/** Converts dp to pixels. */
fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

/** One capsule as shown in the list, whatever its source (local preview or Firestore). */
class CapsuleCard(
    val title: String,
    val owner: String?,
    val place: String,
    val opensAt: Long,
    val open: () -> Unit,
    val delete: (() -> Unit)?
)

/** "D-3", "2시간 5분 남음", "12분 남음". */
fun remainingText(millis: Long): String {
    val minutes = (millis + 59_999) / 60_000
    val hours = minutes / 60
    val days = hours / 24
    return when {
        days >= 1 -> "D-$days"
        hours >= 1 -> "${hours}시간 ${minutes % 60}분 남음"
        else -> "${minutes}분 남음"
    }
}

/** Loading / empty / error placeholder for the capsule list. */
fun Context.renderCapsuleListState(container: LinearLayout, message: String, loading: Boolean = false) {
    val ctx = this
    container.removeAllViews()
    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(ctx.dp(16), ctx.dp(48), ctx.dp(16), ctx.dp(48))
    }
    if (loading) {
        box.addView(ProgressBar(ctx).apply {
            indeterminateTintList = ColorStateList.valueOf(ctx.getColor(R.color.spot_accent))
        }, LinearLayout.LayoutParams(ctx.dp(36), ctx.dp(36)).apply { bottomMargin = ctx.dp(14) })
    } else {
        box.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_capsule)
            alpha = 0.45f
            contentDescription = null
        }, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)).apply { bottomMargin = ctx.dp(14) })
    }
    box.addView(TextView(ctx).apply {
        text = message
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(ctx.getColor(R.color.spot_muted))
    })
    container.addView(box, LinearLayout.LayoutParams(-1, -2))
}

/** Renders cards split into "열람 가능" and "기다리는 중" sections. */
fun Context.renderCapsuleCards(container: LinearLayout, cards: List<CapsuleCard>, dates: SimpleDateFormat) {
    val ctx = this
    container.removeAllViews()
    if (cards.isEmpty()) {
        renderCapsuleListState(container, "캡슐이 없습니다.\n첫 번째 기억을 묻어 보세요.")
        return
    }
    val now = System.currentTimeMillis()
    val (opened, locked) = cards.partition { it.opensAt <= now }
    fun section(title: String, items: List<CapsuleCard>) {
        if (items.isEmpty()) return
        container.addView(TextView(ctx).apply {
            text = "$title  ${items.size}"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ctx.getColor(R.color.spot_muted))
            setPadding(ctx.dp(2), ctx.dp(14), 0, ctx.dp(8))
        })
        items.forEach {
            container.addView(capsuleCardView(it, now, dates),
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ctx.dp(10) })
        }
    }
    section("열람 가능", opened.sortedByDescending { it.opensAt })
    section("기다리는 중", locked.sortedBy { it.opensAt })
}

private fun Context.capsuleCardView(card: CapsuleCard, now: Long, dates: SimpleDateFormat): View {
    val ctx = this
    val isOpen = card.opensAt <= now
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(10), ctx.dp(14))
        background = GradientDrawable().apply {
            setColor(ctx.getColor(R.color.spot_surface))
            setStroke(ctx.dp(1), ctx.getColor(if (isOpen) R.color.spot_accent else R.color.spot_border))
            cornerRadius = ctx.dp(16).toFloat()
        }
        isClickable = true
        isFocusable = true
        foreground = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).run {
            getDrawable(0).also { recycle() }
        }
        setOnClickListener { card.open() }
    }

    val top = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    top.addView(TextView(ctx).apply {
        text = if (isOpen) "열람 가능" else "잠김"
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ctx.getColor(if (isOpen) R.color.spot_accent else R.color.spot_muted))
        setPadding(ctx.dp(10), ctx.dp(4), ctx.dp(10), ctx.dp(4))
        background = GradientDrawable().apply {
            setColor(ctx.getColor(if (isOpen) R.color.spot_open_soft else R.color.spot_nav_indicator))
            cornerRadius = ctx.dp(99).toFloat()
        }
    })
    top.addView(TextView(ctx).apply {
        text = if (isOpen) "" else remainingText(card.opensAt - now)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ctx.getColor(R.color.spot_ink))
        setPadding(ctx.dp(10), 0, 0, 0)
    }, LinearLayout.LayoutParams(0, -2, 1f))
    val delete = card.delete
    if (delete != null) {
        top.addView(ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_friend_delete)
            imageTintList = ColorStateList.valueOf(ctx.getColor(R.color.spot_muted))
            contentDescription = "캡슐 삭제"
            background = null
            setPadding(ctx.dp(8), ctx.dp(8), ctx.dp(8), ctx.dp(8))
            setOnClickListener { delete() }
        }, LinearLayout.LayoutParams(ctx.dp(40), ctx.dp(40)))
    } else {
        top.addView(View(ctx), LinearLayout.LayoutParams(0, ctx.dp(40)))
    }
    root.addView(top, LinearLayout.LayoutParams(-1, -2))

    root.addView(TextView(ctx).apply {
        text = card.title
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ctx.getColor(R.color.spot_ink))
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, ctx.dp(6), ctx.dp(6), 0)
    })
    card.owner?.let { owner ->
        root.addView(TextView(ctx).apply {
            text = "${owner}님이 공유한 캡슐"
            textSize = 13f
            setTextColor(ctx.getColor(R.color.spot_accent))
            setPadding(0, ctx.dp(2), 0, 0)
        })
    }
    root.addView(View(ctx).apply { setBackgroundColor(ctx.getColor(R.color.spot_border)) },
        LinearLayout.LayoutParams(-1, ctx.dp(1)).apply {
            topMargin = ctx.dp(12); bottomMargin = ctx.dp(10); marginEnd = ctx.dp(6)
        })
    fun meta(name: String, value: String) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(TextView(ctx).apply {
            text = name
            textSize = 13f
            setTextColor(ctx.getColor(R.color.spot_muted))
        }, LinearLayout.LayoutParams(ctx.dp(56), -2))
        addView(TextView(ctx).apply {
            text = value
            textSize = 14f
            setTextColor(ctx.getColor(R.color.spot_ink))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setPadding(0, ctx.dp(2), ctx.dp(6), ctx.dp(2))
    }
    root.addView(meta("장소", card.place.ifBlank { "-" }))
    root.addView(meta("열람일", dates.format(card.opensAt)))
    return root
}

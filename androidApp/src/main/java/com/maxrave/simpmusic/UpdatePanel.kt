package com.maxrave.simpmusic

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

internal class UpdatePanel(private val activity: MainActivity, onLater: () -> Unit) {
    private val message = TextView(activity)
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val action = Button(activity)
    private val content = LinearLayout(activity)
    private var onDismiss: (() -> Unit)? = null

    val isShowing: Boolean get() = content.parent != null

    init {
        val context = activity
        val spacing = (24 * context.resources.displayMetrics.density).toInt()
        content.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(spacing, spacing, spacing, spacing)
            isClickable = true
            elevation = spacing.toFloat()
        }
        val surface = TypedValue()
        context.theme.resolveAttribute(android.R.attr.colorBackground, surface, true)
        content.background = GradientDrawable().apply {
            setColor(surface.data)
            cornerRadii = floatArrayOf(28f, 28f, 28f, 28f, 0f, 0f, 0f, 0f)
        }
        content.addView(TextView(context).apply {
            setText(R.string.ag_update_title)
            textSize = 22f
            setPadding(0, 0, 0, spacing / 2)
        })
        message.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        content.addView(message)
        content.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, spacing * 2))
        content.addView(action)
        content.addView(Button(context).apply {
            setText(R.string.ag_update_later)
            setOnClickListener {
                onLater()
                dismiss()
            }
        })
    }

    fun show() {
        if (isShowing) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        root.addView(content, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ))
    }

    fun dismiss() {
        val parent = content.parent as? ViewGroup ?: return
        parent.removeView(content)
        onDismiss?.invoke()
    }

    fun setOnDismissListener(listener: () -> Unit) {
        onDismiss = listener
    }

    fun render(text: String, percent: Int? = null, busy: Boolean = false, actionLabel: Int? = null, onAction: () -> Unit = {}) {
        message.text = text
        progress.visibility = if (busy || percent != null) View.VISIBLE else View.GONE
        progress.isIndeterminate = busy && percent == null
        if (percent != null) progress.progress = percent
        action.visibility = if (actionLabel != null) View.VISIBLE else View.GONE
        if (actionLabel != null) {
            action.setText(actionLabel)
            action.setOnClickListener { onAction() }
        }
    }
}

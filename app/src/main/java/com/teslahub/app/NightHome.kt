// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.core.view.isVisible
import kotlin.math.roundToInt

/** Share one image between the full car view and the mountain strip above Settings. */
internal class NightScene(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val photo = requireNotNull(context.getDrawable(R.drawable.night_hero))
    private val shade = Paint()
    private val blend = Paint()
    private val sky get() = id == R.id.night_sky
    private val density = resources.displayMetrics.density

    var compact = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val screen = resources.configuration.screenHeightDp * density
        val height = when {
            sky -> minOf(width * .4f, 158 * density)
            compact && screen < 760 * density -> minOf(width * .9f, screen * .295f)
            compact -> minOf(width * .93f, screen * .45f)
            else -> minOf(width.toFloat(), screen * .49f)
        }
        setMeasuredDimension(width, resolveSize(height.roundToInt(), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (h <= 0) return
        val base = context.getColor(R.color.night_base)
        // Keep the whole car visible. Blend its left edge into the title on short, wide screens.
        val side = if (sky) w else minOf(w, (h * 1.14f).roundToInt())
        val x = w - side
        blend.shader = if (x == 0) null else LinearGradient(x.toFloat(), 0f, x + side * .14f, 0f,
            base, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        val y = if (sky) h - (w * .393f).roundToInt() else ((h - side) * .7f).roundToInt()
        photo.setBounds(x, y, x + side, y + side)
        shade.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(base, Color.TRANSPARENT, Color.TRANSPARENT, base),
            floatArrayOf(0f, if (sky) .82f else .39f, if (sky) .85f else .78f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        photo.draw(canvas)
        if (blend.shader != null) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), blend)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
    }
}

internal class NightHome(private val activity: Activity) {
    private val photo = activity.findViewById<NightScene>(R.id.night_photo)
    private val vehicle = activity.findViewById<TextView>(R.id.night_vehicle)
    private val headline = activity.findViewById<TextView>(R.id.night_headline)
    private val status = activity.findViewById<TextView>(R.id.night_status)
    private val bluetooth = activity.findViewById<TextView>(R.id.night_bluetooth_status)
    private val addressPanel = activity.findViewById<View>(R.id.night_address_panel)
    private val pin = activity.findViewById<TextView>(R.id.night_pin)
    val primary = activity.findViewById<Button>(R.id.night_primary)
    val permissions = activity.findViewById<Button>(R.id.night_permissions)
    val settings = activity.findViewById<View>(R.id.night_settings_button)

    init {
        activity.findViewById<TextView>(R.id.night_address).text = LocalRoutePolicy.binding.url
        primary.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            // Centre the icon and text together, including on large-font configurations.
            val icon = primary.compoundDrawablesRelative[0] ?: return@addOnLayoutChangeListener
            val content = icon.bounds.width() + primary.compoundDrawablePadding +
                primary.paint.measureText(primary.text.toString()).roundToInt()
            val start = ((right - left - content) / 2).coerceAtLeast(0)
            primary.setPaddingRelative(start, primary.paddingTop, 0, primary.paddingBottom)
        }
    }

    fun action(stop: Boolean, enabled: Boolean, allowPermissions: Boolean) {
        primary.isEnabled = enabled
        primary.alpha = if (enabled) 1f else .55f
        permissions.isEnabled = allowPermissions
        permissions.alpha = if (allowPermissions) 1f else .55f
        val text = if (stop) "Stop" else "Start"
        if (text == primary.text.toString()) return
        primary.text = text
        val ink = activity.getColor(if (stop) R.color.night_base else R.color.night_white)
        val fill = activity.getColor(if (stop) R.color.night_white else R.color.night_blue)
        primary.backgroundTintList = ColorStateList.valueOf(fill)
        primary.setTextColor(ink)
        primary.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (stop) R.drawable.night_stop else R.drawable.night_play, 0, 0, 0)
        primary.compoundDrawableTintList = ColorStateList.valueOf(ink)
    }

    fun show(title: String, detail: String, device: String?, carStatus: String?, code: String?,
             active: Boolean, showAddress: Boolean) {
        val dotColor = when {
            active -> R.color.night_mint
            showAddress -> R.color.night_amber
            else -> R.color.night_blue
        }
        if (headline.text.toString() != title || headline.tag != dotColor) {
            headline.text = title
            headline.tag = dotColor
            val size = (13 * activity.resources.displayMetrics.density).roundToInt()
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(activity.getColor(dotColor))
                setSize(size, size)
            }
            headline.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
            status.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (active) R.drawable.night_browser else 0, 0, 0, 0)
        }
        status.update(detail)
        vehicle.update(device)
        bluetooth.update(carStatus)
        pin.update(code?.let { "PIN  $it" })
        addressPanel.isVisible = showAddress
        photo.compact = code != null || (showAddress && activity.resources.configuration.screenHeightDp < 760)
    }

    private fun TextView.update(value: String?) {
        isVisible = !value.isNullOrBlank()
        if (text.toString() != value.orEmpty()) text = value.orEmpty()
    }
}

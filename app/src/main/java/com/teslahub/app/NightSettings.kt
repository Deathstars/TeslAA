// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** The display controls share one apply action. Automation switches take effect immediately. */
internal class NightSettings(
    activity: Activity,
    private val prefs: HubPreferences,
    private val busy: () -> Boolean,
    private val onApply: () -> Unit
) : Dialog(activity, R.style.NightPhone) {
    private val originalHeight = prefs.projectionResolution
    private val originalDpi = prefs.projectionDpi
    private var height = originalHeight
    private var dpi = originalDpi
    private val changed get() = height != originalHeight || dpi != originalDpi
    private val done: Button
    private val dpiValue: TextView
    private val rows: LinearLayout

    init {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.night_settings)
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        done = findViewById(R.id.night_done)
        dpiValue = findViewById(R.id.night_dpi)
        rows = findViewById(R.id.night_toggles)
        findViewById<View>(R.id.night_back).setOnClickListener { cancel() }
        val heights = findViewById<RadioGroup>(R.id.night_heights)
        val ids = listOf(R.id.night_low, R.id.night_high)
        ids.zip(ProjectionResolution.choices).forEach { (id, value) ->
            val option = findViewById<RadioButton>(id)
            option.text = context.getString(R.string.night_height, value)
            option.contentDescription = ProjectionResolution.pickerLabel(value)
            if (height == value) heights.check(id)
        }
        heights.setOnCheckedChangeListener { _, id ->
            val selected = ProjectionResolution.choices.getOrNull(ids.indexOf(id)) ?: return@setOnCheckedChangeListener
            height = selected
            refreshDisplay()
        }
        findViewById<View>(R.id.night_dpi_action).setOnClickListener { pickDpi() }
        findViewById<TextView>(R.id.night_display_tip).setText(R.string.night_display_help)
        done.setOnClickListener {
            if (changed) {
                if (busy()) {
                    Toast.makeText(context, R.string.ram_display_busy, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (height != originalHeight) prefs.projectionResolution = height
                if (dpi != originalDpi) prefs.projectionDpi = dpi
                onApply()
            }
            dismiss()
        }
        refreshDisplay()
    }

    private fun refreshDisplay() {
        val desc = SpannableStringBuilder("$dpi DPI")
        desc.setSpan(StyleSpan(Typeface.BOLD), 0, desc.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        desc.append("\n")
        val start = desc.length
        desc.append(ProjectionDpi.sizeName(dpi))
        desc.setSpan(RelativeSizeSpan(.8f), start, desc.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        desc.setSpan(ForegroundColorSpan(context.getColor(R.color.night_muted)), start, desc.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        dpiValue.text = desc
        done.setText(when {
            !changed -> R.string.ram_done
            TeslaReceiverClient.active && !NetworkControl.browserTest -> R.string.night_restart
            else -> R.string.night_set
        })
    }

    private fun pickDpi() {
        val choices = ProjectionDpi.choices
        AlertDialog.Builder(context)
            .setTitle(R.string.ram_display_size)
            .setSingleChoiceItems(choices.map(ProjectionDpi::pickerLabel).toTypedArray(), choices.indexOf(dpi)) { dialog, index ->
                dpi = choices[index]
                refreshDisplay()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun automation(icon: Int, label: Int, help: String, checked: Boolean, enabled: Boolean = true,
                   leavesSettings: Boolean = true,
                   action: (Boolean, TextView) -> Unit) {
        val row = layoutInflater.inflate(R.layout.night_switch, rows, false)
        val switch = row.findViewById<Switch>(R.id.night_switch)
        val detail = row.findViewById<TextView>(R.id.night_explain)
        detail.text = help
        switch.setText(label)
        switch.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        switch.isChecked = checked
        switch.isEnabled = enabled
        switch.alpha = if (enabled) 1f else .55f
        switch.setOnCheckedChangeListener { _, value ->
            if (!leavesSettings || !changed) {
                action(value, detail)
            } else {
                // Bluetooth and hotspot setup leave this screen. Cancel must keep the display draft.
                switch.isChecked = !value
                confirmLeave { action(value, detail) }
            }
        }
        rows.addView(row)
    }

    private fun confirmLeave(action: () -> Unit) {
        if (!changed) return action()
        AlertDialog.Builder(context)
            .setTitle(R.string.night_discard)
            .setMessage(R.string.night_discard_detail)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.night_continue) { _, _ -> action() }
            .show()
    }

    fun repairHotspot(action: () -> Unit) {
        rows.addView(Button(context).apply {
            setText(R.string.ram_hotspot_accessibility)
            isAllCaps = false
            setOnClickListener {
                confirmLeave {
                    dismiss()
                    action()
                }
            }
        })
    }
}

package com.fma11y.football.a11y

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.fma11y.football.R

object TalkBackHelpers {
    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    fun makeHeading(context: Context, text: String, textSizeSp: Float = 22f): TextView {
        return TextView(context).apply {
            this.text = text
            textSize = textSizeSp
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 10))
            isFocusable = true
            ViewCompat.setAccessibilityHeading(this, true)
        }
    }

    fun makeActionButton(
        context: Context,
        label: String,
        bgColorRes: Int = R.color.bg_button,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 17f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setBackgroundColor(ContextCompat.getColor(context, bgColorRes))
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            minHeight = dp(context, 56)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            }
            setOnClickListener { onClick() }
        }
    }

    fun makeValueRow(
        context: Context,
        title: String,
        value: String,
        onClick: () -> Unit
    ): Button {
        return makeActionButton(context, "$title: $value", R.color.bg_surface, onClick).apply {
            contentDescription = "$title, $value"
        }
    }

    fun updateValueRow(button: Button, title: String, value: String) {
        button.text = "$title: $value"
        button.contentDescription = "$title, $value"
    }

    fun makeSwitchRow(
        context: Context,
        label: String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit
    ): SwitchCompat {
        return SwitchCompat(context).apply {
            text = label
            textSize = 17f
            isChecked = checked
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            minHeight = dp(context, 56)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            }
            ViewCompat.setStateDescription(this, if (checked) "Đang bật" else "Đang tắt")
            setOnCheckedChangeListener { _, isChecked ->
                ViewCompat.setStateDescription(this, if (isChecked) "Đang bật" else "Đang tắt")
                onChanged(isChecked)
            }
        }
    }

    data class InputBinding(
        val container: LinearLayout,
        val editText: EditText
    )

    fun makeInputField(
        context: Context,
        label: String,
        hint: String,
        initialValue: String,
        onTextChanged: (String) -> Unit
    ): InputBinding {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
            setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            }
        }
        val editId = View.generateViewId()
        val labelView = TextView(context).apply {
            text = label
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            labelFor = editId
        }
        val editText = EditText(context).apply {
            id = editId
            setText(initialValue)
            this.hint = hint
            textSize = 17f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            minHeight = dp(context, 48)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    onTextChanged(s?.toString() ?: "")
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        container.addView(labelView)
        container.addView(editText)
        return InputBinding(container, editText)
    }

    fun makeInfoCard(context: Context, title: String, body: String): TextView {
        return TextView(context).apply {
            text = "$title\n$body"
            textSize = 16f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            }
            contentDescription = "$title. $body"
        }
    }

    fun makeRowButtons(
        context: Context,
        leftLabel: String,
        leftBgRes: Int,
        onLeft: () -> Unit,
        rightLabel: String,
        rightBgRes: Int,
        onRight: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
            }
            val leftBtn = makeActionButton(context, leftLabel, leftBgRes, onLeft).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(context, 4), 0, dp(context, 4), 0)
                }
            }
            val rightBtn = makeActionButton(context, rightLabel, rightBgRes, onRight).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(context, 4), 0, dp(context, 4), 0)
                }
            }
            addView(leftBtn)
            addView(rightBtn)
        }
    }

    data class SliderBinding(
        val container: LinearLayout,
        val labelView: TextView,
        val seekBar: SeekBar
    )

    fun makeSliderRow(
        context: Context,
        title: String,
        max: Int,
        initialProgress: Int,
        formatValue: (Int) -> String,
        onProgressChanged: (Int) -> Unit
    ): SliderBinding {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            }
        }
        val labelView = TextView(context).apply {
            text = "$title: ${formatValue(initialProgress)}"
            textSize = 16f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val seekBar = SeekBar(context).apply {
            this.max = max
            progress = initialProgress
            contentDescription = title
            ViewCompat.setStateDescription(this, formatValue(initialProgress))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    val formatted = formatValue(value)
                    labelView.text = "$title: $formatted"
                    ViewCompat.setStateDescription(this@apply, formatted)
                    if (fromUser) onProgressChanged(value)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        container.addView(labelView)
        container.addView(seekBar)
        return SliderBinding(container, labelView, seekBar)
    }

    /**
     * Applies Android 15 (targetSdk 35) Edge-to-Edge WindowInsets padding (status bar,
     * navigation bar, display cutout, and IME) idempotently so TalkBack touch exploration
     * never overlaps system bars.
     */
    fun applyEdgeToEdgeInsets(view: View) {
        if (view.getTag(R.id.tag_edge_insets_applied) == true) return
        view.setTag(R.id.tag_edge_insets_applied, true)
        val initLeft = view.paddingLeft
        val initTop = view.paddingTop
        val initRight = view.paddingRight
        val initBottom = view.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(
                initLeft + insets.left,
                initTop + insets.top,
                initRight + insets.right,
                initBottom + insets.bottom
            )
            windowInsets
        }
        if (view.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(view)
        } else {
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
    }

    /**
     * Marks a status view as ACCESSIBILITY_LIVE_REGION_POLITE so TalkBack reads updates
     * politely without interrupting active TTS match commentary.
     */
    fun setPoliteLiveRegion(view: View) {
        ViewCompat.setAccessibilityLiveRegion(view, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
    }

    fun announce(view: View, message: String) {
        if (message.isBlank()) return
        val liveMode = ViewCompat.getAccessibilityLiveRegion(view)
        if (liveMode != ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE) {
            // Updating contentDescription on a polite live region triggers a non-interrupting
            // TalkBack announcement without relying on deprecated announceForAccessibility().
            view.contentDescription = message
            return
        }
        @Suppress("DEPRECATION")
        view.announceForAccessibility(message)
    }
}

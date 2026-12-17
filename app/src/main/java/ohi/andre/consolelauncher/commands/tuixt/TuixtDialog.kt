package ohi.andre.consolelauncher.commands.tuixt

import ohi.andre.consolelauncher.R
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ohi.andre.consolelauncher.commands.tuixt.TuixtLayout.addFoldAwareHost
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.dp
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleButton
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleDialogHeader
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleInput
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleListItem
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.styleDialogPanel
import ohi.andre.consolelauncher.commands.tuixt.TuixtTheme.dialogTextColor
import ohi.andre.consolelauncher.tuils.LauncherSystemUi.applyFullscreen
import ohi.andre.consolelauncher.tuils.Tuils
import java.util.Locale

object TuixtDialog {
    data class FormField(
        val key: String,
        val label: String,
        val hint: String? = null,
        val inputType: Int = InputType.TYPE_CLASS_TEXT,
        val value: String? = null
    )

    fun showOptions(
        context: Context,
        title: String,
        items: List<String?>,
        action: ItemAction
    ) = showOptions(context, title, items, -1, action)

    fun showOptions(
        context: Context,
        title: String,
        items: List<String?>,
        selectedIndex: Int,
        action: ItemAction
    ) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = createContent(context)

            for (i in items.indices) {
                val index = i
                val row = TextView(context)
                row.setText(items.get(i)!!.uppercase(Locale.getDefault()))
                styleListItem(context, row, i == selectedIndex)
                val rowParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                rowParams.bottomMargin = dp(context, 8f)
                content.addView(row, rowParams)
                row.setOnClickListener(View.OnClickListener { v: View? ->
                    dialog.dismiss()
                    action.onItemSelected(index)
                })
            }

            dialog.setContentView(wrap(context, title, content, null))
            show(dialog)
        })
    }

    fun showSearchableOptions(
        context: Context,
        title: String,
        items: List<String?>,
        hint: String,
        action: ItemAction
    ) {
        Handler(Looper.getMainLooper()).post {
            val dialog = createDialog(context)
            val content = createContent(context)
            fun render(query: String) {
                content.removeAllViews()
                matchingOptionIndices(items, query).forEach { index ->
                    val label = items[index] ?: return@forEach
                    content.addView(TextView(context).apply {
                        text = label.uppercase(Locale.getDefault())
                        styleListItem(context, this, false)
                        setOnClickListener {
                            dialog.dismiss()
                            action.onItemSelected(index)
                        }
                    }, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(context, 8f) })
                }
                if (content.childCount == 0) {
                    content.addView(TextView(context).apply {
                        text = context.getString(R.string.dialog_no_apps_found)
                        setTextColor(dialogTextColor())
                        setTypeface(Tuils.getTypeface(context))
                        gravity = Gravity.CENTER
                        setPadding(0, dp(context, 18f), 0, dp(context, 18f))
                    })
                }
            }

            val search = searchField(context, hint, ::render)
            render("")
            dialog.setContentView(wrap(context, title, content, search, false, true))
            show(dialog, heightFraction = 0.82f)
        }
    }

    internal fun searchField(context: Context, hint: String, onQuery: (String) -> Unit) = EditText(context).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT
        styleInput(context, this)
        setSingleLine(true)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = onQuery(s?.toString().orEmpty().trim())
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    internal fun matchingOptionIndices(items: List<String?>, query: String): List<Int> =
        items.indices.filter { items[it]?.contains(query, ignoreCase = true) == true }

    fun showInput(
        context: Context,
        title: String,
        hint: String?,
        positive: String,
        negative: String,
        action: InputAction
    ) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = createContent(context)

            val input = EditText(context)
            input.setHint(hint)
            styleInput(context, input)
            content.addView(
                input, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val buttons = buttons(
                context,
                dialog,
                positive,
                negative,
                ConfirmAction { action.onInput(input.getText().toString()) })
            dialog.setContentView(wrap(context, title, content, buttons))
            show(dialog)
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            input.post {
                input.requestFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        })
    }

    fun showValidatedForm(
        context: Context,
        title: String,
        fields: List<FormField>,
        positive: String,
        negative: String,
        validator: FormValidator,
        action: FormAction
    ) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = createContent(context)
            val inputs = LinkedHashMap<String, EditText>()

            fields.forEach { field ->
                val label = TextView(context)
                label.text = field.label.uppercase(Locale.getDefault())
                label.setTextColor(dialogTextColor())
                label.setTypeface(Tuils.getTypeface(context))
                label.textSize = 12f
                label.setPadding(0, dp(context, 6f), 0, dp(context, 4f))
                content.addView(label)

                val input = EditText(context)
                input.hint = field.hint
                input.inputType = field.inputType
                if (field.value != null) input.setText(field.value)
                styleInput(context, input)
                content.addView(
                    input,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
                inputs[field.key] = input
            }

            val error = TextView(context)
            error.setTextColor(TuixtTheme.dialogErrorColor())
            error.setTypeface(Tuils.getTypeface(context))
            error.textSize = 12f
            error.visibility = View.GONE
            error.setPadding(0, dp(context, 8f), 0, 0)
            content.addView(error)

            val buttons = buttons(
                context,
                dialog,
                positive,
                negative,
                ConfirmAction {
                    val values = inputs.mapValues { it.value.text.toString().trim() }
                    val message = validator.validate(values)
                    if (message != null) {
                        error.text = message
                        error.visibility = View.VISIBLE
                        return@ConfirmAction
                    }
                    dialog.dismiss()
                    action.onSubmit(values)
                },
                false
            )
            dialog.setContentView(wrap(context, title, content, buttons))
            show(dialog)
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            inputs.values.firstOrNull()?.post {
                val input = inputs.values.firstOrNull() ?: return@post
                input.requestFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        })
    }

    fun showConfirm(
        context: Context,
        title: String,
        message: String?,
        positive: String,
        negative: String,
        action: ConfirmAction
    ) = confirm(context, title, message, positive, negative, action, null)

    /** As [showConfirm], and [declined] runs when the dialog closes any way other than the positive button. */
    fun showConfirm(
        context: Context,
        title: String,
        message: String?,
        positive: String,
        negative: String,
        action: ConfirmAction,
        declined: () -> Unit
    ) = confirm(context, title, message, positive, negative, action, declined)

    /** Two equal choices: [negative] runs [other], [positive] runs [action]; closing the dialog any other way runs neither. */
    fun showChoice(
        context: Context,
        title: String,
        message: String?,
        positive: String,
        negative: String,
        action: ConfirmAction,
        other: ConfirmAction
    ) = confirm(context, title, message, positive, negative, action, null, other)

    private fun confirm(
        context: Context,
        title: String,
        message: String?,
        positive: String,
        negative: String,
        action: ConfirmAction,
        declined: (() -> Unit)?,
        other: ConfirmAction? = null
    ) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = createContent(context)
            var confirmed = false
            if (declined != null) dialog.setOnDismissListener {
                // The positive button dismisses before it confirms; look once that click is done.
                Handler(Looper.getMainLooper()).post { if (!confirmed) declined() }
            }

            val messageView = TextView(context)
            messageView.setText(message)
            messageView.setTextColor(dialogTextColor())
            messageView.setTypeface(Tuils.getTypeface(context))
            messageView.setTextSize(14f)
            messageView.setPadding(
                dp(context, 10f),
                dp(context, 12f),
                dp(context, 10f),
                dp(context, 12f)
            )
            content.addView(
                messageView, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val buttons = buttons(context, dialog, positive, negative, ConfirmAction { confirmed = true; action.onConfirm() }, true, other)
            dialog.setContentView(wrap(context, title, content, buttons))
            show(dialog)
        })
    }

    fun showContent(
        context: Context,
        title: String,
        customContent: View?,
        positive: String,
        negative: String,
        action: ConfirmAction,
        fillHeight: Boolean = false,
        heightFraction: Float? = null,
        bottom: Boolean = false,
        onSearch: ((String) -> Unit)? = null
    ) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = createContent(context)
            val search = onSearch?.let { searchField(context, context.getString(R.string.settings_page_search), it) }
            content.addView(
                customContent, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val buttons = buttons(context, dialog, positive, negative, action)
            dialog.setContentView(wrap(context, title, content, buttons, false, fillHeight, search))
            show(dialog, if (bottom) 0f else 0.42f, heightFraction, bottom)
            if (search != null) dialog.window?.apply {
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
                // Only a window that fills the screen shrinks for the keyboard, which keeps the buttons over it.
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            }
        })
    }

    fun showCustom(context: Context, title: String, factory: ContentFactory) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = factory.create(dialog)
            dialog.setContentView(wrap(context, title, content, null))
            show(dialog)
        })
    }

    fun showCustomCompact(context: Context, title: String, factory: ContentFactory) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = factory.create(dialog)
            dialog.setContentView(wrap(context, title, content, null, true))
            show(dialog)
        })
    }

    fun showCustomCompactDimmed(context: Context, title: String, factory: ContentFactory) {
        Handler(Looper.getMainLooper()).post(Runnable {
            val dialog = createDialog(context)
            val content = factory.create(dialog)
            dialog.setContentView(wrap(context, title, content, null, true))
            show(dialog, 0.42f)
        })
    }

    /** A sheet at the foot of the screen with no buttons, so the home above stays in view; tap outside or Back closes it. */
    @JvmOverloads
    fun showSheet(context: Context, title: String, heightFraction: Float = 0.62f, factory: ContentFactory) {
        Handler(Looper.getMainLooper()).post {
            val dialog = createDialog(context)
            dialog.setContentView(wrap(context, title, factory.create(dialog), null, false, fillHeight = true))
            show(dialog, 0.25f, heightFraction, bottom = true)
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    /**
     * The colour picker: hue, saturation, brightness and (with [alpha]) opacity sliders over a hex field. Without
     * [alpha] the colour stays solid.
     */
    fun showColorPicker(context: Context, initialColor: Int, title: String, alpha: Boolean = true, onUse: (Int) -> Unit) {
        val solid = if (alpha) initialColor else initialColor or Color.BLACK
        val content = android.view.LayoutInflater.from(context).inflate(R.layout.color_picker_dialog, FrameLayout(context), false)
        val preview = content.findViewById<View>(R.id.color_preview)
        val opacity = content.findViewById<android.widget.SeekBar>(R.id.seek_alpha)
        val hue = content.findViewById<android.widget.SeekBar>(R.id.seek_hue)
        val saturation = content.findViewById<android.widget.SeekBar>(R.id.seek_sat)
        val brightness = content.findViewById<android.widget.SeekBar>(R.id.seek_val)
        val hexPreview = content.findViewById<TextView>(R.id.hex_preview)
        val hexInput = content.findViewById<EditText>(R.id.hex_input)
        TuixtTheme.styleHeader(context, content.findViewById(R.id.picker_title))
        hexInput.visibility = View.VISIBLE
        hexInput.setText(hex(solid))
        hexInput.setSelection(hexInput.length())
        val hsv = FloatArray(3)
        Color.colorToHSV(solid, hsv)
        opacity.progress = Color.alpha(solid)
        if (!alpha) { opacity.visibility = View.GONE; content.findViewById<View>(R.id.alpha_label).visibility = View.GONE }
        hue.progress = hsv[0].toInt()
        saturation.progress = (hsv[1] * 100).toInt()
        brightness.progress = (hsv[2] * 100).toInt()

        var updatingHexFromSliders = false
        val listener = object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val color = Color.HSVToColor(opacity.progress, floatArrayOf(
                    hue.progress.toFloat(), saturation.progress / 100f, brightness.progress / 100f
                ))
                preview.setBackgroundColor(color)
                hexPreview.text = hex(color)
                if (fromUser) {
                    updatingHexFromSliders = true
                    try {
                        hexInput.setText(hex(color))
                        hexInput.setSelection(hexInput.length())
                        hexInput.error = null
                    } finally {
                        updatingHexFromSliders = false
                    }
                }
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
        }
        listOf(opacity, hue, saturation, brightness).forEach { it.setOnSeekBarChangeListener(listener); TuixtTheme.styleSlider(context, it) }
        hexInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                // RGB rounding (and black/gray) must not overwrite the chosen HSV sliders.
                if (updatingHexFromSliders) return
                val color = s?.toString()?.let(ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings::parseColorValue)?.let { if (alpha) it else it or Color.BLACK } ?: return
                val newHsv = FloatArray(3)
                Color.colorToHSV(color, newHsv)
                opacity.progress = Color.alpha(color)
                hue.progress = newHsv[0].toInt()
                saturation.progress = (newHsv[1] * 100).toInt()
                brightness.progress = (newHsv[2] * 100).toInt()
                preview.setBackgroundColor(color)
                hexPreview.text = hex(color)
                hexInput.error = null
            }
        })
        listener.onProgressChanged(null, 0, false)

        showContent(context, title, content, context.getString(R.string.editor_retuiwallpaperactivity_use_7dcf4), context.getString(R.string.editor_retuiwallpaperactivity_cancel_1507c), ConfirmAction {
            ohi.andre.consolelauncher.wallpaper.RetuiWallpaperSettings.parseColorValue(hexInput.text.toString())?.let { onUse(if (alpha) it else it or Color.BLACK) }
                ?: hexInput.setError(context.getString(R.string.wallpaper_hex_invalid))
        })
    }

    private fun hex(color: Int): String = String.format(Locale.ROOT, "#%08X", color)

    private fun createDialog(context: Context): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        return dialog
    }

    private fun createContent(context: Context?): LinearLayout {
        val content = LinearLayout(context)
        content.setOrientation(LinearLayout.VERTICAL)
        content.setPadding(0, 0, 0, 0)
        return content
    }

    private fun wrap(context: Context, title: String, content: View?, buttons: View?): View =
        wrap(context, title, content, buttons, false)

    private fun wrap(
        context: Context,
        title: String,
        content: View?,
        buttons: View?,
        compact: Boolean,
        fillHeight: Boolean = false,
        top: View? = null
    ): View {
        val root = FrameLayout(context)
        root.setPadding(
            dp(context, 18f),
            dp(context, 18f),
            dp(context, 18f),
            dp(context, 18f)
        )

        val container = FrameLayout(context)

        val panel = LinearLayout(context)
        panel.setOrientation(LinearLayout.VERTICAL)
        panel.setPadding(
            dp(context, 14f),
            dp(context, 36f),
            dp(context, 14f),
            dp(context, 14f)
        )
        styleDialogPanel(context, panel)

        // Stays put while the list under it scrolls.
        if (top != null) panel.addView(top, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(context, 8f) })

        val scrollView = ScrollView(context)
        scrollView.setFillViewport(false)
        scrollView.addView(
            content, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        panel.addView(
            scrollView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (fillHeight) 0 else ViewGroup.LayoutParams.WRAP_CONTENT,
                // Weighted either way: content taller than the screen scrolls, and the buttons under it stay on screen.
                1f
            )
        )

        if (buttons != null) {
            panel.addView(buttons)
        }

        val panelParams = FrameLayout.LayoutParams(
            if (compact) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
            if (fillHeight) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        )
        panelParams.topMargin = dp(context, 12f)
        container.addView(panel, panelParams)

        val header = TextView(context)
        header.setText(title.uppercase(Locale.getDefault()))
        styleDialogHeader(context, header)
        val headerParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        headerParams.gravity = Gravity.TOP or Gravity.START
        headerParams.leftMargin = dp(context, 42f)
        container.addView(header, headerParams)

        val contentHost = addFoldAwareHost(
            context,
            root,
            if (fillHeight) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
        )
        contentHost.addView(
                container,
                FrameLayout.LayoutParams(
                    if (compact) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                    if (fillHeight) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
        )

        return root
    }

    private fun buttons(
        context: Context,
        dialog: Dialog,
        positive: String,
        negative: String,
        action: ConfirmAction
    ): LinearLayout = buttons(context, dialog, positive, negative, action, true)

    private fun buttons(
        context: Context,
        dialog: Dialog,
        positive: String,
        negative: String,
        action: ConfirmAction,
        dismissOnConfirm: Boolean,
        other: ConfirmAction? = null
    ): LinearLayout {
        val row = LinearLayout(context)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setPadding(0, dp(context, 12f), 0, 0)

        val cancel = TextView(context)
        cancel.setText(negative.uppercase(Locale.getDefault()))
        styleButton(context, cancel, false)
        cancel.setOnClickListener(View.OnClickListener { dialog.dismiss(); other?.onConfirm() })
        row.addView(
            cancel, LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        val spacer = View(context)
        row.addView(spacer, LinearLayout.LayoutParams(dp(context, 12f), 1))

        val confirm = TextView(context)
        confirm.setText(positive.uppercase(Locale.getDefault()))
        styleButton(context, confirm, true)
        confirm.setOnClickListener(View.OnClickListener { v: View? ->
            if (dismissOnConfirm) {
                dialog.dismiss()
            }
            action.onConfirm()
        })
        row.addView(
            confirm, LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        return row
    }

    /** [bottom]: sits at the foot of the screen, so what is above it (the settings page's preview) stays in view. */
    private fun show(dialog: Dialog, dimAmount: Float = 0.42f, heightFraction: Float? = null, bottom: Boolean = false) {
        dialog.show()
        applyFullscreen(dialog)
        val window = dialog.getWindow()
        if (window != null) {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setDimAmount(dimAmount)
            if (dimAmount > 0f) {
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                val barDim = Color.argb((255 * dimAmount).toInt(), 0, 0, 0)
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                window.setStatusBarColor(barDim)
                window.setNavigationBarColor(barDim)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            }
            val params = WindowManager.LayoutParams()
            params.copyFrom(window.getAttributes())
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = heightFraction?.let {
                (dialog.context.resources.displayMetrics.heightPixels * it).toInt()
            } ?: WindowManager.LayoutParams.WRAP_CONTENT
            if (bottom) params.gravity = Gravity.BOTTOM
            window.setAttributes(params)
        }
    }

    fun interface ItemAction {
        fun onItemSelected(index: Int)
    }

    fun interface InputAction {
        fun onInput(value: String?)
    }

    fun interface ConfirmAction {
        fun onConfirm()
    }

    fun interface FormValidator {
        fun validate(values: Map<String, String>): String?
    }

    fun interface FormAction {
        fun onSubmit(values: Map<String, String>)
    }

    fun interface ContentFactory {
        fun create(dialog: Dialog?): View?
    }
}

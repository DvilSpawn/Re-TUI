package ohi.andre.consolelauncher.presentation

import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.managers.xml.options.Behavior
import ohi.andre.consolelauncher.managers.xml.options.Theme
import ohi.andre.consolelauncher.managers.xml.options.Ui
import ohi.andre.consolelauncher.tuils.frame.FrameTarget
import ohi.andre.consolelauncher.tuils.LauncherFontScale
import ohi.andre.consolelauncher.tuils.frame.TerminalBorderRuntime
import ohi.andre.consolelauncher.tuils.Tuils

/** Styles the actual compact status XML; data and controller actions stay outside presentation. */
internal object UnifiedStatusPresentation {
    /** The pane reads as one block: every value in the output colour, tags dimmed, colour only for states. */
    internal val INK=Theme.output_text_color
    private val textRoles=linkedMapOf(
        R.id.unified_status_date to INK,
        R.id.unified_status_time to INK,
        R.id.unified_status_battery to INK,
        R.id.unified_status_weather to INK,
        R.id.unified_status_weather_location to INK,
        R.id.unified_status_weather_details to INK,
        R.id.unified_status_storage_internal to INK,
        R.id.unified_status_storage_external to INK,
        R.id.unified_status_network to INK,
        R.id.unified_status_ram to INK,
        R.id.unified_status_unlock to INK
    )
    private val meterIds=listOf(R.id.unified_status_battery_meter,R.id.unified_status_ram_meter,R.id.unified_status_storage_meter)
    private val imageRoles=mapOf(
        R.id.unified_status_weather_icon to Theme.weather_text_color,
        R.id.unified_status_storage_internal_icon to Theme.storage_text_color,
        R.id.unified_status_storage_external_icon to Theme.storage_text_color,
        R.id.unified_status_ram_icon to Theme.ram_text_color
    )
    data class Content(val texts:Map<Int,CharSequence>,val visibility:Map<Int,Int>,val batteryColor:Int?,val networkIcon:Int?,
                       val meters:Map<Int,Float> = emptyMap())

    fun capture(root:View):Content {
        val texts=textRoles.keys.mapNotNull { id -> root.findViewById<TextView>(id)?.let {
            id to ReadOnlyStyledText.freeze(it.text,it.paint)
        } }.toMap()
        val visibility=(textRoles.keys+imageRoles.keys).mapNotNull { id -> root.findViewById<View>(id)?.let { id to it.visibility } }.toMap()
        val meters=meterIds.mapNotNull { id -> root.findViewById<ohi.andre.consolelauncher.tuils.MeterView>(id)?.let { id to it.fraction } }.toMap()
        return Content(texts,visibility,root.findViewById<TextView>(R.id.unified_status_battery)?.currentTextColor,null,meters)
    }

    fun bindContent(root:View,content:Content,appearance:HomeAppearance,saved:HomeAppearance?=null) {
        // Ticks rebuild every line; only lines whose text or styling changed are set (and re-laid out).
        content.texts.forEach { (id,text)->root.findViewById<TextView>(id)?.let { ohi.andre.consolelauncher.tuils.StyledText.setIfChanged(it,text) } }
        content.visibility.forEach { (id,visible)->root.findViewById<View>(id)?.visibility=visible }
        content.meters.forEach { (id,fraction)->root.findViewById<ohi.andre.consolelauncher.tuils.MeterView>(id)?.fraction=fraction }
        content.batteryColor?.let { source ->
            val role=if(saved==null) null else listOf(INK,Theme.battery_text_low).firstOrNull { saved.color(it)==source }
            val color=if(role==null) source else appearance.color(role)
            root.findViewById<TextView>(R.id.unified_status_battery)?.setTextColor(color)
            root.findViewById<ohi.andre.consolelauncher.tuils.MeterView>(R.id.unified_status_battery_meter)?.setColors(color)
        }
        if(saved!=null) {
            StatusPresentation.draftBattery(root.context,appearance,saved)?.let { root.findViewById<TextView>(R.id.unified_status_battery)?.text=it }
            if(appearance.changed(Behavior.status_time_format,saved) || appearance.changed(Behavior.time_format_separator,saved)) {
                // Mirrors Home: a customised format replaces the system date/time pair.
                val format=appearance.raw(Behavior.status_time_format).orEmpty()
                val custom=format!=Behavior.status_time_format.defaultValue()
                val now=java.util.Date()
                root.findViewById<TextView>(R.id.unified_status_time)?.text=if(custom) ohi.andre.consolelauncher.managers.status.StatusColors.apply(ohi.andre.consolelauncher.managers.time.TimeManager.previewStatus(root.context,format,
                    appearance.raw(Behavior.time_format_separator).orEmpty(),appearance.number(Ui.time_size,12f).toInt(),appearance.color(Theme.time_text_color)))
                    else android.text.format.DateFormat.getTimeFormat(root.context).format(now)
                root.findViewById<TextView>(R.id.unified_status_date)?.let { date ->
                    if(!custom) date.text=android.text.format.DateFormat.getMediumDateFormat(root.context).format(now)
                    date.visibility=if(!custom && appearance.bool(Ui.show_time)) View.VISIBLE else View.GONE
                }
            }
            val visibilityKeys=mapOf(
                Ui.show_time to listOf(R.id.unified_status_date,R.id.unified_status_time),
                Ui.show_battery to listOf(R.id.unified_status_battery),
                Ui.show_weather to listOf(R.id.unified_status_weather),
                Ui.show_storage_info to listOf(R.id.unified_status_storage_internal,R.id.unified_status_storage_meter,R.id.unified_status_storage_external),
                Ui.show_network_info to listOf(R.id.unified_status_network,R.id.unified_status_graph,R.id.unified_status_title),
                Ui.show_ram to listOf(R.id.unified_status_ram,R.id.unified_status_ram_meter),
                Ui.show_unlock_counter to listOf(R.id.unified_status_unlock)
            )
            visibilityKeys.forEach { (key,ids)->if(appearance.changed(key,saved)) ids.forEach { id ->
                val textId=when(id) {
                    R.id.unified_status_storage_meter -> R.id.unified_status_storage_internal
                    R.id.unified_status_ram_meter -> R.id.unified_status_ram
                    R.id.unified_status_graph,R.id.unified_status_title -> R.id.unified_status_network
                    else -> id
                }
                root.findViewById<View>(id)?.visibility=if(appearance.bool(key) && content.texts[textId]?.isNotEmpty()==true) View.VISIBLE else View.GONE
            } }
        }
    }

    fun positionModulesToggle(root:View) {
        val container=root.findViewById<View>(R.id.unified_status_container)?:return
        // The unified frame draws the line under the status block and the input row covers anything below it,
        // so the toggle stays inside the block, in the room reserved for it above that line.
        root.findViewById<View>(R.id.unified_modules_toggle)?.let { it.translationY=0f }
    }

    fun style(root:View,appearance:HomeAppearance) {
        val container=root.findViewById<View>(R.id.unified_status_container)?:return
        val padding=appearance.raw(Ui.status_lines_margins).orEmpty().split(',').map { it.trim().toIntOrNull()?:0 }
        val horizontal=(padding.getOrElse(0){0}).coerceAtLeast(Tuils.dpToPx(root.context,8))
        val vertical=(padding.getOrElse(1){0}).coerceAtLeast(Tuils.dpToPx(root.context,4))
        container.setPadding(horizontal,vertical,(padding.getOrElse(2){0}).coerceAtLeast(Tuils.dpToPx(root.context,8)),(padding.getOrElse(3){0}).coerceAtLeast(vertical))
        val font=appearance.font(root.context)
        val ink=appearance.color(INK)
        textRoles.forEach { (id,role)->root.findViewById<TextView>(id)?.let { it.typeface=font;it.setTextColor(appearance.color(role));it.setCompoundDrawables(null,null,null,null) } }
        val time=appearance.number(Ui.time_size,12f).coerceIn(18f,28f)
        val compact=(time*.5f).coerceIn(11f,14f)
        root.findViewById<TextView>(R.id.unified_status_time)?.let {
            size(it,time,appearance);it.setTypeface(font,android.graphics.Typeface.BOLD);it.includeFontPadding=false
            // A long custom time format wraps instead of pushing the traffic strip out of the row.
            it.isSingleLine=false;it.maxLines=2;it.maxWidth=(root.resources.displayMetrics.widthPixels*0.6f).toInt()
        }
        root.findViewById<TextView>(R.id.unified_status_date)?.let { size(it,(compact-1f).coerceAtLeast(10f),appearance);it.setTextColor(dim(ink)) }
        root.findViewById<TextView>(R.id.unified_status_title)?.let { size(it,compact,appearance);it.setTypeface(font,android.graphics.Typeface.BOLD);it.setTextColor(ink) }
        textRoles.keys.filter { it !in setOf(R.id.unified_status_date,R.id.unified_status_time) }.forEach { id ->
            root.findViewById<TextView>(id)?.let { size(it,compact,appearance) }
        }
        root.findViewById<ohi.andre.consolelauncher.tuils.NetGraphView>(R.id.unified_status_graph)?.setColors(ink,appearance.color(Theme.accent_color))
        meterIds.forEach { id -> root.findViewById<ohi.andre.consolelauncher.tuils.MeterView>(id)?.setColors(ink) }
        root.findViewById<ImageView>(R.id.unified_modules_toggle)?.let { toggle ->
            toggle.imageTintList=ColorStateList.valueOf(appearance.color(Theme.icon_button_color))
            toggle.background=TerminalBorderRuntime.panelDrawablePx(root.context,
                appearance.color(Theme.icon_button_background_color),appearance.color(Theme.icon_button_border_color),1.25f,
                Tuils.dpToPx(root.context,appearance.radius(Ui.module_corner_radius)).toFloat(),appearance.bool(Ui.enable_dashed_border),
                false,true,true,FrameTarget.ICON_BUTTON,appearance.borderStyle())
            toggle.visibility=if(appearance.bool(Behavior.show_module_dock)) View.VISIBLE else View.GONE
        }
    }

    /** A tag's colour: the value colour at 60%. */
    fun dim(color:Int)=(color and 0x00FFFFFF) or (0x99 shl 24)

    private fun size(view:TextView,base:Float,appearance:HomeAppearance) {
        val scaled=LauncherFontScale.scaledSp(base,appearance.number(Ui.font_size_offset).toInt())
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP,scaled)
        view.setTag(R.id.retui_font_base_size_sp,base)
        view.setTag(R.id.retui_font_scaled_size_sp,scaled)
    }

    fun setMetricIcon(view:TextView,iconRes:Int,color:Int) {
        val icon=ContextCompat.getDrawable(view.context,iconRes)?.mutate()
        val size=Tuils.dpToPx(view.context,16)
        icon?.setBounds(0,0,size,size)
        icon?.let { DrawableCompat.setTint(it,color) }
        view.setCompoundDrawables(icon,null,null,null)
    }
}

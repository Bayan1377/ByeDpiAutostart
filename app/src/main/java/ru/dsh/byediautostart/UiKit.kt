package ru.dsh.byediautostart

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.navigationrail.NavigationRailView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Общий каркас экранов: тема, обои, шапка, прокручиваемое содержимое.
 * Разделы меню (navItem) получают меню снизу, а на развёрнутом экране — слева.
 */
abstract class BaseScreenActivity : AppCompatActivity() {
    protected lateinit var rootView: LinearLayout
    protected lateinit var contentView: LinearLayout
    protected abstract val screenTitle: String

    /** Развёрнутые подсказки: перестройка экрана их не сворачивает. */
    private val openHints = mutableSetOf<String>()

    /** Пункт nav_menu для разделов; null — вложенный экран со стрелкой «Назад». */
    protected open val navItem: Int? = null
    @get:DrawableRes
    protected open val screenIcon: Int = 0

    protected val accent: Int by lazy { ThemeManager.accentColor(this) }
    protected val isWide: Boolean
        get() = resources.configuration.screenWidthDp >= 600
    private lateinit var styleKey: String

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeManager.themeRes(this))
        super.onCreate(savedInstanceState)
        styleKey = ThemeManager.styleKey(this)
        val neon = ThemeManager.isNeon(this)
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(MATCH, MATCH)
        }
        WallpaperBackground.apply(this, rootView)
        if (neon) rootView.viewTreeObserver.addOnGlobalLayoutListener { Face.apply(rootView) }

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = buildToolbar()
        column.addView(toolbar, LinearLayout.LayoutParams(MATCH, dp(60)))
        contentView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val scroll = ScrollView(this).apply {
            id = R.id.screen_scroll
            isFillViewport = true
            clipToPadding = false
            addView(contentView)
        }
        column.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val current = navItem
        var nav: NavigationBarView? = null
        var railWrap: FrameLayout? = null
        when {
            current == null -> rootView.addView(column, LinearLayout.LayoutParams(MATCH, 0, 1f))
            isWide -> {
                val body = LinearLayout(this).apply {
                    gravity = if (neon) Gravity.CENTER_VERTICAL else Gravity.TOP
                }
                val rail = NavigationRailView(this).apply { menuGravity = Gravity.CENTER }
                nav = setupNav(rail, current)
                if (neon) {
                    val wrap = FrameLayout(this)
                    railWrap = wrap
                    // Фиксированная высота: Material NavigationRail иначе растягивается на весь экран.
                    val height = minOf(370, resources.configuration.screenHeightDp - 8)
                    wrap.addView(nav, FrameLayout.LayoutParams(MATCH, dp(height), Gravity.CENTER))
                    body.addView(wrap, LinearLayout.LayoutParams(dp(104), MATCH).apply {
                        setMargins(dp(8), 0, 0, 0)
                    })
                } else {
                    body.addView(nav, LinearLayout.LayoutParams(dp(RAIL_DP), MATCH))
                }
                body.addView(column, LinearLayout.LayoutParams(0, MATCH, 1f))
                rootView.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
            }
            else -> {
                rootView.addView(column, LinearLayout.LayoutParams(MATCH, 0, 1f))
                nav = setupNav(BottomNavigationView(this), current)
                rootView.addView(
                    nav,
                    LinearLayout.LayoutParams(MATCH, if (neon) dp(66) else WRAP).apply {
                        if (neon) setMargins(dp(12), 0, dp(12), dp(10))
                    },
                )
            }
        }
        setContentView(rootView)
        SystemBars.apply(this, rootView, toolbar) { bars ->
            val rail = nav as? NavigationRailView
            if (neon) {
                toolbar.setPadding(bars.left + dp(8), bars.top, bars.right + dp(8), 0)
                scroll.setPadding(bars.left, 0, bars.right, if (rail != null) bars.bottom else dp(8))
                if (rail != null) {
                    rail.setPadding(dp(6), dp(12), dp(6), dp(12))
                    railWrap?.updateLayoutParams { width = dp(104) + bars.left }
                    railWrap?.setPadding(bars.left, 0, 0, 0)
                } else {
                    // Меню висит над системной полосой, а не заходит под неё.
                    nav?.setPadding(dp(5), dp(5), dp(5), dp(5))
                    nav?.updateLayoutParams<LinearLayout.LayoutParams> { bottomMargin = dp(10) + bars.bottom }
                }
            } else {
                // Классическая тема: фон шапки и меню доходит до края экрана.
                val left = if (rail == null) bars.left else 0
                toolbar.setPadding(left, bars.top, bars.right, 0)
                scroll.setPadding(left, 0, bars.right, if (nav == null || rail != null) bars.bottom else 0)
                if (rail != null) {
                    rail.setPadding(bars.left, bars.top, 0, bars.bottom)
                    rail.updateLayoutParams { width = dp(RAIL_DP) + bars.left }
                } else {
                    nav?.setPadding(bars.left, 0, bars.right, bars.bottom)
                }
            }
        }
        onScreenReady()
    }

    override fun onResume() {
        super.onResume()
        if (styleKey != ThemeManager.styleKey(this)) {
            // Оформление сменили на другом экране.
            recreate()
            return
        }
        refresh()
        DownloadWindow.attachAll(this)
    }

    override fun onDestroy() {
        DownloadWindow.detachAll(this)
        super.onDestroy()
    }

    protected open fun onScreenReady() = Unit

    /** Заново собирает содержимое; вызывается при каждом возврате на экран. */
    open fun refresh() = Unit

    private fun buildToolbar(): MaterialToolbar = MaterialToolbar(this).apply {
        title = screenTitle
        setTitleTextAppearance(context, R.style.TextAppearance_ByeDpi_Toolbar)
        val neon = ThemeManager.isNeon(context)
        setTitleTextColor(if (neon) color(R.color.white) else color(R.color.text_primary))
        if (neon) setBackgroundColor(android.graphics.Color.TRANSPARENT) else setBackgroundResource(R.drawable.bg_header)
        when {
            navItem == null -> {
                setNavigationIcon(R.drawable.ic_arrow_back)
                setNavigationIconTint(color(R.color.text_primary))
                setNavigationContentDescription("Назад")
                setNavigationOnClickListener { finish() }
            }
            screenIcon != 0 -> {
                val icon = ContextCompat.getDrawable(context, neonIcon(screenIcon))?.mutate()
                icon?.setTint(accent)
                logo = InsetDrawable(icon, 0, 0, dp(12), 0)
            }
        }
    }

    private fun setupNav(nav: NavigationBarView, current: Int): NavigationBarView = nav.apply {
        inflateMenu(R.menu.nav_menu)
        // Телефон боком: пять пунктов с подписями в низкое боковое меню не помещаются.
        val low = this is NavigationRailView && resources.configuration.screenHeightDp < 380
        labelVisibilityMode = if (low) NavigationBarView.LABEL_VISIBILITY_UNLABELED else NavigationBarView.LABEL_VISIBILITY_LABELED
        if (ThemeManager.isNeon(this@BaseScreenActivity)) {
            background = Glass.nav()
            backgroundTintList = null
            elevation = 0f
            isItemActiveIndicatorEnabled = false
            itemBackground = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_checked), Glass.selected()) }
            itemPaddingTop = dp(8)
            itemPaddingBottom = 0
            if (this is BottomNavigationView) {
                // Material держит 80dp и у самого меню, и у ряда пунктов внутри – кружок выбора обрезался бы.
                minimumHeight = 0
                getChildAt(0).minimumHeight = 0
            }
            for (i in 0 until menu.size()) menu.getItem(i).setIcon(NEON_NAV_ICONS[menu.getItem(i).itemId] ?: continue)
        } else {
            setBackgroundColor(color(R.color.bar_bg))
        }
        val tint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, color(R.color.text_secondary)),
        )
        itemIconTintList = tint
        itemTextColor = tint
        itemActiveIndicatorColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, if (ThemeManager.isNeon(this@BaseScreenActivity)) 70 else 46))
        selectedItemId = current
        setOnItemSelectedListener { item ->
            if (item.itemId != current) openSection(item.itemId)
            // Выделение не меняем: этот экран сейчас закроется или уйдёт вниз.
            item.itemId == current
        }
    }

    /** Главная всегда внизу стопки, остальные разделы заменяют друг друга. */
    protected fun openSection(item: Int, extra: String? = null) {
        val target = when (item) {
            R.id.nav_vblok -> VblokActivity::class.java
            R.id.nav_profiles -> ProfilesActivity::class.java
            R.id.nav_history -> HistoryActivity::class.java
            R.id.nav_settings -> SettingsActivity::class.java
            else -> MainActivity::class.java
        }
        startActivity(
            Intent(this, target).apply { if (extra != null) putExtra(extra, true) }.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
            ),
        )
        if (this !is MainActivity) finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    /** Две колонки на развёрнутом экране; на узком обе — одна и та же лента. */
    protected fun columns(): Pair<LinearLayout, LinearLayout> {
        if (!isWide) return contentView to contentView
        val row = LinearLayout(this)
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(COLUMN_GAP_DP) })
        row.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f))
        contentView.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return left to right
    }

    protected fun addCard(
        title: String?,
        parent: LinearLayout = contentView,
        strokeAccent: Int? = null,
    ): LinearLayout {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        if (title != null) body.addView(titleText(title))
        parent.addView(cardFor(body, strokeAccent))
        return body
    }

    private fun cardFor(body: View, strokeAccent: Int? = null): MaterialCardView {
        if (ThemeManager.isNeon(this)) {
            return MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                background = if (strokeAccent == null) Glass.card() else Glass.card(strokeAccent)
                layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) }
                addView(body)
            }
        }
        val base = CardStyler.cardColor(this)
        return MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = strokeAccent ?: color(R.color.card_stroke)
            setCardBackgroundColor(
                if (strokeAccent == null) base
                else ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(base, strokeAccent, 0.16f),
                    base ushr 24,
                ),
            )
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) }
            addView(body)
        }
    }

    /** Карточка-строка: значок, название, пояснение и стрелка, если строку можно нажать. */
    protected fun addRowCard(
        @DrawableRes icon: Int,
        title: String,
        subtitle: String?,
        parent: LinearLayout,
        iconColor: Int = accent,
        onClick: (() -> Unit)?,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(10), dp(12), dp(10))
        }
        row.addView(iconView(icon, iconColor), LinearLayout.LayoutParams(dp(24), dp(24)))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleText(title).apply { textSize = 16f })
        }
        if (subtitle != null) hint(subtitle, texts).setPadding(0, 0, 0, 0)
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14) })
        if (onClick != null) {
            row.addView(
                iconView(R.drawable.ic_chevron, color(R.color.text_secondary)),
                LinearLayout.LayoutParams(dp(24), dp(24)),
            )
        }
        parent.addView(cardFor(row).apply { onClick?.let { action -> setOnClickListener { action() } } })
        return texts
    }

    /** В неоновой теме у значков есть контурные двойники. */
    private fun neonIcon(@DrawableRes icon: Int): Int = if (ThemeManager.isNeon(this)) NEON_ICONS[icon] ?: icon else icon

    protected fun iconView(@DrawableRes icon: Int, tint: Int): ImageView = ImageView(this).apply {
        setImageResource(neonIcon(icon))
        imageTintList = ColorStateList.valueOf(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    protected fun titleText(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(R.color.text_primary))
    }

    /** Выбор одного варианта кнопками, по perRow в ряду. */
    protected fun choices(
        parent: LinearLayout,
        labels: List<String>,
        selected: Int,
        perRow: Int = labels.size,
        onPick: (Int) -> Unit,
    ) {
        parent.clipChildren = false
        parent.clipToPadding = false
        labels.withIndex().chunked(perRow).forEachIndexed { rowIndex, items ->
            val row = LinearLayout(this).apply { clipChildren = false } // свечение выходит за край кнопки
            items.forEachIndexed { position, (index, label) ->
                row.addView(
                    choice(label, index == selected) { if (index != selected) onPick(index) },
                    LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (position > 0) marginStart = dp(6) },
                )
            }
            parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = dp(if (rowIndex == 0) 10 else 6)
            })
        }
    }

    private fun choice(label: String, checked: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        minHeight = dp(48)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(2), dp(4), dp(2), dp(4))
        if (checked) setTypeface(typeface, Typeface.BOLD)
        if (' ' !in text) fitWord()
        val neon = ThemeManager.isNeon(context)
        setTextColor(
            when {
                !checked -> color(R.color.text_primary)
                neon -> color(R.color.palette_on_primary) // на ярком стекле светлый текст не читается
                else -> accent
            },
        )
        val shape = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (checked) ColorUtils.setAlphaComponent(accent, 40) else 0)
            setStroke(dp(if (checked) 2 else 1), if (checked) accent else color(R.color.card_stroke))
        }
        val mask = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(-1) }
        if (neon && checked) Glass.main(this, 12)
        else background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 60)), if (neon) Glass.plain(12) else shape, mask)
        setOnClickListener { onClick() }
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = RadioButton::class.java.name
                info.isCheckable = true
                info.isChecked = checked
            }
        })
    }

    /** Одно слово не рвём на две строки: если не влезло, чуть уменьшаем. */
    private fun TextView.fitWord() {
        maxLines = 1
        addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val room = right - left - paddingLeft - paddingRight
            val need = paint.measureText(text.toString())
            if (room > 0 && need > room) {
                val smaller = textSize * room / need * 0.98f
                post { setTextSize(TypedValue.COMPLEX_UNIT_PX, smaller) }
            }
        }
    }

    protected fun button(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            setOnClickListener { onClick() }
            if (ThemeManager.isNeon(context)) {
                setTextColor(color(R.color.text_primary))
                backgroundTintList = null
                strokeWidth = 0
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), Glass.plain(14), null)
            }
        }

    /** Главное действие карточки: в неоновой теме яркое, со свечением. */
    protected fun MaterialButton.asMain(): MaterialButton = apply {
        if (!ThemeManager.isNeon(context)) return@apply
        stateListAnimator = null // иначе Material сбрасывает подъём, а с ним и свечение
        Glass.main(this, 14)
        setTextColor(color(R.color.palette_on_primary))
        typeface = Face.bold
        (parent as? LinearLayout)?.apply { clipChildren = false; clipToPadding = false }
    }

    protected fun addButton(parent: LinearLayout, label: String, onClick: () -> Unit): MaterialButton {
        val b = button(label, onClick)
        parent.addView(b, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(8)
            if (parent === contentView) bottomMargin = dp(12)
        })
        return b
    }

    protected fun addRow(parent: LinearLayout, vararg buttons: MaterialButton) {
        val row = LinearLayout(this)
        buttons.forEachIndexed { index, b ->
            row.addView(b, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (index > 0) marginStart = dp(8) })
        }
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    }

    protected fun hint(text: String, parent: LinearLayout): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, dp(4))
            parent.addView(this)
        }

    /** Длинная подсказка: свёрнута до одной строки, нажатие разворачивает и сворачивает. */
    protected fun addFoldedHint(value: String, parent: LinearLayout) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
        }
        val label = hint(value, row).apply {
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            ellipsize = TextUtils.TruncateAt.END
        }
        val arrow = iconView(R.drawable.ic_chevron, color(R.color.text_secondary))
        row.addView(arrow, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8) })
        fun show() {
            val open = value in openHints
            label.maxLines = if (open) Int.MAX_VALUE else 1
            arrow.rotation = if (open) -90f else 90f
            ViewCompat.setStateDescription(row, if (open) "Развёрнуто" else "Свёрнуто")
        }
        show()
        row.setOnClickListener {
            if (!openHints.remove(value)) openHints.add(value)
            show()
        }
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    /** Строка истории: светится только включение, выключение приглушено. */
    protected fun addHistoryRow(parent: LinearLayout, event: HistoryEvent) {
        val (action, tint) = when (event.action) {
            "start" -> "VPN включён" to accent
            "stop" -> "VPN выключен" to color(R.color.text_secondary)
            "keep" -> "VPN оставлен" to color(R.color.warn)
            else -> event.action to color(R.color.text_secondary)
        }
        val row = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(8)) }
        val dot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tint) }
        }
        row.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { topMargin = dp(6) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(event.time))
        texts.addView(TextView(this).apply {
            text = listOfNotNull(time, event.packageName?.let { appLabel(it) }).joinToString("  ")
            textSize = 15f
            setTextColor(color(R.color.text_primary))
        })
        texts.addView(TextView(this).apply {
            text = action
            textSize = 14f
            setTextColor(tint)
        })
        val details = listOfNotNull(event.reason.ifBlank { null }, event.profileName?.let { "профиль «$it»" })
        if (details.isNotEmpty()) {
            hint(details.joinToString(" · "), texts).apply { textSize = 13f; setPadding(0, 0, 0, 0) }
        }
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
        parent.addView(row)
    }

    private val appLabels = HashMap<String, String>()

    /** Названия запоминаем: в истории одно приложение встречается сотни раз. */
    protected fun appLabel(pkg: String): String = appLabels.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    protected fun formatDelay(ms: Long): String = when (ms) {
        Prefs.DELAY_NEVER -> "не выключать"
        0L -> "сразу"
        else -> "${ms / 1000} с"
    }

    /** Кнопки общей задержки: одинаковые для текущего профиля и для правки любого другого. */
    protected fun delayChoices(parent: LinearLayout, current: Long, onPick: (Long) -> Unit) {
        val values = listOf(15_000L, 10_000L, 5_000L, 0L, Prefs.DELAY_NEVER)
        choices(parent, listOf("15 с", "10 с", "5 с", "Сразу", "Не выключать"), values.indexOf(current), 3) {
            onPick(values[it])
        }
    }

    /** Экран обновляется раз в секунду: одинаковый текст заново не раскладываем. */
    protected fun TextView.setTextIfChanged(value: String) {
        if (text.toString() != value) text = value
    }

    protected fun color(res: Int): Int = ContextCompat.getColor(this, res)

    protected fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    protected companion object {
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val RAIL_DP = 88
        const val COLUMN_GAP_DP = 14
        val NEON_ICONS = mapOf(
            R.drawable.ic_block to R.drawable.ic_block_line,
            R.drawable.ic_people to R.drawable.ic_people_line,
            R.drawable.ic_history to R.drawable.ic_history_line,
            R.drawable.ic_settings to R.drawable.ic_tune_line,
            R.drawable.ic_apps to R.drawable.ic_apps_line,
            R.drawable.ic_bell to R.drawable.ic_bell_line,
        )
        val NEON_NAV_ICONS = mapOf(
            R.id.nav_home to R.drawable.ic_home_line,
            R.id.nav_vblok to R.drawable.ic_block_line,
            R.id.nav_profiles to R.drawable.ic_people_line,
            R.id.nav_history to R.drawable.ic_history_line,
            R.id.nav_settings to R.drawable.ic_tune_line,
        )
    }
}

package ru.dsh.byediautostart

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** Общий каркас для новых экранов: тема, обои, шапка, прокручиваемое содержимое. */
abstract class BaseScreenActivity : AppCompatActivity() {
    protected lateinit var rootView: LinearLayout
    protected lateinit var contentView: LinearLayout
    protected abstract val screenTitle: String

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(ThemeManager.themeRes(this))
        super.onCreate(savedInstanceState)
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        WallpaperBackground.apply(this, rootView)
        val toolbar = MaterialToolbar(this).apply {
            title = screenTitle
            setTitleTextColor(Color.WHITE)
            setBackgroundResource(ThemeManager.headerRes(this@BaseScreenActivity))
            setNavigationIcon(R.drawable.ic_arrow_back)
            setNavigationContentDescription("Назад")
            setNavigationOnClickListener { finish() }
        }
        rootView.addView(
            toolbar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(64),
            ).apply { setMargins(dp(12), dp(8), dp(12), 0) },
        )
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }
        contentView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        scroll.addView(contentView)
        rootView.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(rootView)
        StatusBarCard.apply(this, rootView)
        onScreenReady()
        CardStyler.apply(this, rootView)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    protected open fun onScreenReady() = Unit
    open fun refresh() = Unit

    protected fun addCard(title: String, parent: LinearLayout = contentView): LinearLayout {
        val card = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            setCardBackgroundColor(ContextCompat.getColor(this@BaseScreenActivity, R.color.card_bg))
            strokeWidth = dp(1)
            strokeColor = ContextCompat.getColor(this@BaseScreenActivity, R.color.card_stroke)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(14) }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        body.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@BaseScreenActivity, R.color.text_primary))
        })
        card.addView(body)
        parent.addView(card)
        return body
    }

    protected fun button(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    protected fun addButton(parent: LinearLayout, label: String, onClick: () -> Unit): MaterialButton {
        val b = button(label, onClick)
        parent.addView(
            b,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8); bottomMargin = dp(4) },
        )
        return b
    }

    protected fun addRow(parent: LinearLayout, vararg buttons: MaterialButton) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        buttons.forEach { b ->
            b.isAllCaps = false
            row.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            })
        }
        parent.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) })
    }

    protected fun hint(text: String, parent: LinearLayout): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@BaseScreenActivity, R.color.text_secondary))
            setPadding(0, dp(4), 0, dp(4))
            parent.addView(this)
        }

    protected fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

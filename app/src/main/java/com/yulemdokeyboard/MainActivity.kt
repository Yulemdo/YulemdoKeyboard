package com.yulemdokeyboard

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ClipDrawable
import android.view.MotionEvent
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import com.yulemdokeyboard.model.Languages
import com.yulemdokeyboard.model.LayoutStorage
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.animation.DecelerateInterpolator
import com.yulemdokeyboard.editor.LayoutEditorActivity

class MainActivity : AppCompatActivity() {
    companion object {
        private const val SEC_HOME = 0
        private const val SEC_LANGS = 1
        private const val SEC_VIB = 2
        private const val KEY_SECTION = "section"
    }

    private var section = SEC_HOME
    private var bodyRef: LinearLayout? = null
    private var sectionTitleRef: TextView? = null

    // Hamburger menyu (chap tomondan chiqadigan panel)
    private var hamburger: HamburgerView? = null
    private var drawerPanel: LinearLayout? = null
    private var drawerScrim: View? = null
    private var drawerOpen = false
    private var drawerWidth = 0
    private val drawerRows = mutableListOf<Pair<Int, LinearLayout>>()
    private var backCallback: OnBackPressedCallback? = null

    // Muharrirda yangi til yaratilgan / yoqilgan bo'lishi mumkin - til bo'limini yangilaymiz
    override fun onResume() {
        super.onResume()
        if (section == SEC_LANGS || section == SEC_HOME) showSection(section)
    }

    // Tizim sozlamalari / klaviatura tanlagichidan qaytganda holat (✓ / ✗) yangilanadi
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && section == SEC_HOME && bodyRef != null) showSection(section)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SECTION, section)   // mavzu almashganda (recreate) shu bo'lim qoladi
    }

    private fun tr(uz: String, ru: String, en: String, kaa: String): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> ru
        AppStrings.EN -> en
        AppStrings.KAA -> kaa
        else -> AppStrings.uzFor(AppStrings.getLang(this), uz)
    }

    private fun homeLabel() = tr("Boş sahifa", "Главная", "Home", "Bas bet")
    private fun menuTitle() = tr("Bölimlar", "Разделы", "Sections", "Bólimler")
    private fun sectionName(s: Int) = when (s) {
        SEC_LANGS -> langTitle()
        SEC_VIB -> vibTitle()
        else -> homeLabel()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)

        // Birinchi kirishda: til tanlash va tanishtiruv
        if (!AppStrings.isIntroDone(this)) {
            startActivity(Intent(this, IntroActivity::class.java))
            finish()
            return
        }
        section = savedInstanceState?.getInt(KEY_SECTION, SEC_HOME) ?: SEC_HOME

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.appBackground(this@MainActivity)
            val p = Ui.dp(this@MainActivity, 24)
            setPadding(p, p + Ui.dp(this@MainActivity, 36), p, p)
        }

        root.addView(TextView(this).apply {
            text = "Yulemdo"
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.06f
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val secTitle = TextView(this).apply {
            setTextColor(Ui.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }
        sectionTitleRef = secTitle
        root.addView(secTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@MainActivity, 2)
            bottomMargin = Ui.dp(this@MainActivity, 8)
        })

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bodyRef = body
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // Orqa fon: suyuq (liquid) animatsiya; burchaklarda hamburger (chap) va rejim tugmasi (o'ng)
        val frame = LiquidFrame(this).apply { background = Ui.appBackground(this@MainActivity) }
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val burger = HamburgerView(this).also { hamburger = it }
        burger.setOnClickListener { if (drawerOpen) closeDrawer() else openDrawer() }
        frame.addView(
            burger,
            FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40), Gravity.TOP or Gravity.START).apply {
                topMargin = Ui.dp(this@MainActivity, 14)
                marginStart = Ui.dp(this@MainActivity, 14)
            }
        )
        frame.addView(
            Ui.themeToggle(this),
            FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40), Gravity.TOP or Gravity.END).apply {
                topMargin = Ui.dp(this@MainActivity, 14)
                marginEnd = Ui.dp(this@MainActivity, 14)
            }
        )
        buildDrawer(frame)
        setContentView(frame)
        showSection(section)

        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { closeDrawer() }
        }.also { onBackPressedDispatcher.addCallback(this, it) }
    }

    // ===== Bo'limlar =====
    private fun showSection(s: Int) {
        section = s
        val body = bodyRef ?: return
        body.removeAllViews()
        sectionTitleRef?.text = sectionName(s)
        when (s) {
            SEC_LANGS -> addLanguageCard(body)
            SEC_VIB -> addVibrationCard(body)
            else -> buildHome(body)
        }
        updateDrawerSelection()
    }

    // ===== Klaviatura holati =====
    private fun isKeyboardEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isKeyboardSelected(): Boolean {
        val cur = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return false
        return cur.startsWith("$packageName/")
    }

    /** Doira ichida ✓ (bajarilgan, to'la doira) yoki ✗ (bajarilmagan, chiziqli doira). */
    private class StatusIcon(ctx: android.content.Context, var ok: Boolean) : View(ctx) {
        private val dens = resources.displayMetrics.density
        private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        override fun onDraw(c: Canvas) {
            val side = minOf(width, height).toFloat()
            if (side <= 0f) return
            val cx = width / 2f
            val cy = height / 2f
            val r = side / 2f - 1.5f * dens
            val u = side / 24f
            if (ok) {
                fillP.color = Ui.ACCENT
                c.drawCircle(cx, cy, r, fillP)
                line.color = Ui.BG
                line.strokeWidth = 2.4f * dens
                val path = android.graphics.Path().apply {
                    moveTo(cx - 5.2f * u, cy + 0.2f * u); lineTo(cx - 1.6f * u, cy + 3.8f * u); lineTo(cx + 5.4f * u, cy - 3.6f * u)
                }
                c.drawPath(path, line)
            } else {
                line.color = Ui.TEXT_SECONDARY
                line.strokeWidth = 1.8f * dens
                c.drawCircle(cx, cy, r, line)
                line.strokeWidth = 2.2f * dens
                c.drawLine(cx - 4.2f * u, cy - 4.2f * u, cx + 4.2f * u, cy + 4.2f * u, line)
                c.drawLine(cx + 4.2f * u, cy - 4.2f * u, cx - 4.2f * u, cy + 4.2f * u, line)
            }
        }
    }

    private fun buildHome(body: LinearLayout) {
        val pack = AppStrings.pack(AppStrings.getLang(this))
        val enabled = isKeyboardEnabled()
        val selected = enabled && isKeyboardSelected()
        val ready = enabled && selected

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glass(this@MainActivity, 18)
            val p = Ui.dp(this@MainActivity, 16)
            setPadding(p, p, p, p)
        }
        card.addView(TextView(this).apply {
            text = if (ready) tr("Yulemdo klaviaturasi sozlangan", "Клавиатура Yulemdo настроена", "Yulemdo keyboard is set up", "Yulemdo klaviaturasí sazlanǵan")
            else tr("Klaviatura holati", "Состояние клавиатуры", "Keyboard status", "Klaviatura jaǵdayí")
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, Ui.dp(this@MainActivity, 6))
        })

        fun statusRow(ok: Boolean, label: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(StatusIcon(this, ok), LinearLayout.LayoutParams(Ui.dp(this, 26), Ui.dp(this, 26)))
            row.addView(TextView(this).apply {
                text = label
                setTextColor(if (ok) Ui.TEXT_PRIMARY else Ui.TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(Ui.dp(this@MainActivity, 12), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)))
        }
        statusRow(enabled, tr("Klaviatura yoqilgan", "Клавиатура включена", "Keyboard is enabled", "Klaviatura qosílǵan"))
        statusRow(selected, tr("Klaviatura tanlangan", "Клавиатура выбрана", "Keyboard is selected", "Klaviatura saylanǵan"))
        body.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@MainActivity, 8)
        })

        // Faqat bajarilmagan qadam uchun tugma ko'rsatiladi
        fun addBtn(label: String, fire: Boolean, onClick: () -> Unit) {
            val b = Ui.button(this, label, fire)
            b.setOnClickListener { onClick() }
            body.addView(
                b,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)).apply {
                    topMargin = Ui.dp(this@MainActivity, 14)
                }
            )
        }
        if (!enabled) addBtn(pack.enableBtn, true) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        if (!selected) addBtn(pack.switchBtn, enabled) {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }

    private fun openEditor() { startActivity(Intent(this, LayoutEditorActivity::class.java)) }

    // ===== Ilova tilini tanlash: intro'siz, oddiy ro'yxat =====
    private fun showAppLanguageDialog() {
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val cur = AppStrings.getLang(this) ?: AppStrings.UZ
        val r = Ui.dp(this, 26).toFloat()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pd = Ui.dp(this@MainActivity, 18)
            setPadding(pd, pd, pd, pd)
            background = GradientDrawable().apply {
                cornerRadius = r
                setColor(Ui.BG)
                setStroke(Ui.dp(this@MainActivity, 1), Ui.RIM)
            }
        }
        box.addView(TextView(this).apply {
            text = tr("Tilni tanlang", "Выберите язык", "Choose language", "Tildi saylań")
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(Ui.dp(this@MainActivity, 4), 0, 0, Ui.dp(this@MainActivity, 8))
        })
        val items = listOf(
            Triple(AppStrings.UZ, "Özbekça", "V3"),
            Triple(AppStrings.UZ2, "O\u02BBzbekcha", "V2"),
            Triple(AppStrings.RU, "Русский", ""),
            Triple(AppStrings.EN, "English", ""),
            Triple(AppStrings.KAA, "Qaraqalpaqsha", "")
        )
        items.forEach { (id, name, badge) ->
            val on = id == cur
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.glass(this@MainActivity, 16, accent = on)
                val ph = Ui.dp(this@MainActivity, 16)
                setPadding(ph, 0, ph, 0)
                isClickable = true
                setOnClickListener {
                    AppStrings.setLang(this@MainActivity, id)
                    // Klaviatura tili ham shu bo'ladi va yoqiladi (avvalgi intro bilan bir xil natija)
                    LayoutStorage.setLanguage(this@MainActivity, id)
                    LayoutStorage.setLanguageEnabled(this@MainActivity, id, true)
                    dlg.dismiss()
                    if (id != cur) recreate()
                }
            }
            row.addView(TextView(this).apply {
                text = name
                setTextColor(Ui.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            })
            if (badge.isNotEmpty()) row.addView(TextView(this).apply {
                text = badge
                setTextColor(Ui.TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(Ui.dp(this@MainActivity, 8), 0, 0, 0)
            })
            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            if (on) row.addView(StatusIcon(this, true), LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)))
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)).apply {
                topMargin = Ui.dp(this@MainActivity, 8)
            })
        }
        dlg.setContentView(box)
        dlg.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val w = minOf(Ui.dp(this@MainActivity, 340), (resources.displayMetrics.widthPixels * 0.9f).toInt())
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.6f)
        }
        dlg.show()
    }

    // ===== Hamburger menyu =====
    private enum class Ic { HOME, GLOBE, VIB, KEYBOARD, TRANSLATE }

    private class DrawerIcon(ctx: android.content.Context, private val type: Ic, private val color: Int) : View(ctx) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 1.9f
        }
        private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        override fun onDraw(c: Canvas) {
            val side = minOf(width, height).toFloat()
            if (side <= 0f) return
            c.save()
            c.translate((width - side) / 2f, (height - side) / 2f)
            c.scale(side / 24f, side / 24f)
            stroke.color = color; fillP.color = color
            when (type) {
                Ic.HOME -> {
                    val p = android.graphics.Path().apply {
                        moveTo(3.5f, 11f); lineTo(12f, 3.8f); lineTo(20.5f, 11f)
                        moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.5f)
                    }
                    c.drawPath(p, stroke)
                    c.drawRect(10f, 14f, 14f, 20f, stroke)
                }
                Ic.GLOBE -> {
                    c.drawCircle(12f, 12f, 9f, stroke)
                    c.drawLine(3f, 12f, 21f, 12f, stroke)
                    c.drawOval(RectF(8f, 3f, 16f, 21f), stroke)
                }
                Ic.VIB -> {
                    c.drawRoundRect(RectF(8f, 3.5f, 16f, 20.5f), 2.2f, 2.2f, stroke)
                    c.drawLine(11f, 17.5f, 13f, 17.5f, stroke)
                    c.drawLine(4.5f, 8f, 4.5f, 16f, stroke)
                    c.drawLine(19.5f, 8f, 19.5f, 16f, stroke)
                    c.drawLine(2f, 10f, 2f, 14f, stroke)
                    c.drawLine(22f, 10f, 22f, 14f, stroke)
                }
                Ic.KEYBOARD -> {
                    c.drawRoundRect(RectF(2.2f, 6f, 21.8f, 18f), 2.2f, 2.2f, stroke)
                    for (i in 0 until 5) c.drawCircle(6f + i * 3f, 9.6f, 0.9f, fillP)
                    for (i in 0 until 4) c.drawCircle(7.5f + i * 3f, 12.6f, 0.9f, fillP)
                    c.drawLine(8f, 15.4f, 16f, 15.4f, stroke)
                }
                Ic.TRANSLATE -> {
                    // Katta kvadrat ichida "A", kichik kvadrat ichida o'q: tarjima belgisi
                    c.drawRoundRect(RectF(2.5f, 2.5f, 14.5f, 14.5f), 2.4f, 2.4f, stroke)
                    val a = android.graphics.Path().apply { moveTo(5.2f, 11.6f); lineTo(8.5f, 5.4f); lineTo(11.8f, 11.6f) }
                    c.drawPath(a, stroke)
                    c.drawLine(6.5f, 9.6f, 10.5f, 9.6f, stroke)
                    c.drawRoundRect(RectF(11.5f, 11.5f, 21.5f, 21.5f), 2.4f, 2.4f, stroke)
                    c.drawLine(18.6f, 16.5f, 14.4f, 16.5f, stroke)
                    val ar = android.graphics.Path().apply { moveTo(16f, 14.8f); lineTo(14.2f, 16.5f); lineTo(16f, 18.2f) }
                    c.drawPath(ar, stroke)
                }
            }
            c.restore()
        }
    }

    private fun buildDrawer(frame: FrameLayout) {
        val dm = resources.displayMetrics
        drawerWidth = minOf(Ui.dp(this, 300), (dm.widthPixels * 0.84f).toInt())

        val scrim = View(this).apply {
            setBackgroundColor(Color.parseColor("#99000000"))
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closeDrawer() }
        }
        drawerScrim = scrim
        frame.addView(scrim, FrameLayout.LayoutParams(-1, -1))

        val r = Ui.dp(this, 26).toFloat()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pd = Ui.dp(this@MainActivity, 16)
            setPadding(pd, pd + Ui.dp(this@MainActivity, 30), pd, pd)
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                setColor(Ui.BG)
                setStroke(Ui.dp(this@MainActivity, 1), Ui.RIM)
            }
            visibility = View.GONE
            isClickable = true   // panel ichidagi bo'sh joyni bossa, scrim bosilmasin
        }
        drawerPanel = panel

        panel.addView(TextView(this).apply {
            text = "Yulemdo"
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        })
        panel.addView(TextView(this).apply {
            text = menuTitle()
            setTextColor(Ui.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, Ui.dp(this@MainActivity, 2), 0, Ui.dp(this@MainActivity, 14))
        })

        val pack = AppStrings.pack(AppStrings.getLang(this))
        fun addRow(id: Int, ic: Ic, label: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val ph = Ui.dp(this@MainActivity, 14)
                setPadding(ph, 0, ph, 0)
                setOnClickListener { onClick() }
            }
            row.addView(DrawerIcon(this, ic, Ui.TEXT_PRIMARY), LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)))
            row.addView(TextView(this).apply {
                text = label
                setTextColor(Ui.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(Ui.dp(this@MainActivity, 14), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            panel.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)).apply {
                topMargin = Ui.dp(this@MainActivity, 6)
            })
            if (id >= 0) drawerRows.add(id to row)
        }

        // Bo'limlar (shu ekranda ochiladi)
        addRow(SEC_HOME, Ic.HOME, homeLabel()) { selectSection(SEC_HOME) }
        addRow(SEC_LANGS, Ic.GLOBE, langTitle()) { selectSection(SEC_LANGS) }
        addRow(SEC_VIB, Ic.VIB, vibTitle()) { selectSection(SEC_VIB) }

        panel.addView(View(this).apply { setBackgroundColor(Ui.RIM) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = Ui.dp(this@MainActivity, 12); bottomMargin = Ui.dp(this@MainActivity, 6)
            })

        // Boshqa ekranlarni ochuvchi bandlar
        addRow(-1, Ic.KEYBOARD, pack.editorBtn) { closeDrawer(); openEditor() }
        addRow(-1, Ic.TRANSLATE, relangLabel()) { closeDrawer(); showAppLanguageDialog() }

        frame.addView(panel, FrameLayout.LayoutParams(drawerWidth, -1, Gravity.START))
        panel.translationX = -drawerWidth.toFloat()
    }

    private fun updateDrawerSelection() {
        drawerRows.forEach { (id, row) ->
            row.background = if (id == section) Ui.glass(this, 16, accent = true) else null
        }
    }

    private fun selectSection(s: Int) {
        if (s != section) showSection(s)
        closeDrawer()
    }

    private fun openDrawer() {
        val panel = drawerPanel ?: return
        val scrim = drawerScrim ?: return
        if (drawerOpen) return
        drawerOpen = true
        backCallback?.isEnabled = true
        panel.visibility = View.VISIBLE
        scrim.visibility = View.VISIBLE
        panel.animate().cancel(); scrim.animate().cancel()
        panel.animate().translationX(0f).setDuration(280).setInterpolator(DecelerateInterpolator(2f)).start()
        scrim.animate().alpha(1f).setDuration(280).start()
        android.animation.ValueAnimator.ofFloat(hamburger?.progress ?: 0f, 1f).apply {
            duration = 280
            addUpdateListener { hamburger?.progress = it.animatedValue as Float }
            start()
        }
    }

    private fun closeDrawer() {
        val panel = drawerPanel ?: return
        val scrim = drawerScrim ?: return
        if (!drawerOpen) return
        drawerOpen = false
        backCallback?.isEnabled = false
        panel.animate().cancel(); scrim.animate().cancel()
        panel.animate().translationX(-drawerWidth.toFloat()).setDuration(240).setInterpolator(DecelerateInterpolator(1.5f))
            .withEndAction { if (!drawerOpen) panel.visibility = View.GONE }.start()
        scrim.animate().alpha(0f).setDuration(240).withEndAction { if (!drawerOpen) scrim.visibility = View.GONE }.start()
        android.animation.ValueAnimator.ofFloat(hamburger?.progress ?: 1f, 0f).apply {
            duration = 240
            addUpdateListener { hamburger?.progress = it.animatedValue as Float }
            start()
        }
    }

    // ===== Klaviatura tillarini yoqish / o'chirish =====
    private fun langTitle(): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> "Языки клавиатуры"
        AppStrings.EN -> "Keyboard languages"
        AppStrings.KAA -> "Klaviatura tilleri"
        else -> AppStrings.uzFor(AppStrings.getLang(this), "Klaviatura tillari")
    }

    private fun langHint(): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> "Включите нужные языки. Кнопка глобуса переключает только включённые."
        AppStrings.EN -> "Turn on the languages you need. The globe key cycles only through enabled ones."
        AppStrings.KAA -> "Kerekli tillerdi qosíń. Globus túymesi tek qosílǵan tiller arasında almastíradí."
        else -> AppStrings.uzFor(AppStrings.getLang(this), "Kerakli tillarni yoqing. Globus tugmasi faqat yoqilgan tillar orasida almaştiradi.")
    }

    private fun lastLangMessage(): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> "Должен остаться хотя бы один язык"
        AppStrings.EN -> "At least one language must stay on"
        AppStrings.KAA -> "Keminde bir til qosílǵan bolíwí kerek"
        else -> AppStrings.uzFor(AppStrings.getLang(this), "Kamida bitta til yoniq qolişi kerak")
    }

    private fun addLanguageCard(root: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glass(this@MainActivity, 18)
            val p = Ui.dp(this@MainActivity, 16)
            setPadding(p, p, p, p)
        }
        card.addView(TextView(this).apply {
            text = langTitle()
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        })
        card.addView(TextView(this).apply {
            text = langHint()
            setTextColor(Ui.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, Ui.dp(this@MainActivity, 4), 0, Ui.dp(this@MainActivity, 6))
        })

        val enabled = LayoutStorage.getEnabledLanguages(this)
        val thumb = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Ui.ACCENT, Ui.TEXT_SECONDARY)
        )
        val track = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Ui.withAlpha(Ui.ACCENT, 0x66), Ui.RIM)
        )
        Languages.order.forEach { l ->
            val sw = SwitchCompat(this).apply {
                text = Languages.nativeName(l)
                setTextColor(Ui.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                thumbTintList = thumb
                trackTintList = track
                isChecked = l in enabled
                setPadding(0, Ui.dp(this@MainActivity, 8), 0, Ui.dp(this@MainActivity, 8))
                setOnCheckedChangeListener { v, checked ->
                    if (!LayoutStorage.setLanguageEnabled(this@MainActivity, l, checked)) {
                        v.isChecked = true   // oxirgi yoniq tilni o'chirib bo'lmaydi
                        Toast.makeText(this@MainActivity, lastLangMessage(), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            card.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(
            card,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@MainActivity, 8)
            }
        )
    }

    // ===== Vibratsiya (alohida bo'lim) =====
    private fun addVibrationCard(root: LinearLayout) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.glass(this@MainActivity, 18)
            val p = Ui.dp(this@MainActivity, 16)
            setPadding(p, p, p, p)
        }
        addVibrationSection(card)
        root.addView(
            card,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@MainActivity, 8)
            }
        )
    }

    // ===== Vibratsiya =====
    private fun vibTitle(): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> "Вибрация"
        AppStrings.EN -> "Vibration"
        AppStrings.KAA -> "Vibraciya"
        else -> "Vibratsiya"
    }

    private fun vibStrengthLabel(): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> "Сила вибрации"
        AppStrings.EN -> "Vibration strength"
        AppStrings.KAA -> "Vibraciya kúshi"
        else -> AppStrings.uzFor(AppStrings.getLang(this), "Vibratsiya küçi")
    }

    private fun addVibrationSection(card: LinearLayout) {
        val ctx = this
        fun dpi(v: Int) = Ui.dp(ctx, v)
        val thumbCsl = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Ui.ACCENT, Ui.TEXT_SECONDARY)
        )
        val track = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Ui.withAlpha(Ui.ACCENT, 0x66), Ui.RIM)
        )

        val label = TextView(this).apply {
            text = vibStrengthLabel()
            setTextColor(Ui.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        val value = TextView(this).apply {
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
            text = Haptics.level(ctx).toString()
        }

        // Yo'l (track) qalin, tutqich (thumb) katta - barmoq bilan oson suriladi
        val trackH = dpi(8)
        val bg = GradientDrawable().apply { cornerRadius = trackH / 2f; setColor(Ui.RIM); setSize(-1, trackH) }
        val fg = GradientDrawable().apply { cornerRadius = trackH / 2f; setColor(Ui.ACCENT); setSize(-1, trackH) }
        val layers = LayerDrawable(arrayOf(bg, ClipDrawable(fg, Gravity.START, ClipDrawable.HORIZONTAL))).apply {
            setId(0, android.R.id.background); setId(1, android.R.id.progress)
        }
        val knob = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Ui.ACCENT)
            setStroke(dpi(3), Ui.withAlpha(Ui.ACCENT, 0x40))
            setSize(dpi(32), dpi(32))
        }
        val bar = SeekBar(this).apply {
            max = Haptics.MAX_LEVEL - 1                 // 0..299 -> kuch 1..300
            progress = Haptics.level(ctx) - 1
            progressDrawable = layers
            thumb = knob
            splitTrack = false
            thumbOffset = 0
            setPadding(dpi(16), dpi(14), dpi(16), dpi(14))   // keng teginish zonasi
            minimumHeight = dpi(56)
        }

        fun setLevelUi(lv: Int, user: Boolean) {
            val v = lv.coerceIn(1, Haptics.MAX_LEVEL)
            Haptics.setLevel(ctx, v)
            value.text = v.toString()
            if (bar.progress != v - 1) bar.progress = v - 1
        }

        // - / + tugmalari: aniq sozlash uchun (bosib turilsa tez o'zgaradi)
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun stepBtn(txt: String, delta: Int): TextView {
            val run = object : Runnable {
                override fun run() {
                    setLevelUi(Haptics.level(ctx) + delta, true)
                    Haptics.preview(ctx)
                    handler.postDelayed(this, 60)
                }
            }
            return TextView(ctx).apply {
                text = txt
                gravity = Gravity.CENTER
                setTextColor(Ui.TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                background = Ui.glass(ctx, 20)
                setOnTouchListener { v, e ->
                    if (!v.isEnabled) return@setOnTouchListener false
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            setLevelUi(Haptics.level(ctx) + delta, true); Haptics.preview(ctx)
                            handler.removeCallbacks(run); handler.postDelayed(run, 380)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; handler.removeCallbacks(run) }
                    }
                    true
                }
            }
        }
        val minus = stepBtn("\u2212", -1)
        val plus = stepBtn("+", +1)

        fun applyEnabled(on: Boolean) {
            val a = if (on) 1f else 0.4f
            bar.isEnabled = on; minus.isEnabled = on; plus.isEnabled = on
            bar.alpha = a; label.alpha = a; value.alpha = a; minus.alpha = a; plus.alpha = a
        }

        val sw = SwitchCompat(this).apply {
            text = vibTitle()
            setTextColor(Ui.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            thumbTintList = thumbCsl
            trackTintList = track
            isChecked = Haptics.isOn(ctx)
            setPadding(0, dpi(8), 0, dpi(8))
            setOnCheckedChangeListener { _, checked ->
                Haptics.setOn(ctx, checked)
                applyEnabled(checked)
                if (checked) Haptics.preview(ctx)
            }
        }
        card.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Sarlavha + raqam
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // [-]  ======o======  [+]
        var lastBuzz = 0L
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                setLevelUi(p + 1, true)
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastBuzz > 70) { lastBuzz = now; Haptics.preview(ctx) }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) { Haptics.preview(ctx) }
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(minus, LinearLayout.LayoutParams(dpi(44), dpi(44)))
        row.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(plus, LinearLayout.LayoutParams(dpi(44), dpi(44)))
        card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpi(4)
        })

        // Chegaralar: 1 ... 300
        val ends = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun end(t: String, g: Int) = TextView(ctx).apply {
            text = t; gravity = g
            setTextColor(Ui.TEXT_SECONDARY); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
        ends.addView(end("1", Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ends.addView(end("${Haptics.MAX_LEVEL}", Gravity.END), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(ends, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dpi(48); marginEnd = dpi(48)
        })
        applyEnabled(sw.isChecked)
    }

    private fun relangLabel(): String = when (AppStrings.getLang(this)) {
        AppStrings.RU -> "Изменить язык"
        AppStrings.EN -> "Change language"
        AppStrings.KAA -> "Tildi ózgertiw"
        else -> AppStrings.uzFor(AppStrings.getLang(this), "Tilni özgartiriş")
    }
}

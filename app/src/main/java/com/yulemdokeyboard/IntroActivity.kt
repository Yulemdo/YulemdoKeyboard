package com.yulemdokeyboard

import android.content.Intent
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.yulemdokeyboard.model.LayoutStorage

/**
 * Birinchi kirishdagi tanishtiruv:
 *  0-sahifa: til tanlash (O'zbekcha V3 / Русский / English / Qaraqalpaqsha)
 *  1-4-sahifalar: tanlangan tilda tushuntirish (xush kelibsiz, yoqish, tanlash, maslahatlar)
 */
class IntroActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_RELANG = "relang"
        private const val REQ_MEDIA = 7
    }

    private var page = 0
    private var lang: String? = null
    private lateinit var content: LinearLayout
    private var nextBtn: TextView? = null
    private var scrollRef: ScrollView? = null
    private var hintUpdate: (() -> Unit)? = null
    private var hintView: TextView? = null

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        page = savedInstanceState?.getInt("page") ?: 0   // rejim almashganda sahifa saqlanadi

        val root = LiquidFrame(this)
        root.background = Ui.appBackground(this)
        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(24), px(56), px(24), px(32))
        }
        scroll.addView(content, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        // burchakda matnsiz rejim tugmasi (quyosh / oy)
        root.addView(Ui.themeToggle(this), FrameLayout.LayoutParams(px(40), px(40), Gravity.TOP or Gravity.END).apply {
            topMargin = px(14); marginEnd = px(14)
        })
        scrollRef = scroll
        addScrollHint(root, scroll)
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page > 0) { page--; render() }
                else if (intent.getBooleanExtra(EXTRA_RELANG, false)) {
                    // Tilni o'zgartirishdan "orqaga" qaytilsa, tanishtiruv bajarilgan deb qaytariladi (ilova yopilib ketmasin)
                    AppStrings.setIntroDone(this@IntroActivity)
                    startActivity(Intent(this@IntroActivity, MainActivity::class.java))
                    finish()
                } else { isEnabled = false; finish() }
            }
        })

        lang = AppStrings.getLang(this)
        render()
    }

    /**
     * Sahifaning pastki qismi ekranga sig'masa, pastga qarab sakrab turuvchi ko'rsatkich chiqadi.
     * Sahifaga kirilishi bilan (scroll qilmasdan) ko'rinadi; eng pastga yetganda yoki hammasi
     * sig'ganda yumshoq yo'qoladi. Har kadrda haqiqiy holatga qarab o'zi yangilanadi
     * (ViewPropertyAnimator / visibility almashishlariga tayanmaydi - shuning uchun chiqmay qolmaydi).
     */
    private fun addScrollHint(root: FrameLayout, scroll: ScrollView) {
        val arrow = object : View(this) {
            var phase = 0f
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Ui.ACCENT
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = px(3).toFloat()
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
            }
            override fun onDraw(c: android.graphics.Canvas) {
                val cx = width / 2f
                val cy = height / 2f
                val w = px(8).toFloat()
                // Ikki chevron ketma-ket yorishib, pastga "oqib" turadi
                for (i in 0..1) {
                    val k = (((phase - i * 0.3f) % 1f) + 1f) % 1f
                    paint.alpha = (255 * (0.3f + 0.7f * (1f - k))).toInt().coerceIn(0, 255)
                    val oy = cy + (i * 2 - 1) * w * 0.55f
                    val path = android.graphics.Path().apply {
                        moveTo(cx - w, oy - w / 2); lineTo(cx, oy + w / 2); lineTo(cx + w, oy - w / 2)
                    }
                    c.drawPath(path, paint)
                }
            }
        }.apply {
            background = Ui.glass(this@IntroActivity, 22, accent = true)
            elevation = px(6).toFloat()
            visibility = View.INVISIBLE
            alpha = 0f
            isClickable = true
            setOnClickListener { scroll.smoothScrollBy(0, scroll.height / 2) }
        }
        root.addView(arrow, FrameLayout.LayoutParams(px(44), px(44), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = px(16)
        })

        var level = 0f
        val t0 = android.os.SystemClock.uptimeMillis()
        val tick = object : Runnable {
            override fun run() {
                if (!arrow.isAttachedToWindow) return
                val target = if (scroll.canScrollVertically(1)) 1f else 0f
                level += (target - level) * 0.2f
                if (kotlin.math.abs(target - level) < 0.01f) level = target
                arrow.alpha = level
                arrow.visibility = if (level <= 0f) View.INVISIBLE else View.VISIBLE
                if (level > 0f) {
                    val t = (android.os.SystemClock.uptimeMillis() - t0) / 1000f
                    arrow.translationY = px(6) * (0.5f + 0.5f * kotlin.math.sin(t * 6.2832f * 1.4f))
                    arrow.phase = (t * 1.2f) % 1f
                    arrow.invalidate()
                    arrow.postOnAnimation(this)
                } else {
                    arrow.postDelayed(this, 80)   // yashirin paytda tez-tez emas, yengil tekshiriladi
                }
            }
        }
        // Sahifa almashganda darhol qayta tekshirish uchun
        hintUpdate = { arrow.removeCallbacks(tick); arrow.post(tick) }
        arrow.post(tick)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
    }

    private fun render() {
        content.removeAllViews()
        if (page == 0) renderLanguage() else renderStep()
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(180).start()
        // Yangi sahifa har doim tepadan boshlanadi; pastga ko'rsatkich yangi o'lchamga qarab darhol qayta hisoblanadi
        scrollRef?.scrollTo(0, 0)
        content.post { hintUpdate?.invoke() }
        listOf(80L, 200L, 400L, 800L).forEach { content.postDelayed({ hintUpdate?.invoke() }, it) }
    }

    // ===== 0-sahifa: til tanlash =====
    private fun renderLanguage() {
        content.addView(gradientText("Yulemdo", 56f).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            setPadding(0, px(8), 0, px(32))
        }, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        content.addView(languageButton("Özbekça", "V3", "Tilingizni tanlang", AppStrings.UZ, "uz"))
        content.addView(languageButton("O\u02BBzbekcha", "V2", "Tilingizni tanlang", AppStrings.UZ2, "uz2"))
        content.addView(languageButton("Ўзбекча", "V1", "Тилингизни танланг", AppStrings.UZC, "uzc"))
        content.addView(languageButton("Русский", "", "Выберите свой язык", AppStrings.RU, "ru"))
        content.addView(languageButton("English", "", "Choose your language", AppStrings.EN, "en"))
        content.addView(languageButton("Qaraqalpaqsha", "", "Tilińizdi saylań", AppStrings.KAA, "kaa"))
    }

    private fun languageButton(label: String, badge: String, desc: String, appLang: String, keyboardLang: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glass(20)
            setPadding(px(22), 0, px(22), 0)
            isClickable = true
            setOnClickListener {
                lang = appLang
                AppStrings.setLang(this@IntroActivity, appLang)
                // Klaviaturaning boshlang'ich tili ham shu bo'ladi
                LayoutStorage.setLanguage(this@IntroActivity, keyboardLang)
                if (intent.getBooleanExtra(EXTRA_RELANG, false)) {
                    LayoutStorage.setLanguageEnabled(this@IntroActivity, keyboardLang, true)
                } else {
                    // Ilk kirishda: faqat tanlangan til yoqiladi, qolganlarini foydalanuvchi o'zi yoqadi
                    LayoutStorage.enableOnly(this@IntroActivity, keyboardLang)
                }
                page = 1
                render()
            }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(label, 19f, Ui.TEXT_PRIMARY).apply { typeface = Typeface.DEFAULT_BOLD })
        col.addView(text(desc, 13f, Ui.TEXT_SECONDARY).apply { setPadding(0, px(2), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (badge.isNotEmpty()) row.addView(gradientText(badge, 16f))
        row.layoutParams = LinearLayout.LayoutParams(-1, px(76)).apply { topMargin = px(12) }
        return row
    }

    // ===== 1-4 sahifalar: tushuntirish =====
    private fun renderStep() {
        val p = AppStrings.pack(lang)
        val (title, body) = when (page) {
            1 -> p.welcomeTitle to p.welcomeBody
            2 -> p.step1Title to p.step1Body
            3 -> p.step2Title to p.step2Body
            else -> p.tipsTitle to p.tipsBody
        }

        content.addView(gradientText(title, 28f).apply { gravity = Gravity.CENTER })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(20)
            setPadding(px(20), px(20), px(20), px(20))
        }
        card.addView(text(body, 16f, Ui.TEXT_PRIMARY).apply { setLineSpacing(0f, 1.25f) })
        content.addView(card, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(24)
        })

        // Har bir qadamda nima qilish kerakligini ko'rsatuvchi tsiklik animatsiya
        stepAnimMode(page)?.let { mode ->
            val animCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = glass(20)
            }
            val anim = StepAnimView(this, mode)
            animCard.addView(anim, LinearLayout.LayoutParams(-1, px(180)))
            content.addView(animCard, LinearLayout.LayoutParams(-1, px(180)).apply {
                topMargin = px(16)
            })
        }

        // 2 va 3-sahifalarda tegishli tizim sozlamasini ochuvchi tugma
        if (page == 2) {
            content.addView(secondaryButton(p.enableBtn) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            })
        } else if (page == 3) {
            content.addView(secondaryButton(p.switchBtn) {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            })
        }
        hintView = null
        if (page == 2 || page == 3) {
            hintView = text(lockedHint(page), 13f, Ui.ACCENT).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(12), 0, 0)
            }
            content.addView(hintView)
        }

        content.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))   // bo'shliq: tugmalarni pastga suradi
        content.addView(dots())

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(
            pill(p.back, filled = false) { page--; render() },
            LinearLayout.LayoutParams(0, px(54), 1f).apply { marginEnd = px(10) }
        )
        val last = page == 4
        val nextPill = pill(if (last) p.start else p.next, filled = true) {
            if (!isStepDone(page)) return@pill   // amal bajarilmagan bo'lsa o'tib bo'lmaydi
            if (last) {
                // Skrinshotlar uchun ruxsat: javobdan keyin (rad etilsa ham) ilova ochiladi
                if (MediaAccess.has(this)) openMain()
                else {
                    getSharedPreferences("yulemdo_typing", MODE_PRIVATE).edit().putBoolean("asked_media", true).apply()
                    requestPermissions(arrayOf(MediaAccess.permission), REQ_MEDIA)
                }
            } else {
                page++
                render()
            }
        }
        nextBtn = nextPill
        buttons.addView(nextPill, LinearLayout.LayoutParams(0, px(54), 1.4f))
        content.addView(buttons, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(18)
        })
        updateNextState()
    }

    private fun openMain() {
        AppStrings.setIntroDone(this)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MEDIA) openMain()
    }

    // ===== Qadam bajarilganini tekshirish =====
    private fun isKeyboardEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isKeyboardSelected(): Boolean {
        val cur = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return false
        return cur.startsWith("$packageName/")
    }

    /** 2-sahifa: klaviatura yoqilgan bo'lishi, 3-sahifa: tanlangan bo'lishi shart. Qolganlarida shart yo'q. */
    private fun isStepDone(p: Int): Boolean = when (p) {
        2 -> isKeyboardEnabled()
        3 -> isKeyboardEnabled() && isKeyboardSelected()
        else -> true
    }

    private fun lockedHint(p: Int): String = when (lang) {
        AppStrings.RU -> if (p == 2) "Чтобы продолжить, сначала включите клавиатуру" else "Чтобы продолжить, сначала выберите клавиатуру"
        AppStrings.EN -> if (p == 2) "To continue, enable the keyboard first" else "To continue, select the keyboard first"
        AppStrings.KAA -> if (p == 2) "Dawam etiw ushín aldín klaviaturaní qosíń" else "Dawam etiw ushín aldín klaviaturaní saylań"
        else -> AppStrings.uzFor(lang, if (p == 2) "Davom etiş uçun avval klaviaturani yoqing" else "Davom etiş uçun avval klaviaturani tanlang")
    }

    /** Keyingi tugmani faollashtiradi yoki xiralashtirib o'chirib qo'yadi. */
    private fun updateNextState() {
        if (page == 0) return
        val btn = nextBtn ?: return
        val ok = isStepDone(page)
        btn.isEnabled = ok
        btn.alpha = if (ok) 1f else 0.45f
        btn.setTextColor(if (ok) Ui.ACCENT else Ui.TEXT_SECONDARY)
        btn.background = Ui.glass(this, 27, accent = ok)
        hintView?.visibility = if (ok) View.GONE else View.VISIBLE
    }

    // Sozlamalardan yoki tanlagich oynasidan qaytganda holatni qayta tekshiramiz
    override fun onResume() {
        super.onResume()
        updateNextState()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateNextState()
    }

    // 1-sahifa (welcome): animatsiya yo'q. 2: svitchni yoqish. 3: ro'yxatdan tanlash.
    // 4 (maslahatlar): ʻ→ʼ uzoq bosish, Shift ikki marta (CAPS) va globus menyusi — navbatma-navbat ko'rsatamiz.
    private fun stepAnimMode(p: Int): StepAnimView.Mode? = when (p) {
        2 -> StepAnimView.Mode.ENABLE
        3 -> StepAnimView.Mode.SWITCH
        4 -> StepAnimView.Mode.TIPS
        else -> null
    }

    // ===== Yordamchi view'lar =====
    private fun text(s: String, sp: Float, color: Int) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
    }

    private fun gradientText(s: String, sp: Float) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Ui.ACCENT)
    }

    private fun glass(radiusDp: Int) = Ui.glass(this, radiusDp)

    private fun pill(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (filled) Ui.ACCENT else Ui.TEXT_PRIMARY)
        background = Ui.glass(this@IntroActivity, 27, accent = filled)
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(label: String, onClick: () -> Unit): View =
        pill(label, filled = false, onClick = onClick).apply {
            layoutParams = LinearLayout.LayoutParams(-1, px(52)).apply { topMargin = px(16) }
        }

    private fun dots(): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for (i in 1..4) {
            val d = View(this)
            d.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (i == page) Ui.ACCENT else Ui.RIM)
            }
            row.addView(d, LinearLayout.LayoutParams(px(if (i == page) 10 else 7), px(if (i == page) 10 else 7)).apply {
                marginStart = px(4); marginEnd = px(4)
            })
        }
        return row.apply { setPadding(0, px(20), 0, 0) }
    }
}

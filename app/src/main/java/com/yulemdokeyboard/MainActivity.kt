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
import com.yulemdokeyboard.editor.LayoutEditorActivity

class MainActivity : AppCompatActivity() {
    private var rootRef: LinearLayout? = null
    private var cardRef: LinearLayout? = null

    // Muharrirda yangi til yaratilgan / yoqilgan bo'lishi mumkin - til kartasini yangilaymiz
    override fun onResume() {
        super.onResume()
        val r = rootRef ?: return
        cardRef?.let { r.removeView(it) }
        addLanguageCard(r)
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

        val pack = AppStrings.pack(AppStrings.getLang(this))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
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
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = Ui.dp(this@MainActivity, 12)
        })

        fun addBtn(label: String, fire: Boolean, onClick: () -> Unit) {
            val b = Ui.button(this, label, fire)
            b.setOnClickListener { onClick() }
            root.addView(
                b,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54)).apply {
                    topMargin = Ui.dp(this@MainActivity, 12)
                }
            )
        }

        addBtn(pack.enableBtn, true) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        addBtn(pack.switchBtn, false) {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        addBtn(pack.editorBtn, false) {
            startActivity(Intent(this, LayoutEditorActivity::class.java))
        }
        addBtn(relangLabel(), false) {
            AppStrings.resetIntro(this)
            startActivity(Intent(this, IntroActivity::class.java).putExtra(IntroActivity.EXTRA_RELANG, true))
            finish()
        }

        rootRef = root
        addLanguageCard(root)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // Orqa fon: suyuq (liquid) animatsiya; burchakda matnsiz rejim tugmasi (quyosh / oy)
        val frame = LiquidFrame(this).apply { background = Ui.appBackground(this@MainActivity) }
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        frame.addView(
            Ui.themeToggle(this),
            FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40), Gravity.TOP or Gravity.END).apply {
                topMargin = Ui.dp(this@MainActivity, 14)
                marginEnd = Ui.dp(this@MainActivity, 14)
            }
        )
        setContentView(frame)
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
        addVibrationSection(card)
        cardRef = card
        root.addView(
            card,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@MainActivity, 20)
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
        card.addView(View(this).apply { setBackgroundColor(Ui.RIM) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = dpi(10); bottomMargin = dpi(4)
            })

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

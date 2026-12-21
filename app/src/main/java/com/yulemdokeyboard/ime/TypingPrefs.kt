package com.yulemdokeyboard.ime

import android.content.Context

/** Lug'at va avto to'g'rilash sozlamalari. */
object TypingPrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("yulemdo_typing", Context.MODE_PRIVATE)

    fun dictOn(ctx: Context) = prefs(ctx).getBoolean("dict", true)
    fun autoOn(ctx: Context) = prefs(ctx).getBoolean("auto", true)
    fun setDict(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("dict", on).apply()
    fun setAuto(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("auto", on).apply()

    /** Nusxalanganlar tarixini saqlash (yoqiq/o'chiq). Parol maydonidan nusxalangan matn bundan qat'i nazar saqlanmaydi. */
    fun clipOn(ctx: Context) = prefs(ctx).getBoolean("clip", true)
    fun setClip(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("clip", on).apply()

    /** Nusxalangan rasm va skrinshotlarni ham tarixga saqlash. */
    fun clipImagesOn(ctx: Context) = prefs(ctx).getBoolean("clip_images", true)
    fun setClipImages(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("clip_images", on).apply()
}

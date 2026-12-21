package com.yulemdokeyboard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

/** Galereyadagi rasmlarni o'qish ruxsati (skrinshotlarni avtomatik saqlash uchun). */
object MediaAccess {
    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun has(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Klaviatura xizmatidan ruxsat so'rab bo'lmaydi: ko'rinmas oyna ochiladi. */
    fun request(ctx: Context) {
        try {
            ctx.startActivity(Intent(ctx, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { }
    }
}

class PermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < 23 || MediaAccess.has(this)) { finish(); return }
        requestPermissions(arrayOf(MediaAccess.permission), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finish()
    }
}

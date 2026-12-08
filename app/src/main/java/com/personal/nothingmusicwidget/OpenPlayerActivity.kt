package com.personal.nothingmusicwidget

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class OpenPlayerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HapticHelper.click(this)

        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked != true) {
            val controller = MediaListenerService.getActiveController(this)
            val launchedSession = try {
                val sa = controller?.sessionActivity
                if (sa != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val opts = ActivityOptions.makeBasic()
                            .setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                            )
                            .toBundle()
                        sa.send(this, 0, null, null, null, null, opts)
                    } else {
                        sa.send()
                    }
                    true
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
            if (!launchedSession) {
                val pkg = controller?.packageName ?: WidgetState.getLastPackageName(this)
                val launchIntent = if (!pkg.isNullOrBlank()) {
                    packageManager.getLaunchIntentForPackage(pkg)
                } else {
                    null
                }
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                }
            }
        }
        finish()
    }
}

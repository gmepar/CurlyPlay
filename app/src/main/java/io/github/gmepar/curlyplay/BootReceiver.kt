package io.github.gmepar.curlyplay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.gmepar.curlyplay.data.PreferencesManager

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == ACTION_QUICKBOOT_POWERON ||
            action == ACTION_HTC_QUICKBOOT_POWERON
        ) {
            try {
                val prefs = PreferencesManager(context.applicationContext)
                if (prefs.isLaunchOnBootEnabled()) {
                    val launchIntent = Intent(context.applicationContext, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    context.applicationContext.startActivity(launchIntent)
                }
            } catch (_: Throwable) {
                // Guard against Direct Boot locked storage or OEM background launch restrictions (Android 7-14)
            }
        }
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON"
    }
}

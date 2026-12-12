package com.roadguard.watchdog.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Vuelve a arrancar la vigilancia tras reiniciar el teléfono. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        WatchdogService.start(context.applicationContext)
    }
}

package com.example.domain

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class MultiAppReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.d("MultiAppReceiver", "Received action: $action")
        if (action == MultiAppTripManager.ACTION_FINISH_TRIP) {
            MultiAppTripManager.onTripFinished(context)
        }
    }
}

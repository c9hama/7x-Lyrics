package com.aalyrics.car.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.aalyrics.MainActivity
import com.aalyrics.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Typing for 7x Browser from the phone: a notification with a reply box; what the user sends
 * arrives in [typed] and the car browser opens it. Also asks for the microphone on the phone,
 * since permission prompts can't appear on the car screen.
 */
object BrowserInput {
    private const val CHANNEL = "browser_input"
    private const val NOTIFY_TYPE = 7101
    private const val NOTIFY_MIC = 7102
    const val KEY_TEXT = "text"
    const val EXTRA_REQUEST_MIC = "request_mic"

    private val _typed = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val typed: SharedFlow<String> = _typed.asSharedFlow()

    private fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.browser_name), NotificationManager.IMPORTANCE_HIGH)
        )
    }

    /** Shows "Type a website or search" with a reply box on the phone. */
    fun askOnPhone(context: Context) {
        channel(context)
        val reply = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, BrowserInputReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, // RemoteInput fills it in
        )
        val action = NotificationCompat.Action.Builder(R.drawable.ic_stat_lyrics, "Type", reply)
            .addRemoteInput(RemoteInput.Builder(KEY_TEXT).setLabel("Website or search").build())
            .build()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lyrics)
            .setContentTitle("7x Browser")
            .setContentText("Type a website or search; it opens on the car screen")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(action)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFY_TYPE, n) }
    }

    /** Microphone not allowed yet: a phone notification that opens the app to ask for it. */
    fun askForMicrophone(context: Context) {
        channel(context)
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_REQUEST_MIC, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lyrics)
            .setContentTitle("7x Browser voice search")
            .setContentText("Tap to allow the microphone")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFY_MIC, n) }
    }

    internal fun deliver(context: Context, text: String) {
        NotificationManagerCompat.from(context).cancel(NOTIFY_TYPE)
        _typed.tryEmit(text)
    }
}

class BrowserInputReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(BrowserInput.KEY_TEXT)?.toString()?.trim()
        if (!text.isNullOrEmpty()) BrowserInput.deliver(context, text)
    }
}

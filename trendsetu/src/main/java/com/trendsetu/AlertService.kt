package com.trendsetu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.example.domain.engine.TrendSetuAlerts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

private const val PREFS = "trendsetu_alerts"
private const val STATUS_CHANNEL = "status"
private const val ALERT_CHANNEL = "signals"
private const val STATUS_ID = 1
private const val ACTION_STOP = "com.trendsetu.STOP"
private const val OPEN_MIN = 9 * 60 + 15
private const val CLOSE_MIN = 15 * 60 + 30
private const val EARLIEST_START_MIN = 8 * 60

/** Keeps checking the market while the app is in the background, on weekdays until 15:30 IST. */
class AlertService : Service() {
    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun isEnabled(context: Context) = prefs(context).getBoolean("enabled", false)

        fun setEnabled(context: Context, value: Boolean) = prefs(context).edit().putBoolean("enabled", value).apply()

        fun istMinute(): Int {
            val now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
            return now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        }

        private fun weekend(): Boolean {
            val day = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).get(Calendar.DAY_OF_WEEK)
            return day == Calendar.SATURDAY || day == Calendar.SUNDAY
        }

        private fun inWindow() = !weekend() && istMinute() in EARLIEST_START_MIN until CLOSE_MIN

        /** Call only while the app is on screen. */
        fun startIfDue(context: Context) {
            if (!isEnabled(context) || !inWindow()) return
            val intent = Intent(context, AlertService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            setEnabled(context, false)
            context.stopService(Intent(context, AlertService::class.java))
        }

        fun test(context: Context) =
            notifyAlert(context, "TrendSetu test alert", "Aisi awaaz aayi to alert kaam kar raha hai.", 2)

        private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

        private fun builder(context: Context, channel: String): Notification.Builder {
            if (Build.VERSION.SDK_INT >= 26) {
                val importance = if (channel == ALERT_CHANNEL) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW
                val name = if (channel == ALERT_CHANNEL) "Signal alerts" else "Alert status"
                manager(context).createNotificationChannel(NotificationChannel(channel, name, importance))
            }
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            @Suppress("DEPRECATION")
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, channel) else Notification.Builder(context)
            return builder.setSmallIcon(R.drawable.ic_stat_trendsetu).setContentIntent(open)
        }

        @Suppress("DEPRECATION")
        private fun notifyAlert(context: Context, title: String, text: String, id: Int) {
            val builder = builder(context, ALERT_CHANNEL).setContentTitle(title).setContentText(text).setAutoCancel(true)
            if (Build.VERSION.SDK_INT < 26) builder.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
            manager(context).notify(id, builder.build())
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stop(this)
            return START_NOT_STICKY
        }
        val status = status("Market dekh rahe hain")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(STATUS_ID, status, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(STATUS_ID, status)
        }
        if (!isEnabled(this) || !inWindow()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TrendSetu:alerts")
                .apply { acquire(8 * 60 * 60 * 1000L) }
            loop = scope.launch { watch() }
        }
        return START_STICKY
    }

    private suspend fun watch() {
        val store = TrendStore.get(this)
        var failures = 0
        while (inWindow()) {
            if (istMinute() >= OPEN_MIN) {
                store.refresh()
                val state = store.state.value
                failures = if (state.message == null) 0 else failures + 1
                check(state, failures)
                val text = state.message ?: "${state.market.name} signal: ${state.result?.signal?.name?.replace('_', ' ')} (${istFormat("HH:mm", state.updatedAtMs)})"
                manager(this).notify(STATUS_ID, status(text))
            } else {
                manager(this).notify(STATUS_ID, status("9:15 ka intezar"))
            }
            delay(30_000)
        }
        stopSelf()
    }

    private fun check(state: UiState, failures: Int) {
        val date = istFormat("yyyy-MM-dd", System.currentTimeMillis())
        val minute = istMinute()
        val saved = prefs(this)
        val sent = JSONObject(saved.getString("sent", "{}") ?: "{}")
        val map = sent.keys().asSequence().filter { it.startsWith(date) }.associateWith { sent.getInt(it) }
        val open = state.trades.lastOrNull { it.exit == null }
        val name = state.market.name
        val id = "$date $name"
        val alerts = TrendSetuAlerts.due(
            id, minute, state.result?.signal, state.result?.atmStrike, open,
            open?.let { state.openChain.premium(it.strike, it.side) }, map
        ).toMutableList()
        // Only a fresh breakout is announced, once a day, and not while a trade is open.
        val orb = state.breakout
        if (orb != null && open == null && "$id|ORB" !in map &&
            System.currentTimeMillis() / 1000 - orb.closedAtSec < 600
        ) {
            alerts += TrendSetuAlerts.Alert(
                "$id|ORB", "ORB breakout: ${orb.side} (paper)",
                "$name ${orb.close.toInt()}, SL ${orb.stop.toInt()}, target ${orb.target.toInt()}"
            )
        }
        if (failures >= 4 && "$id|DATA" !in map) {
            alerts += TrendSetuAlerts.Alert("$id|DATA", "TrendSetu: data nahi aa raha", state.message.orEmpty())
        }
        if (alerts.isEmpty()) return
        val updated = JSONObject(map as Map<*, *>)
        alerts.forEach {
            notifyAlert(this, "$name: ${it.title}", it.text, "$name ${it.key.substringAfter('|')}".hashCode())
            updated.put(it.key, minute)
        }
        saved.edit().putString("sent", updated.toString()).apply()
    }

    private fun status(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AlertService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val action = Notification.Action.Builder(0, "Band karo", stop).build()
        return builder(this, STATUS_CHANNEL)
            .setContentTitle("TrendSetu alert chalu").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(action).build()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}

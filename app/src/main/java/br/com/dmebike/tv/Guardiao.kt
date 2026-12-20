package br.com.dmebike.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Fica rodando em segundo plano e abre o DM TV Player:
 *  - depois que a TV liga (várias tentativas, porque a tela inicial da TV às vezes passa na frente);
 *  - quando a TV sai do modo de espera (a maioria das TVs não desliga de verdade, só "dorme").
 * No Android TV 10+, abrir sozinho exige a permissão "Sobrepor a outros apps".
 */
class Guardiao : Service() {
    companion object {
        @Volatile var telaAberta = false
        const val EXTRA_ABRIR = "abrir"

        fun iniciar(ctx: Context, abrir: Boolean) {
            val i = Intent(ctx, Guardiao::class.java).putExtra(EXTRA_ABRIR, abrir)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Exception) {
            }
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private var registrado = false

    private val aoAcordar = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT, Intent.ACTION_DREAMING_STOPPED -> agendarAberturas()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        entrarEmPrimeiroPlano()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(aoAcordar, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(aoAcordar, f)
            registrado = true
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra(EXTRA_ABRIR, false) == true) agendarAberturas()
        return START_STICKY
    }

    private fun agendarAberturas() {
        h.removeCallbacksAndMessages(null)
        for (ms in longArrayOf(2_000, 8_000, 20_000, 45_000, 90_000)) {
            h.postDelayed({ if (!telaAberta) abrir() }, ms)
        }
    }

    private fun abrir() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        } catch (_: Exception) {
        }
    }

    private fun entrarEmPrimeiroPlano() {
        val canal = "dmtv"
        val n: Notification = if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(canal, "DM TV", NotificationManager.IMPORTANCE_MIN))
            Notification.Builder(this, canal)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }.setContentTitle("DM TV Player")
            .setContentText("Mantém a TV da loja tocando a programação")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(1, n)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        if (registrado) try { unregisterReceiver(aoAcordar) } catch (_: Exception) { }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

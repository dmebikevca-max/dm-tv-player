package br.com.dmebike.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização automática: confere a última versão publicada pelo GitHub Actions
 * (Releases do repositório dm-tv-player), baixa o APK e instala por cima.
 * O Android só aceita se o APK novo tiver a mesma assinatura do instalado.
 * No Android 12+ a TV pode instalar sem perguntar; em versões anteriores aparece
 * uma vez a tela "Atualizar?" para confirmar no controle.
 */
object Atualizador {
    private const val ULTIMA = "https://api.github.com/repos/dmebikevca-max/dm-tv-player/releases/latest"

    data class Versao(val numero: Int, val url: String, val tamanho: Long)

    fun permitido(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Devolve a versão nova, ou null se a instalada já é a mais recente. */
    fun conferir(): Versao? {
        val c = URL(ULTIMA).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("accept", "application/vnd.github+json")
        c.setRequestProperty("user-agent", "DMTVPlayer/${BuildConfig.VERSION_NAME}")
        try {
            if (c.responseCode != 200) return null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val numero = Regex("(\\d+)$").find(j.optString("tag_name"))?.value?.toIntOrNull() ?: return null
            if (numero <= BuildConfig.VERSION_CODE) return null
            val assets = j.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) {
                    return Versao(numero, a.getString("browser_download_url"), a.optLong("size", 0L))
                }
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    /** Baixa e manda instalar. Bloqueante: chamar fora da thread principal. */
    fun baixarEInstalar(ctx: Context, v: Versao) {
        val arq = File(ctx.cacheDir, "atualizacao.apk")
        arq.delete()
        var url = URL(v.url)
        var c: HttpURLConnection
        var saltos = 0
        while (true) {
            c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.setRequestProperty("user-agent", "DMTVPlayer/${BuildConfig.VERSION_NAME}")
            val st = c.responseCode
            if (st in 300..399 && saltos < 5) {
                val prox = c.getHeaderField("location") ?: break
                c.disconnect(); url = URL(url, prox); saltos++; continue
            }
            if (st != 200) { c.disconnect(); throw ErroApi(st, "Falha ao baixar a atualização ($st)") }
            break
        }
        try {
            c.inputStream.use { e -> FileOutputStream(arq).use { s -> e.copyTo(s, 256 * 1024) } }
        } finally {
            c.disconnect()
        }
        if (v.tamanho > 0 && arq.length() != v.tamanho) { arq.delete(); throw java.io.IOException("Atualização incompleta") }

        // Confere se é mesmo o DM TV Player e se é mais novo.
        val info = ctx.packageManager.getPackageArchiveInfo(arq.path, 0)
        @Suppress("DEPRECATION")
        val codigo = if (Build.VERSION.SDK_INT >= 28) info?.longVersionCode?.toInt() else info?.versionCode
        if (info?.packageName != ctx.packageName || (codigo ?: 0) <= BuildConfig.VERSION_CODE) {
            arq.delete(); throw java.io.IOException("Arquivo de atualização inválido")
        }

        val instalador = ctx.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = instalador.createSession(p)
        instalador.openSession(id).use { s ->
            arq.inputStream().use { e -> s.openWrite("dmtv.apk", 0, arq.length()).use { o -> e.copyTo(o); s.fsync(o) } }
            val retorno = Intent(ctx, ResultadoAtualizacao::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(ctx, id, retorno, flags).intentSender)
        }
    }
}

/** Recebe o resultado da instalação; se o Android pedir confirmação, abre a tela "Atualizar?". */
class ResultadoAtualizacao : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmar = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                try { context.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
            }
            else -> { }
        }
    }
}

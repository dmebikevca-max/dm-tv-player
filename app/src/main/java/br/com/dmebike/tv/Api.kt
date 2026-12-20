package br.com.dmebike.tv

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Erro devolvido pelo Sistema DM e-Bike (status HTTP + mensagem em português). */
class ErroApi(val status: Int, mensagem: String) : IOException(mensagem)

/** Conversa com o Sistema DM e-Bike. Só HTTPS; cada TV usa o próprio token. */
object Api {
    const val BASE = "https://dmebike.com.br/sistema"

    fun abrir(caminho: String, token: String?): HttpURLConnection {
        val c = URL(BASE + caminho).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("x-lendas", "1")
        c.setRequestProperty("user-agent", "DMTVPlayer/${BuildConfig.VERSION_NAME} (Android TV)")
        if (!token.isNullOrEmpty()) c.setRequestProperty("authorization", "Bearer $token")
        return c
    }

    private fun ler(c: HttpURLConnection): JSONObject {
        try {
            val status = c.responseCode
            val fluxo = if (status in 200..299) c.inputStream else c.errorStream
            val corpo = fluxo?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val j = try { JSONObject(corpo) } catch (_: Exception) { JSONObject() }
            if (status !in 200..299 || !j.optBoolean("ok", false)) {
                val msg = j.optJSONObject("erro")?.optString("mensagem")?.takeIf { it.isNotBlank() } ?: "Erro $status no sistema"
                throw ErroApi(status, msg)
            }
            return j.optJSONObject("d") ?: JSONObject()
        } finally {
            c.disconnect()
        }
    }

    fun get(caminho: String, token: String?): JSONObject {
        val c = abrir(caminho, token)
        c.setRequestProperty("accept", "application/json")
        return ler(c)
    }

    fun post(caminho: String, token: String?, corpo: JSONObject): JSONObject {
        val c = abrir(caminho, token)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("accept", "application/json")
        c.setRequestProperty("content-type", "application/json; charset=utf-8")
        val bytes = corpo.toString().toByteArray(Charsets.UTF_8)
        c.setFixedLengthStreamingMode(bytes.size)
        c.outputStream.use { it.write(bytes) }
        return ler(c)
    }
}

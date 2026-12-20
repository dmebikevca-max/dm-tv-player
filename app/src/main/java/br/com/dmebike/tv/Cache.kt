package br.com.dmebike.tv

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Guarda os vídeos na memória interna da TV. A TV toca sempre do arquivo local,
 * então continua tocando mesmo sem internet.
 */
class Cache(ctx: Context) {
    private val pasta = File(ctx.filesDir, "videos").apply { mkdirs() }

    fun arquivo(id: String) = File(pasta, "$id.video")
    private fun parcial(id: String) = File(pasta, "$id.part")

    fun pronto(v: VideoTv): Boolean {
        val f = arquivo(v.id)
        return f.exists() && (v.tamanho <= 0 || f.length() == v.tamanho)
    }

    fun usado(): Long = pasta.listFiles()?.sumOf { it.length() } ?: 0L
    fun livre(): Long = pasta.usableSpace

    fun apagar(id: String) {
        arquivo(id).delete()
        parcial(id).delete()
    }

    /** Apaga vídeos que não estão em nenhuma programação desta TV. */
    fun limpar(manter: Set<String>): Int {
        var n = 0
        pasta.listFiles()?.forEach { f ->
            val id = f.name.substringBefore('.')
            if (id !in manter && f.delete()) n++
        }
        return n
    }

    /**
     * Baixa o vídeo pelo sistema (que busca no Google Drive), retomando de onde parou.
     * Confere o tamanho e a soma MD5 antes de liberar o arquivo para tocar.
     */
    fun baixar(token: String, v: VideoTv, aoProgresso: (Int) -> Unit) {
        val parte = parcial(v.id)
        var inicio = if (parte.exists()) parte.length() else 0L
        if (v.tamanho > 0 && inicio > v.tamanho) { parte.delete(); inicio = 0L }
        val falta = if (v.tamanho > 0) v.tamanho - inicio else 0L
        if (livre() < falta + 64L * 1024 * 1024) throw IOException("Sem espaço na TV para \"${v.nome}\"")

        if (v.tamanho <= 0 || inicio < v.tamanho) {
            val c = Api.abrir("/api/tv/video/${v.id}", token)
            c.readTimeout = 60_000
            if (inicio > 0) c.setRequestProperty("range", "bytes=$inicio-")
            try {
                val status = c.responseCode
                if (status == 401) throw ErroApi(401, "TV não autorizada")
                if (status != 200 && status != 206) throw ErroApi(status, "Falha ao baixar \"${v.nome}\" (erro $status)")
                val anexar = status == 206 && inicio > 0
                if (!anexar) inicio = 0L
                var baixado = inicio
                var ultimo = -1
                c.inputStream.use { entrada ->
                    FileOutputStream(parte, anexar).use { saida ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = entrada.read(buf)
                            if (n < 0) break
                            saida.write(buf, 0, n)
                            baixado += n
                            if (v.tamanho > 0) {
                                val pct = ((baixado * 100) / v.tamanho).toInt()
                                if (pct != ultimo) { ultimo = pct; aoProgresso(pct) }
                            }
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
        }

        if (v.tamanho > 0 && parte.length() != v.tamanho) {
            if (parte.length() > v.tamanho) parte.delete()
            throw IOException("Download incompleto de \"${v.nome}\"")
        }
        if (v.md5 != null) {
            val soma = md5(parte)
            if (soma != v.md5) {
                parte.delete()
                throw IOException("Arquivo de \"${v.nome}\" chegou corrompido; vai baixar de novo")
            }
        }
        val destino = arquivo(v.id)
        destino.delete()
        if (!parte.renameTo(destino)) throw IOException("Não foi possível salvar \"${v.nome}\"")
    }

    private fun md5(f: File): String {
        val md = MessageDigest.getInstance("MD5")
        f.inputStream().use { e ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = e.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

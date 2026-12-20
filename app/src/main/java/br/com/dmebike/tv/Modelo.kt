package br.com.dmebike.tv

import org.json.JSONArray
import org.json.JSONObject

data class VideoTv(
    val id: String,
    val nome: String,
    val tamanho: Long,
    val md5: String?,
    val repeticoes: Int,
    val mime: String,
)

/** O que o sistema mandou esta TV tocar (resposta de GET /api/tv/programacao). */
data class Programacao(
    val vinculada: Boolean,
    val codigo: String?,
    val nome: String,
    val versao: String,
    val repetirTudo: Boolean,
    val pausada: Boolean,
    val rotacao: Int,
    val ajuste: String,
    val videos: List<VideoTv>,
    val manter: Set<String>,
) {
    companion object {
        fun deJson(d: JSONObject): Programacao {
            val lista = mutableListOf<VideoTv>()
            val vs = d.optJSONArray("videos") ?: JSONArray()
            for (i in 0 until vs.length()) {
                val v = vs.optJSONObject(i) ?: continue
                val id = v.optString("id")
                if (!Regex("^[0-9a-fA-F-]{36}$").matches(id)) continue
                lista += VideoTv(
                    id = id,
                    nome = v.optString("nome", "vídeo"),
                    tamanho = v.optLong("tamanho", 0L),
                    md5 = v.optString("md5", "").takeIf { it.length == 32 }?.lowercase(),
                    repeticoes = v.optInt("repeticoes", 1).coerceIn(1, 20),
                    mime = v.optString("mime", "video/mp4"),
                )
            }
            val manter = mutableSetOf<String>()
            val ms = d.optJSONArray("manter") ?: JSONArray()
            for (i in 0 until ms.length()) manter += ms.optString(i)
            manter += lista.map { it.id }
            return Programacao(
                vinculada = d.optBoolean("vinculada", false),
                codigo = d.optString("codigo", "").takeIf { it.isNotBlank() && it != "null" },
                nome = d.optString("nome", "TV"),
                versao = d.optString("versao", ""),
                repetirTudo = d.optBoolean("repetirTudo", true),
                pausada = d.optBoolean("pausada", false),
                rotacao = d.optInt("rotacao", 0).let { if (it in listOf(0, 90, 180, 270)) it else 0 },
                ajuste = if (d.optString("ajuste") == "preencher") "preencher" else "ajustar",
                videos = lista,
                manter = manter,
            )
        }
    }
}

package br.com.dmebike.tv

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** O que a tela (MainActivity) faz quando o motor pede. Tudo é chamado na thread principal. */
interface Tela {
    fun mostrarCodigo(codigo: String)
    fun mostrarAviso(titulo: String, detalhe: String)
    fun aplicar(prog: Programacao, locais: List<VideoTv>)
    fun progresso(texto: String?)
    fun executar(comando: String, parametros: JSONObject): String
    fun tocandoAgora(): String?
    fun reiniciarApp()
}

/**
 * Cérebro do DM TV Player: pareia a TV, busca a programação, baixa os vídeos,
 * conta para o sistema como a TV está (a cada 15 s) e executa os comandos do painel.
 */
class Motor(ctx: Context, private val tela: Tela) {
    private val app = ctx.applicationContext
    private val prefs = ctx.getSharedPreferences("dmtv", Context.MODE_PRIVATE)
    val cache = Cache(ctx)
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val sinalSinc = Channel<Unit>(Channel.CONFLATED)
    private val sinalEstado = Channel<Unit>(Channel.CONFLATED)

    private var token: String? = prefs.getString("token", null)
    var programacao: Programacao? = null
        private set
    var ultimaSinc: Long = prefs.getLong("ultimaSinc", 0L)
        private set
    var baixando: String? = null
        private set
    var online = false
        private set

    private val erros = ArrayDeque<String>()

    /** Vídeos que esta TV não consegue tocar (id -> md5). Não baixa de novo até o vídeo mudar. */
    private fun naoToca(): MutableMap<String, String> {
        val j = JSONObject(prefs.getString("naoToca", "{}") ?: "{}")
        return j.keys().asSequence().associateWith { j.optString(it) }.toMutableMap()
    }

    fun tocavel(v: VideoTv): Boolean = naoToca()[v.id]?.let { it != (v.md5 ?: "") } ?: true

    fun marcarNaoToca(id: String, motivo: String) {
        val v = programacao?.videos?.firstOrNull { it.id == id }
        val m = naoToca(); m[id] = v?.md5 ?: ""
        prefs.edit().putString("naoToca", JSONObject(m as Map<*, *>).toString()).apply()
        cache.apagar(id)
        evento("video_nao_suportado", JSONObject().put("video", id).put("nome", v?.nome ?: "").put("erro", motivo))
    }

    /** Avisos que continuam valendo (aparecem no painel enquanto o problema existir). */
    private fun avisosFixos(): List<String> {
        val p = programacao ?: return emptyList()
        return p.videos.filter { !tocavel(it) }.distinctBy { it.id }.map {
            "A TV não consegue tocar \"${it.nome}\" (formato do vídeo não suportado). Envie em MP4 H.264 1080p."
        }
    }

    fun tocaveisProntos(p: Programacao): List<VideoTv> = p.videos.filter { tocavel(it) && cache.pronto(it) }
    private val eventos = mutableListOf<JSONObject>()
    private val confirmacoes = mutableListOf<JSONObject>()
    private val executados = LinkedHashSet<String>()
    private var reiniciarDepoisDeConfirmar = false

    fun iniciar() {
        evento("app_iniciado", JSONObject().put("versao", BuildConfig.VERSION_NAME))
        prefs.getString("ultimaFalha", null)?.let {
            evento("falha_app", JSONObject().put("erro", it.take(1500)))
            prefs.edit().remove("ultimaFalha").apply()
        }
        // Sem esperar a internet: se já tem programação salva, começa a tocar do que está na memória.
        prefs.getString("programacao", null)?.let { salvo ->
            try {
                val p = Programacao.deJson(JSONObject(salvo))
                if (p.vinculada && token != null) {
                    programacao = p
                    tela.aplicar(p, tocaveisProntos(p))
                }
            } catch (_: Exception) { }
        }
        escopo.launch { lacoPrincipal() }
        escopo.launch { lacoEstado() }
        escopo.launch { lacoAtualizacao() }
    }

    /** Confere atualização do app 1 min depois de abrir e depois a cada 6 horas. */
    private suspend fun lacoAtualizacao() {
        delay(60_000)
        while (escopo.isActive) {
            try {
                val nova = withContext(Dispatchers.IO) { Atualizador.conferir() }
                if (nova != null) {
                    if (!Atualizador.permitido(app)) {
                        erro("Atualização ${nova.numero} disponível: falta permitir 'Instalar apps desconhecidos' para o DM TV Player")
                    } else {
                        evento("atualizacao", JSONObject().put("de", BuildConfig.VERSION_CODE).put("para", nova.numero))
                        withContext(Dispatchers.IO) { Atualizador.baixarEInstalar(app, nova) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                erro("Falha na atualização do app: ${e.message ?: e.javaClass.simpleName}")
            }
            delay(6 * 3600_000L)
        }
    }

    fun parar() = escopo.cancel()

    fun sincronizarAgora() { sinalSinc.trySend(Unit) }

    private fun erro(msg: String) {
        if (erros.firstOrNull() == msg) return
        erros.addFirst(msg)
        while (erros.size > 10) erros.removeLast()
    }

    fun evento(tipo: String, detalhe: JSONObject? = null) {
        if (eventos.size >= 50) eventos.removeAt(0)
        eventos += JSONObject().put("tipo", tipo).apply { if (detalhe != null) put("detalhe", detalhe) }
    }

    private suspend fun esperar(ms: Long) {
        withTimeoutOrNull(ms) { sinalSinc.receive() }
    }

    private fun esquecerTv() {
        token = null
        programacao = null
        prefs.edit().remove("token").remove("programacao").remove("codigo").remove("codigoAte").apply()
    }

    private suspend fun parear() {
        tela.mostrarAviso("Conectando ao sistema…", "Aguarde um instante")
        val d = withContext(Dispatchers.IO) {
            Api.post("/api/tv/parear", null, JSONObject().put("versao", BuildConfig.VERSION_NAME))
        }
        val novo = d.getString("token")
        val codigo = d.getString("codigo")
        token = novo
        prefs.edit()
            .putString("token", novo)
            .putString("codigo", codigo)
            .putLong("codigoAte", System.currentTimeMillis() + 14 * 60_000L)
            .apply()
        tela.mostrarCodigo(codigo)
    }

    private suspend fun lacoPrincipal() {
        var falhas = 0
        while (escopo.isActive) {
            try {
                val tk = token
                if (tk == null) { parear(); continue }
                val d = withContext(Dispatchers.IO) { Api.get("/api/tv/programacao", tk) }
                online = true
                falhas = 0
                val p = Programacao.deJson(d)
                if (!p.vinculada) {
                    // Ainda esperando alguém digitar o código no painel.
                    val ate = prefs.getLong("codigoAte", 0L)
                    if (System.currentTimeMillis() > ate) { esquecerTv(); continue }
                    tela.mostrarCodigo(p.codigo ?: prefs.getString("codigo", "") ?: "")
                    esperar(5_000)
                    continue
                }
                if (programacao?.vinculada != true) evento("pareada", JSONObject().put("nome", p.nome))
                programacao = p
                prefs.edit().putString("programacao", d.toString()).remove("codigo").remove("codigoAte").apply()
                tela.aplicar(p, tocaveisProntos(p))
                baixarFaltando(tk, p)
                withContext(Dispatchers.IO) { cache.limpar(p.manter) }
                ultimaSinc = System.currentTimeMillis()
                prefs.edit().putLong("ultimaSinc", ultimaSinc).apply()
                esperar(60_000)
            } catch (e: ErroApi) {
                online = e.status != 0
                if (e.status == 401) {
                    erro("TV desvinculada no sistema; gerando novo código")
                    esquecerTv()
                    tela.aplicar(Programacao.deJson(JSONObject()), emptyList())
                    continue
                }
                erro(e.message ?: "Erro no sistema")
                esperar(espera(++falhas))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                online = false
                erro("Sem conexão com o sistema: ${e.message ?: e.javaClass.simpleName}")
                if (programacao == null && token != null && prefs.getString("codigo", null) == null) {
                    tela.mostrarAviso("Sem internet", "A TV volta a tocar assim que a conexão voltar")
                } else if (token == null) {
                    tela.mostrarAviso("Sem internet", "Conecte a TV ao Wi-Fi da loja para gerar o código")
                }
                esperar(espera(++falhas))
            }
        }
    }

    private fun espera(falhas: Int): Long = (10_000L * falhas).coerceAtMost(120_000L)

    private suspend fun baixarFaltando(tk: String, p: Programacao) {
        val faltam = p.videos.filter { tocavel(it) && !cache.pronto(it) }.distinctBy { it.id }
        for ((i, v) in faltam.withIndex()) {
            baixando = v.nome
            try {
                withContext(Dispatchers.IO) {
                    cache.baixar(tk, v) { pct ->
                        escopo.launch { tela.progresso("Baixando ${i + 1} de ${faltam.size}: ${v.nome} — $pct%") }
                    }
                }
                evento("download_ok", JSONObject().put("video", v.id).put("nome", v.nome))
                // Libera o vídeo para a lista assim que termina (entra no fim do vídeo atual).
                tela.aplicar(p, tocaveisProntos(p))
            } catch (e: ErroApi) {
                if (e.status == 401) throw e
                erro(e.message ?: "Falha no download")
                evento("download_erro", JSONObject().put("video", v.id).put("erro", e.message))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                erro(e.message ?: "Falha no download")
                evento("download_erro", JSONObject().put("video", v.id).put("erro", e.message))
            } finally {
                baixando = null
                tela.progresso(null)
            }
        }
    }

    private suspend fun lacoEstado() {
        while (escopo.isActive) {
            val tk = token
            if (tk != null && programacao?.vinculada == true) {
                val corpo = JSONObject()
                    .put("versao", BuildConfig.VERSION_NAME)
                    .put("tocando", tela.tocandoAgora() ?: JSONObject.NULL)
                    .put("usado", cache.usado())
                    .put("livre", cache.livre())
                    .put("erros", JSONArray((avisosFixos() + erros.toList()).take(10)))
                if (ultimaSinc > 0) corpo.put("sincEm", iso(ultimaSinc))
                val evs = eventos.toList()
                val conf = confirmacoes.toList()
                corpo.put("eventos", JSONArray(evs))
                corpo.put("comandos", JSONArray(conf))
                try {
                    val d = withContext(Dispatchers.IO) { Api.post("/api/tv/estado", tk, corpo) }
                    online = true
                    eventos.removeAll(evs.toSet())
                    confirmacoes.removeAll(conf.toSet())
                    erros.clear()
                    if (reiniciarDepoisDeConfirmar && conf.any { it.optBoolean("executado") }) {
                        tela.reiniciarApp()
                        return
                    }
                    processarComandos(d.optJSONArray("comandos") ?: JSONArray())
                } catch (e: ErroApi) {
                    if (e.status == 401) sincronizarAgora()
                    else erro(e.message ?: "Erro ao enviar o estado")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    online = false
                }
            }
            // Com confirmação pendente, avisa o sistema logo; senão, a cada 15 segundos.
            val ms = if (confirmacoes.isNotEmpty()) 1_000L else 15_000L
            withTimeoutOrNull(ms) { sinalEstado.receive() }
        }
    }

    private fun processarComandos(lista: JSONArray) {
        for (i in 0 until lista.length()) {
            val c = lista.optJSONObject(i) ?: continue
            val id = c.optString("id")
            if (id.isBlank() || id in executados) continue
            executados += id
            while (executados.size > 200) executados.remove(executados.first())
            val comando = c.optString("comando")
            val parametros = c.optJSONObject("parametros") ?: JSONObject()
            val resultado = try {
                when (comando) {
                    "sincronizar", "playlist" -> { sincronizarAgora(); "ok" }
                    "reiniciar_app" -> { reiniciarDepoisDeConfirmar = true; "reiniciando" }
                    else -> tela.executar(comando, parametros)
                }
            } catch (e: Exception) {
                "erro: ${e.message ?: e.javaClass.simpleName}"
            }
            evento("comando", JSONObject().put("comando", comando).put("resultado", resultado))
            confirmacoes += JSONObject().put("id", id).put("recebido", true).put("executado", true).put("resultado", resultado)
        }
        if (confirmacoes.isNotEmpty()) sinalEstado.trySend(Unit)
    }

    private fun iso(ms: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(ms))
    }
}

package br.com.dmebike.tv

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

@OptIn(UnstableApi::class)
class MainActivity : Activity(), Tela {
    private val amarelo = Color.parseColor("#FED401")
    private val cinza = Color.parseColor("#BDBDBD")

    private lateinit var raiz: FrameLayout
    private lateinit var palco: FrameLayout
    private lateinit var visor: PlayerView
    private lateinit var aviso: LinearLayout
    private lateinit var avisoTitulo: TextView
    private lateinit var avisoCodigo: TextView
    private lateinit var avisoDetalhe: TextView
    private lateinit var rodape: TextView
    private lateinit var progressoTxt: TextView

    private lateinit var player: ExoPlayer
    private lateinit var motor: Motor
    private val principal = Handler(Looper.getMainLooper())

    private var listaAtual: List<String> = emptyList()
    private var listaPendente: List<String>? = null
    private var repetirTudo = true
    private var pausadaPeloSistema = false
    private var rotacao = 0
    private var ajuste = "ajustar"
    private var nomeTv = ""
    private var ultimoVoltar = 0L
    private var idAnterior: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instalarReinicioEmFalha()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        montarTela()
        telaCheia()

        player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true)).build()
        player.volume = 1f
        visor.player = player
        player.addListener(ouvinte)

        motor = Motor(this, this)
        motor.iniciar()
        Guardiao.iniciar(this, abrir = false)
        pedirPermissaoDeAbrirSozinho()
    }

    override fun onResume() {
        super.onResume()
        Guardiao.telaAberta = true
        telaCheia()
        if (listaAtual.isNotEmpty() && !pausadaPeloSistema) player.play()
    }

    override fun onStop() {
        super.onStop()
        Guardiao.telaAberta = false
        player.pause()
    }

    override fun onDestroy() {
        motor.parar()
        player.release()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) telaCheia()
    }

    /* ───────────── Montagem da tela (sem XML) ───────────── */

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun texto(tam: Float, cor: Int, negrito: Boolean = false) = TextView(this).apply {
        setTextColor(cor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, tam)
        gravity = Gravity.CENTER
        if (negrito) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private fun montarTela() {
        raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        palco = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        visor = PlayerView(this).apply {
            useController = false
            setShutterBackgroundColor(Color.BLACK)
            setKeepContentOnPlayerReset(true)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
        }
        palco.addView(visor, FrameLayout.LayoutParams(-1, -1))
        raiz.addView(palco, FrameLayout.LayoutParams(-1, -1))
        // aviso, código e rodapé ficam dentro do palco: giram junto com a TV em pé

        aviso = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0E0E10"))
        }
        val marca = texto(54f, amarelo, true).apply { text = "DM e-BIKE"; letterSpacing = 0.06f }
        val sub = texto(18f, cinza).apply { text = "DM TV"; letterSpacing = 0.4f }
        avisoTitulo = texto(26f, Color.WHITE, true).apply { setPadding(0, dp(40f).toInt(), 0, 0) }
        avisoCodigo = texto(96f, Color.parseColor("#111111"), true).apply {
            letterSpacing = 0.25f
            background = GradientDrawable().apply { setColor(amarelo); cornerRadius = dp(18f) }
            setPadding(dp(48f).toInt(), dp(6f).toInt(), dp(36f).toInt(), dp(6f).toInt())
            visibility = View.GONE
        }
        avisoDetalhe = texto(20f, cinza).apply { setPadding(dp(40f).toInt(), dp(24f).toInt(), dp(40f).toInt(), 0) }
        aviso.addView(marca)
        aviso.addView(sub)
        aviso.addView(avisoTitulo)
        aviso.addView(avisoCodigo, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24f).toInt() })
        aviso.addView(avisoDetalhe)
        palco.addView(aviso, FrameLayout.LayoutParams(-1, -1))

        progressoTxt = texto(15f, cinza).apply {
            gravity = Gravity.END
            setPadding(0, 0, dp(28f).toInt(), dp(20f).toInt())
            visibility = View.GONE
        }
        palco.addView(progressoTxt, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        rodape = texto(16f, Color.WHITE).apply {
            setBackgroundColor(Color.parseColor("#CC0E0E10"))
            setPadding(dp(24f).toInt(), dp(14f).toInt(), dp(24f).toInt(), dp(14f).toInt())
            visibility = View.GONE
        }
        palco.addView(rodape, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(raiz)
        raiz.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) raiz.post { ajustarPalco() }
        }
        aplicarRotacao(getSharedPreferences("dmtv", Context.MODE_PRIVATE).getInt("rotacao", 0), forcar = true)
        mostrarAviso("Iniciando…", "")
    }

    @Suppress("DEPRECATION")
    private fun telaCheia() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    /* ───────────── Tela: chamado pelo motor ───────────── */

    override fun mostrarCodigo(codigo: String) {
        listaAtual = emptyList(); listaPendente = null
        player.stop(); player.clearMediaItems()
        aviso.visibility = View.VISIBLE
        avisoTitulo.text = "Vincule esta TV no Sistema DM e-Bike"
        avisoCodigo.text = codigo
        avisoCodigo.visibility = if (codigo.isNotBlank()) View.VISIBLE else View.GONE
        avisoDetalhe.text = "No sistema: DM TV › TVs › Vincular TV e digite o código acima.\nO código vale 15 minutos e é renovado sozinho." + avisoPermissao()
    }

    override fun mostrarAviso(titulo: String, detalhe: String) {
        if (listaAtual.isNotEmpty()) return // tocando: não cobre o vídeo
        aviso.visibility = View.VISIBLE
        avisoCodigo.visibility = View.GONE
        avisoTitulo.text = titulo
        avisoDetalhe.text = detalhe
    }

    override fun progresso(texto: String?) {
        progressoTxt.visibility = View.GONE
        if (texto != null && listaAtual.isEmpty()) {
            aviso.visibility = View.VISIBLE
            avisoCodigo.visibility = View.GONE
            avisoTitulo.text = "Preparando os vídeos da loja"
            avisoDetalhe.text = texto
        }
    }

    override fun aplicar(prog: Programacao, locais: List<VideoTv>) {
        nomeTv = prog.nome
        repetirTudo = prog.repetirTudo
        player.repeatMode = if (repetirTudo) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        aplicarRotacao(prog.rotacao)
        aplicarAjuste(prog.ajuste)

        val desejada = mutableListOf<String>()
        for (v in locais) repeat(v.repeticoes) { desejada += v.id }

        if (desejada.isEmpty()) {
            listaAtual = emptyList(); listaPendente = null
            player.stop(); player.clearMediaItems()
            if (!prog.vinculada) return
            mostrarAviso(
                if (prog.videos.isEmpty()) "Nenhum vídeo na programação agora" else "Preparando os vídeos da loja",
                if (prog.videos.isEmpty()) "Adicione vídeos em DM TV › Programação no sistema" else (motor.baixando?.let { "Baixando: $it" } ?: "Aguarde o download"),
            )
            return
        }

        val parado = listaAtual.isEmpty() || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE
        if (parado) {
            tocarLista(desejada, 0)
        } else if (desejada != listaAtual) {
            listaPendente = desejada // troca no fim do vídeo que está passando
        } else {
            listaPendente = null
        }
        definirPausa(prog.pausada)
    }

    private fun tocarLista(ids: List<String>, inicio: Int) {
        val itens = ids.map { id ->
            MediaItem.Builder().setMediaId(id).setUri(Uri.fromFile(motor.cache.arquivo(id))).build()
        }
        listaAtual = ids
        listaPendente = null
        player.setMediaItems(itens, inicio.coerceIn(0, itens.size - 1), 0L)
        player.prepare()
        player.playWhenReady = !pausadaPeloSistema
        aviso.visibility = View.GONE
        progressoTxt.visibility = View.GONE
    }

    private fun definirPausa(p: Boolean) {
        pausadaPeloSistema = p
        player.playWhenReady = !p
    }

    private fun aplicarRotacao(graus: Int, forcar: Boolean = false) {
        if (!forcar && graus == rotacao && palco.rotation == graus.toFloat()) return
        rotacao = graus
        getSharedPreferences("dmtv", Context.MODE_PRIVATE).edit().putInt("rotacao", graus).apply()
        ajustarPalco()
    }

    /** Gira o palco inteiro (vídeo, código e avisos). Refeito sempre que o tamanho da tela muda. */
    private fun ajustarPalco() {
        val w = raiz.width; val h = raiz.height
        if (w <= 0 || h <= 0) return
        val deitado = rotacao == 90 || rotacao == 270
        val lp = if (deitado) FrameLayout.LayoutParams(h, w, Gravity.CENTER) else FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)
        val atual = palco.layoutParams as? FrameLayout.LayoutParams
        if (atual == null || atual.width != lp.width || atual.height != lp.height) palco.layoutParams = lp
        palco.rotation = rotacao.toFloat()
    }

    private fun aplicarAjuste(a: String) {
        ajuste = a
        visor.resizeMode = if (a == "preencher") AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    override fun executar(comando: String, parametros: JSONObject): String = when (comando) {
        "reproduzir", "retomar" -> { definirPausa(false); if (player.playbackState == Player.STATE_ENDED) player.seekTo(0, 0L); "ok" }
        "pausar" -> { definirPausa(true); "ok" }
        "reiniciar_playlist" -> {
            if (listaAtual.isEmpty()) "sem vídeos" else { tocarLista(listaAtual, 0); "ok" }
        }
        "orientacao" -> {
            val g = parametros.optInt("rotacao", rotacao)
            if (g in listOf(0, 90, 180, 270)) { aplicarRotacao(g); "ok" } else "rotação inválida"
        }
        else -> "comando desconhecido"
    }

    override fun tocandoAgora(): String? =
        if (player.isPlaying) player.currentMediaItem?.mediaId else null

    override fun reiniciarApp() {
        agendarAbertura(1500)
        finishAffinity()
        Process.killProcess(Process.myPid())
        exitProcess(0)
    }

    /* ───────────── Player ───────────── */

    private val ouvinte = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val anterior = idAnterior
            idAnterior = mediaItem?.mediaId
            val pend = listaPendente ?: return
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
            // Um vídeo acabou: entra a programação nova, continuando depois do vídeo que acabou de passar.
            val pos = anterior?.let { pend.indexOf(it) } ?: -1
            val inicio = if (pos >= 0) (pos + 1) % pend.size else 0
            principal.post { tocarLista(pend, inicio) }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
                val pend = listaPendente
                if (pend != null) { tocarLista(pend, 0); return }
                if (!repetirTudo) {
                    listaAtual = emptyList()
                    mostrarAviso("Programação concluída", "A TV volta a tocar quando a programação for atualizada")
                    motor.sincronizarAgora()
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId
            val formato = error.errorCode in 4000..4999 ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
            if (id != null) {
                if (formato) {
                    // A TV não decodifica este vídeo (ex.: 4K/HEVC/HDR do iPhone): não baixa de novo, avisa o painel.
                    motor.marcarNaoToca(id, error.errorCodeName)
                } else {
                    motor.evento("erro_reproducao", JSONObject().put("video", id).put("erro", error.errorCodeName))
                    motor.cache.apagar(id) // arquivo com problema: baixa de novo
                }
            }
            val restante = listaAtual.filter { it != id }
            if (restante.isEmpty()) {
                listaAtual = emptyList()
                mostrarAviso(
                    if (formato) "Esta TV não consegue tocar o vídeo enviado" else "Não foi possível tocar o vídeo",
                    if (formato) "Envie o vídeo em MP4 (H.264) 1080p pelo sistema" else "Baixando de novo…",
                )
            } else {
                val pos = player.currentMediaItemIndex.coerceAtMost(restante.size - 1)
                principal.post { tocarLista(restante, pos) }
            }
            motor.sincronizarAgora()
        }
    }

    /* ───────────── Controle remoto ───────────── */

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val agora = System.currentTimeMillis()
            if (agora - ultimoVoltar < 3000) { finish(); return true }
            ultimoVoltar = agora
            mostrarRodape("Aperte VOLTAR de novo para sair do DM TV Player")
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return super.onKeyDown(keyCode, event)
        }
        mostrarRodape(null)
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO) motor.sincronizarAgora()
        return true
    }

    private val esconderRodape = Runnable { rodape.visibility = View.GONE }

    private fun mostrarRodape(extra: String?) {
        val hora = if (motor.ultimaSinc > 0) SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date(motor.ultimaSinc)) else "ainda não"
        val partes = mutableListOf(
            "DM TV Player ${BuildConfig.VERSION_NAME}",
            nomeTv.ifBlank { "TV" },
            "${listaAtual.distinct().size} vídeo(s)",
            if (motor.online) "online" else "sem conexão",
            "sincronizado: $hora",
            if (podeAbrirSozinho()) "abre sozinho: sim" else "abre sozinho: falta permissão",
            if (Atualizador.permitido(this@MainActivity)) "atualiza sozinho: sim" else "atualiza sozinho: falta permissão",
        )
        motor.baixando?.let { partes += "baixando: $it" }
        rodape.text = (if (extra != null) "$extra\n" else "") + partes.joinToString("   |   ")
        rodape.visibility = View.VISIBLE
        principal.removeCallbacks(esconderRodape)
        principal.postDelayed(esconderRodape, 8000)
    }

    /* ───────────── Abrir sozinho e se recuperar ───────────── */

    private fun podeAbrirSozinho(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(this)

    private fun avisoPermissao(): String = if (podeAbrirSozinho()) "" else
        "\n\nPara a TV abrir este app sozinha: Configurações › Apps › Acesso especial › Sobrepor a outros apps › DM TV Player › ativar."

    private fun pedirPermissaoDeAbrirSozinho() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (Settings.canDrawOverlays(this)) { pedirPermissaoDeAtualizar(); return }
        val prefs = getSharedPreferences("dmtv", Context.MODE_PRIVATE)
        val chave = "pediuSobreposicao_${BuildConfig.VERSION_CODE}"
        if (prefs.getBoolean(chave, false)) { pedirPermissaoDeAtualizar(); return }
        prefs.edit().putBoolean(chave, true).apply()
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    /** Na segunda abertura (depois da permissão de sobrepor), pede a de instalar atualizações. */
    private fun pedirPermissaoDeAtualizar() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || Atualizador.permitido(this)) return
        val prefs = getSharedPreferences("dmtv", Context.MODE_PRIVATE)
        val chave = "pediuInstalar_${BuildConfig.VERSION_CODE}"
        if (prefs.getBoolean(chave, false)) return
        prefs.edit().putBoolean(chave, true).apply()
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
        }
    }

    private fun agendarAbertura(ms: Long) {
        val pi = PendingIntent.getActivity(
            this, 7,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.set(AlarmManager.RTC, System.currentTimeMillis() + ms, pi)
    }

    private fun instalarReinicioEmFalha() {
        val padrao = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                getSharedPreferences("dmtv", Context.MODE_PRIVATE).edit()
                    .putString("ultimaFalha", android.util.Log.getStackTraceString(e)).commit()
            } catch (_: Throwable) { }
            try { agendarAbertura(3000) } catch (_: Throwable) { }
            padrao?.uncaughtException(t, e) ?: exitProcess(2)
        }
    }
}

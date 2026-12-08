package dz.autoprodz.launcher

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.text.Normalizer
import java.util.Locale

data class AlgerianStation(
    val id: String,
    val name: String,
    val subtitle: String,
    val streamUrl: String,
    val keywords: List<String>
)

object AlgerianRadioEngine {

    val STATIONS: List<AlgerianStation> = listOf(
        AlgerianStation(
            id = "chaine1",
            name = "Chaîne 1 (القناة الأولى)",
            subtitle = "Généraliste · Arabe · Nationale",
            streamUrl = "https://webradio1.tda.dz:8001/Chaine1_64K.mp3",
            keywords = listOf("chaine 1", "chaîne 1", "chaine1", "radio 1", "el oula", "الأولى", "القناة الاولى", "القناة الأولى")
        ),
        AlgerianStation(
            id = "chaine2",
            name = "Chaîne 2 (القناة الثانية)",
            subtitle = "Tamazight · Nationale",
            streamUrl = "https://webradio2.tda.dz:8001/Chaine2_64K.mp3",
            keywords = listOf("chaine 2", "chaîne 2", "chaine2", "tamazight", "kabyle", "الثانية", "القناة الثانية")
        ),
        AlgerianStation(
            id = "chaine3",
            name = "Chaîne 3",
            subtitle = "Français · Info & Musique",
            streamUrl = "https://webradio1.tda.dz:8001/Chaine3_64K.mp3",
            keywords = listOf("chaine 3", "chaîne 3", "chaine3", "الثالثة", "القناة الثالثة")
        ),
        AlgerianStation(
            id = "jilfm",
            name = "Jil FM (جيل أف أم)",
            subtitle = "Jeunesse · Hits & Sport",
            streamUrl = "https://webradio1.tda.dz:8001/Jeunesse_64K.mp3",
            keywords = listOf("jil fm", "jilfm", "jil", "jeunesse", "جيل")
        ),
        AlgerianStation(
            id = "coran",
            name = "Radio Coran (القرآن الكريم)",
            subtitle = "Récitation & Programmes Religieux",
            streamUrl = "https://webradio1.tda.dz:8001/Coran_64K.mp3",
            keywords = listOf("coran", "quran", "koran", "القرآن", "قران", "إذاعة القرآن")
        ),
        AlgerianStation(
            id = "elbahdja",
            name = "Radio El Bahdja (البهجة)",
            subtitle = "Alger · Chaâbi & Culture",
            streamUrl = "https://webradio3.tda.dz:8001/ElBahdja_64K.mp3",
            keywords = listOf("el bahdja", "bahdja", "radio alger", "chaabi", "البهجة", "الجزائر")
        ),
        AlgerianStation(
            id = "mascara",
            name = "Radio Mascara (إذاعة معسكر)",
            subtitle = "Locale · Wilaya 29",
            streamUrl = "https://webradio1.tda.dz:8001/Mascara_64K.mp3",
            keywords = listOf("mascara", "معسكر")
        ),
        AlgerianStation(
            id = "oran",
            name = "Radio Oran (إذاعة وهران)",
            subtitle = "Locale · El Bahia 31",
            streamUrl = "https://webradio2.tda.dz:8001/Oran_64K.mp3",
            keywords = listOf("oran", "wahran", "el bahia", "وهران")
        ),
        AlgerianStation(
            id = "constantine",
            name = "Radio Constantine (قسنطينة)",
            subtitle = "Locale · Cirta 25",
            streamUrl = "https://webradio3.tda.dz:8001/Constantine_64K.mp3",
            keywords = listOf("constantine", "cirta", "قسنطينة")
        ),
        AlgerianStation(
            id = "setif",
            name = "Radio Sétif (إذاعة سطيف)",
            subtitle = "Locale · Wilaya 19",
            streamUrl = "https://webradio3.tda.dz:8001/Setif_64K.mp3",
            keywords = listOf("setif", "sétif", "سطيف")
        ),
        AlgerianStation(
            id = "tizi",
            name = "Radio Tizi Ouzou (تيزي وزو)",
            subtitle = "Locale · Wilaya 15",
            streamUrl = "https://webradio2.tda.dz:8001/TiziOuzou_64K.mp3",
            keywords = listOf("tizi ouzou", "tizi", "تيزي وزو")
        ),
        AlgerianStation(
            id = "tlemcen",
            name = "Radio Tlemcen (إذاعة تلمسان)",
            subtitle = "Locale · Wilaya 13",
            streamUrl = "https://webradio1.tda.dz:8001/Tlemcen_64K.mp3",
            keywords = listOf("tlemcen", "تلمسان")
        ),
        AlgerianStation(
            id = "annaba",
            name = "Radio Annaba (إذاعة عنابة)",
            subtitle = "Locale · Wilaya 23",
            streamUrl = "https://webradio1.tda.dz:8001/Annaba_64K.mp3",
            keywords = listOf("annaba", "عنابة")
        ),
        AlgerianStation(
            id = "blida",
            name = "Radio Blida (إذاعة البليدة)",
            subtitle = "Locale · Wilaya 09",
            streamUrl = "https://webradio3.tda.dz:8001/Blida_64K.mp3",
            keywords = listOf("blida", "البليدة")
        ),
        AlgerianStation(
            id = "zaman",
            name = "Zaman FM (زمان أف أم)",
            subtitle = "Patrimoine & Classiques DZ",
            streamUrl = "https://webradio2.tda.dz:8001/Zamen_64K.mp3",
            keywords = listOf("zaman", "zamen", "زمان")
        ),
        AlgerianStation(
            id = "internationale",
            name = "Algérie Internationale",
            subtitle = "Actualités & International",
            streamUrl = "https://webradio3.tda.dz:8001/Internationale_64K.mp3",
            keywords = listOf("internationale", "international", "الدولية")
        ),
        AlgerianStation(
            id = "culture",
            name = "Radio Culture (الثقافية)",
            subtitle = "Culture & Littérature",
            streamUrl = "https://webradio3.tda.dz:8001/Culture_64K.mp3",
            keywords = listOf("radio culture", "culturelle", "الثقافية")
        ),
        AlgerianStation(
            id = "beurfm",
            name = "Beur FM",
            subtitle = "Maghreb & Raï · Direct",
            streamUrl = "https://beurfm.ice.infomaniak.ch/beurfm-high.mp3",
            keywords = listOf("beur fm", "beurfm", "beur")
        )
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var audioFocusReq: Any? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }

    var currentStation: AlgerianStation? = null
        private set
    var isPlaying: Boolean = false
        private set
    var isBuffering: Boolean = false
        private set
    var statusText: String = "Arrêtée"
        private set

    private var listener: (() -> Unit)? = null

    fun setStateListener(l: (() -> Unit)?) {
        listener = l
    }

    fun currentAudioSessionId(): Int? {
        return try {
            val mp = mediaPlayer ?: return null
            val sid = mp.audioSessionId
            if (sid > 0) sid else null
        } catch (_: Exception) {
            null
        }
    }

    private fun notifyState() {
        mainHandler.post { listener?.invoke() }
    }

    fun getLastStation(prefs: SharedPreferences): AlgerianStation {
        val savedId = prefs.getString("last_dz_radio_id", "jilfm") ?: "jilfm"
        return STATIONS.find { it.id == savedId } ?: STATIONS.first()
    }

    fun findStationByQuery(query: String?): AlgerianStation? {
        val q = normalize(query ?: "")
        if (q.isBlank()) return null
        for (st in STATIONS) {
            if (normalize(st.name) == q) return st
            val matched = st.keywords.any { kw ->
                val nkw = normalize(kw)
                if (nkw.isBlank()) {
                    false
                } else if (nkw.all { it.code < 128 }) {
                    Regex("\\b${Regex.escape(nkw)}\\b").containsMatchIn(q)
                } else {
                    q.contains(nkw)
                }
            }
            if (matched) return st
        }
        return null
    }

    fun playStation(context: Context, prefs: SharedPreferences, station: AlgerianStation) {
        stop(keepStationRef = true)
        currentStation = station
        isBuffering = true
        isPlaying = false
        statusText = "Connexion à ${station.name}..."
        prefs.edit().putString("last_dz_radio_id", station.id).apply()
        notifyState()

        try {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager = am
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                audioFocusReq = req
                am?.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am?.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        } catch (_: Exception) {}

        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(station.streamUrl)
            mp.setOnPreparedListener { player ->
                if (mediaPlayer !== player) return@setOnPreparedListener
                isBuffering = false
                isPlaying = true
                statusText = "En direct · ${station.name}"
                try {
                    player.setVolume(1.0f, 1.0f)
                    player.start()
                    AudioEqualizer.applySaved(context.applicationContext, player.audioSessionId)
                } catch (_: Exception) {
                    isPlaying = false
                    statusText = "Erreur lecture audio"
                }
                notifyState()
            }
            mp.setOnErrorListener { player, _, _ ->
                if (mediaPlayer !== player) return@setOnErrorListener true
                isBuffering = false
                isPlaying = false
                statusText = "Flux indisponible (vérifiez Wi-Fi / 4G)"
                notifyState()
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            isBuffering = false
            isPlaying = false
            statusText = "Impossible de lire ${station.name}"
            notifyState()
        }
    }

    fun setDucked(ducked: Boolean) {
        try {
            val v = if (ducked) 0.12f else 1.0f
            mediaPlayer?.setVolume(v, v)
        } catch (_: Exception) {}
    }

    fun stop(keepStationRef: Boolean = false) {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {}
        try {
            mediaPlayer?.reset()
            mediaPlayer?.release()
        } catch (_: Exception) {}
        mediaPlayer = null
        isPlaying = false
        isBuffering = false
        if (!keepStationRef) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val req = audioFocusReq as? AudioFocusRequest
                    if (req != null) audioManager?.abandonAudioFocusRequest(req)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager?.abandonAudioFocus(focusListener)
                }
            } catch (_: Exception) {}
            audioFocusReq = null
            statusText = "Radio arrêtée"
        }
        notifyState()
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.getDefault()), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }
}

package com.lastwave.app.ui.otherworldly

import android.app.Application
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lastwave.app.data.otherworldly.FilmChapter
import com.lastwave.app.data.otherworldly.OtherworldlyController
import com.lastwave.app.data.otherworldly.StoredCapsule
import com.lastwave.app.data.otherworldly.TasteSnapshot
import com.lastwave.app.data.otherworldly.VinylResult
import com.lastwave.app.data.otherworldly.engine.GeoMath
import com.lastwave.app.data.otherworldly.engine.Physiology
import com.lastwave.app.data.otherworldly.engine.SceneMath
import com.lastwave.app.data.otherworldly.engine.TasteEngine
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.util.FileExportHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class OtherworldlyViewModel @Inject constructor(
    application: Application,
    private val controller: OtherworldlyController,
    private val player: MusicPlayer,
    private val fileExport: FileExportHelper,
) : AndroidViewModel(application) {

    val prefs = controller.prefs
    val playerState = player.state
    val heartRate = controller.heartRate
    val zone = controller.zone
    val deafLevels = controller.deafLevels
    val skinPattern = controller.skinPattern
    val deafCaption = controller.caption
    val transparencyCaption = controller.transparencyCaption
    val cabinGains = controller.cabinGains
    val attestationBlocks = controller.attestationBlocks
    val attestationHead = controller.attestationHead
    val hearing = controller.hearing
    val stepsPerMinute = controller.stepsPerMinute
    val sayItSummary = controller.sayItSummary

    private val _snapshot = MutableStateFlow<TasteSnapshot?>(null)
    val snapshot: StateFlow<TasteSnapshot?> = _snapshot.asStateFlow()

    private val _partner = MutableStateFlow<List<TrackStat>>(emptyList())
    val partner: StateFlow<List<TrackStat>> = _partner.asStateFlow()

    private val _film = MutableStateFlow<List<FilmChapter>>(emptyList())
    val film: StateFlow<List<FilmChapter>> = _film.asStateFlow()

    private val _humContour = MutableStateFlow<List<Float>>(emptyList())
    val humContour: StateFlow<List<Float>> = _humContour.asStateFlow()

    private val _vinyl = MutableStateFlow<VinylResult?>(null)
    val vinyl: StateFlow<VinylResult?> = _vinyl.asStateFlow()

    private val _scene = MutableStateFlow<SceneMath.Reading?>(null)
    val scene: StateFlow<SceneMath.Reading?> = _scene.asStateFlow()

    private val _certJson = MutableStateFlow<String?>(null)
    val certJson: StateFlow<String?> = _certJson.asStateFlow()

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _snapshot.value = controller.loadTaste()
            _film.value = controller.filmChapters()
        }
    }

    fun setStatus(msg: String) { _status.value = msg }

    fun controllerUpdate(transform: (com.lastwave.app.data.otherworldly.OtherworldlyPrefs) -> com.lastwave.app.data.otherworldly.OtherworldlyPrefs) =
        controller.updatePrefs(transform)

    // DJ memory / people / capsules passthrough
    fun setStory(trackKey: String, text: String) = controller.setStory(trackKey, text)
    fun addPersonTrack(person: String, trackKey: String) = controller.addPersonTrack(person, trackKey)
    fun narrateNow() = controller.narrateCurrentNow()
    fun applySayIt(text: String): String {
        val parsed = controller.applySayIt(text)
        return controller.sayItSummary.value.ifBlank { "Heard: ${parsed.rawText}" }
    }
    fun handleWhisper(text: String): String = controller.handleWhisper(text)
    fun clearSayItVocal() = controller.clearSayItVocal()

    // Queues
    fun playForeverMix(seed: Long = System.currentTimeMillis()) {
        val snap = _snapshot.value ?: return
        val mix = TasteEngine.foreverMix(snap.stats, snap.features, length = 30, seed = seed)
        controller.playStats(mix, "Forever Mix")
        _status.value = "Forever Mix queued — ${mix.size} tracks, never repeating in this journey."
    }

    fun playEra(yearsBack: Int) {
        val snap = _snapshot.value ?: return
        val era = TasteEngine.eraProfile(snap.stats, snap.events, yearsBack)
        controller.playStats(era, TasteEngine.eraLabel(snap.events, yearsBack))
        _status.value = "${TasteEngine.eraLabel(snap.events, yearsBack)} — ${era.size} tracks."
    }

    fun playFusion() {
        val snap = _snapshot.value ?: return
        val fused = TasteEngine.fusionMine(snap.stats, _partner.value)
        controller.playStats(fused, "Two-Taste Fusion")
        _status.value = "Fusion queued — ${fused.size} compromise tracks."
    }

    fun playRoutineShelf() {
        val snap = _snapshot.value ?: return
        val keys = TasteEngine.routineShelf(snap.events, System.currentTimeMillis())
        val byKey = snap.stats.associateBy { it.trackKey }
        val shelf = keys.mapNotNull { byKey[it] }
        controller.playStats(shelf, "Your routine shelf")
        _status.value = "Routine shelf — tracks you play at this hour."
    }

    fun playPerson(person: String) {
        val snap = _snapshot.value ?: return
        val keys = controller.decodePeople(controller.prefs.value.peopleJson)[person].orEmpty()
        val byKey = snap.stats.associateBy { it.trackKey }
        val tracks = keys.mapNotNull { byKey[it] }
        controller.playStats(tracks, "With $person")
        _status.value = if (tracks.isEmpty()) "No shared tracks for $person yet." else "Your soundtrack with $person — ${tracks.size} tracks."
    }

    fun playForecastMix() {
        val snap = _snapshot.value ?: return
        val forecast = TasteEngine.weatherForecast(snap.events, snap.features, System.currentTimeMillis()) ?: 0.5f
        val mix = TasteEngine.foreverMix(snap.stats, snap.features, length = 20, seed = 7L, startEnergy = forecast, endEnergy = forecast)
        controller.playStats(mix, "Tomorrow's forecast mix")
    }

    fun exportTasteShare() {
        val snap = _snapshot.value ?: return
        fileExport.shareText(controller.exportMyTasteJson(snap), "My LastWave taste", "Share my taste")
    }

    fun importPartnerJson(raw: String) {
        val parsed = controller.parsePartnerTaste(raw)
        if (parsed == null) {
            _status.value = "Could not read that taste file."
        } else {
            _partner.value = parsed
            _status.value = "Taste imported — ${parsed.size} tracks. Fusion is ready."
        }
    }

    fun compatibility(trackKey: String): Float {
        val snap = _snapshot.value ?: return 0f
        return controller.compatibilityFor(snap.stats, _partner.value, trackKey)
    }

    fun narrateFilm() {
        val chapters = _film.value
        if (chapters.isEmpty()) return
        val text = chapters.joinToString(" ") { "${it.title}. ${it.narration}" }
        controller.voiceHost.speak(text)
    }

    // Attestation
    fun startAttestation() {
        controller.startAttestation()
        _status.value = "Attestation recording — blocks are being hashed as they route to output."
    }

    fun stopAttestation(routeNote: String) {
        val (cert, jsonText) = controller.stopAttestation(routeNote)
        _certJson.value = jsonText
        _status.value = "Certificate minted: ${cert.blockCount} blocks, head ${cert.headHashHex.take(16)}…"
    }

    fun shareCertificate() {
        val text = _certJson.value ?: return
        fileExport.shareText(text, "Bit-Perfect certificate", "Share proof of bit-perfect")
    }

    // Hearing
    fun playSweepTone(freqHz: Double) = controller.capture.playTone(freqHz)

    fun setThreshold(ear: String, freqHz: Double, db: Double?) = controller.setHearingThreshold(ear, freqHz, db)

    fun measureSeal(ear: String) {
        viewModelScope.launch {
            _status.value = "Seal check: chirp playing, mic listening…"
            val score = controller.capture.measureSeal()
            if (score >= 0f) {
                controller.setSealScore(ear, score)
                _status.value = "Seal check ($ear): ${(score * 100).toInt()}% relative response. Re-seat the bud and retest if low."
            } else {
                _status.value = "Seal check failed — microphone permission or a silent room is needed."
            }
        }
    }

    // Capture actions
    fun captureHum() {
        viewModelScope.launch {
            _status.value = "Listening… hum now."
            _humContour.value = controller.capture.captureHumContour()
            _status.value = "Contour captured (${_humContour.value.count { it > 0f }} voiced frames)."
        }
    }

    fun captureVinyl(seconds: Float = 45f) {
        viewModelScope.launch {
            _status.value = "Recording vinyl… ${seconds.toInt()}s. Keep the needle steady."
            _vinyl.value = controller.capture.captureVinyl(seconds)
            val v = _vinyl.value
            _status.value = if (v == null) "Vinyl capture failed (microphone?)." else "Captured + decrackled. Splits at ${v.splitsSec.map { "%.1fs".format(it) }.joinToString()}"
        }
    }

    fun shareFile(file: File, mime: String) {
        val ctx = getApplication<Application>()
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(intent, "Share recording").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun captureLoop() {
        viewModelScope.launch {
            _status.value = "Recording your take…"
            controller.capture.captureLoopTake()
            _status.value = "Take captured (${controller.capture.loopTakeSeconds().toInt()}s). Tap play to loop it."
        }
    }

    fun playLoop() = controller.capture.playLoopTake()
    fun stopLoop() = controller.capture.stopLoopTake()
    fun playReplay() = controller.capture.playRoomReplay()

    fun enhanceConcertFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null) { _status.value = "Could not read that file."; return@launch }
            val rebuilt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                controller.capture.enhanceConcertWav(bytes)
            }
            if (rebuilt == null) {
                _status.value = "Only WAV (PCM16) recordings can be rebuilt here."
                return@launch
            }
            val out = File(ctx.cacheDir, "concert-rebuilt-${System.currentTimeMillis()}.wav")
            out.writeBytes(rebuilt)
            _vinyl.value = VinylResult(out, emptyList(), "WAV rebuilt (de-rumbled + gated)")
            _status.value = "Rebuilt — tap share on the recording card to keep it."
        }
    }

    fun analyzeScenePixels(pixels: IntArray) {
        val luma = SceneMath.lumaFromArgb(pixels)
        _scene.value = SceneMath.read(luma, null)
        val r = _scene.value
        if (r != null) _status.value = "Scene: ${r.label} (~${r.suggestedTempoBpm} BPM)"
    }

    fun enqueueForScene() {
        val r = _scene.value ?: return
        val snap = _snapshot.value ?: return
        val target = (r.suggestedTempoBpm - 70) / 60f
        val pick = snap.stats.filter { it.playCount >= 2 }
            .minByOrNull { kotlin.math.abs((snap.features[it.trackKey]?.intensity ?: 0.5f) - target.coerceIn(0f, 1f)) }
        if (pick != null) {
            controller.playNextStats(listOf(pick))
            _status.value = "Queued a ${r.suggestedTempoBpm} BPM-energy match for this room."
        }
    }

    // Places
    fun currentCapsule(label: String, title: String, artist: String, trackKey: String): StoredCapsule? {
        val ctx = getApplication<Application>()
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) ?: return null
        return StoredCapsule(
            id = "cap-${System.currentTimeMillis()}",
            label = label.ifBlank { "A place you love" },
            latitude = loc.latitude, longitude = loc.longitude,
            trackKey = trackKey, title = title, artist = artist,
        )
    }

    fun addCapsule(c: StoredCapsule) {
        controller.addCapsule(c)
        _status.value = "Sealed: “${c.title}” plays when you return to ${c.label}."
    }

    fun removeCapsule(id: String) = controller.removeCapsule(id)

    fun capsuleDistanceMeters(c: StoredCapsule): Double? {
        val ctx = getApplication<Application>()
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) ?: return null
        return GeoMath.distanceMeters(loc.latitude, loc.longitude, c.latitude, c.longitude)
    }

    fun breathPhaseNow(): Float = Physiology.breathPhase(System.currentTimeMillis())

    fun controllerPlayStats(tracks: List<TrackStat>, label: String) = controller.playStats(tracks, label)

    fun capsules(): List<StoredCapsule> = controller.decodeCapsules(controller.prefs.value.capsulesJson)

    fun loopSeconds(): Float = controller.capture.loopTakeSeconds()

    /** Photo Resurrection (5.3): era playlist from a photo's EXIF date, via real history. */
    fun playPhotoEra(photoDateMs: Long) {
        val snap = _snapshot.value ?: return
        val window = 45L * 86_400_000L
        val inWindow = snap.events.filter { kotlin.math.abs(it.atMs - photoDateMs) <= window }
        if (inWindow.isEmpty()) {
            _status.value = "Nothing in your history around that date yet."
            return
        }
        val keys = inWindow.groupingBy { it.trackKey }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(20)
        val byKey = snap.stats.associateBy { it.trackKey }
        val era = keys.mapNotNull { byKey[it] }
        controller.playStats(era, "That era")
        _status.value = "That era — ${era.size} tracks from around your photo's date."
    }

    fun peopleMap(): Map<String, List<String>> = controller.decodePeople(controller.prefs.value.peopleJson)

    fun storiesMap(): Map<String, String> = controller.decodeStories(controller.prefs.value.storiesJson)
}

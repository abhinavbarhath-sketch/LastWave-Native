package com.lastwave.app.data.otherworldly

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.lastwave.app.data.autoeq.AutoEqController
import com.lastwave.app.data.autoeq.PeqFilter
import com.lastwave.app.data.autoeq.PeqFilterType
import com.lastwave.app.data.local.db.ListeningHistoryDao
import com.lastwave.app.data.local.db.listeningTrackKey
import com.lastwave.app.data.otherworldly.engine.AttestationChain
import com.lastwave.app.data.otherworldly.engine.BandMeter
import com.lastwave.app.data.otherworldly.engine.CabinCompensator
import com.lastwave.app.data.otherworldly.engine.DeafMapping
import com.lastwave.app.data.otherworldly.engine.DspRepair
import com.lastwave.app.data.otherworldly.engine.EqBand
import com.lastwave.app.data.otherworldly.engine.GeoMath
import com.lastwave.app.data.otherworldly.engine.HearingCurve
import com.lastwave.app.data.otherworldly.engine.ListenEvent
import com.lastwave.app.data.otherworldly.engine.Physiology
import com.lastwave.app.data.otherworldly.engine.PlaceCapsule
import com.lastwave.app.data.otherworldly.engine.SayItConstraints
import com.lastwave.app.data.otherworldly.engine.SayItParser
import com.lastwave.app.data.otherworldly.engine.SkinPattern
import com.lastwave.app.data.otherworldly.engine.SkipEvent
import com.lastwave.app.data.otherworldly.engine.SkipPredictor
import com.lastwave.app.data.otherworldly.engine.TasteEngine
import com.lastwave.app.data.otherworldly.engine.TasteFeatures
import com.lastwave.app.data.otherworldly.engine.TrackStat
import com.lastwave.app.data.otherworldly.engine.TransparencyLogic
import com.lastwave.app.playback.MusicPlayer
import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.playback.otherworldly.AttestationTap
import com.lastwave.app.playback.otherworldly.DeafBandController
import com.lastwave.core.sync.WearBodyConfig
import com.lastwave.core.sync.WearHeartRate
import com.lastwave.core.sync.WearableProtocol
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

data class TasteSnapshot(
    val stats: List<TrackStat>,
    val events: List<ListenEvent>,
    val features: Map<String, TasteFeatures>,
)

data class FilmChapter(val title: String, val narration: String, val atMs: Long, val trackTitle: String)

data class VinylResult(val file: File, val splitsSec: List<Float>, val formatLabel: String)

/**
 * Orchestrates every Otherworldly feature behind one state machine. Pure
 * engines decide; this class owns Android adapters (mic, TTS, location,
 * Wear Data Layer, player) and the single EQ overlay writer. Features whose
 * sensor/permission is missing stay inert and say so in the UI — nothing
 * here fakes a signal it did not measure.
 */
@Singleton
class OtherworldlyController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerProvider: dagger.Lazy<MusicPlayer>,
    private val historyDao: ListeningHistoryDao,
    private val autoEqController: AutoEqController,
    private val attestationTap: AttestationTap,
    private val deafBandController: DeafBandController,
) {
    private val player get() = playerProvider.get()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = OtherworldlyStore(context)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val storeMutex = Mutex()

    private val _prefs = MutableStateFlow(OtherworldlyPrefs())
    val prefs: StateFlow<OtherworldlyPrefs> = _prefs.asStateFlow()
    val mic = MicPipeline(context, scope)
    val capture = OtherworldlyCapture(context, mic, scope)
    val voiceHost = VoiceHost(context)

    private val _heartRate = MutableStateFlow<WearHeartRate?>(null)
    val heartRate: StateFlow<WearHeartRate?> = _heartRate.asStateFlow()

    private val _zone = MutableStateFlow(Physiology.HeartZone.REST)
    val zone: StateFlow<Physiology.HeartZone> = _zone.asStateFlow()

    private val _skinPattern = MutableStateFlow<SkinPattern?>(null)
    val skinPattern: StateFlow<SkinPattern?> = _skinPattern.asStateFlow()

    private val _caption = MutableStateFlow<String?>(null)
    val caption: StateFlow<String?> = _caption.asStateFlow()

    private val _transparencyCaption = MutableStateFlow<String?>(null)
    val transparencyCaption: StateFlow<String?> = _transparencyCaption.asStateFlow()

    private val _cabinGains = MutableStateFlow<List<EqBand>>(emptyList())
    val cabinGains: StateFlow<List<EqBand>> = _cabinGains.asStateFlow()

    private val _hearing = MutableStateFlow(StoredHearing())
    val hearing: StateFlow<StoredHearing> = _hearing.asStateFlow()

    private val _sayItVocalGainDb = MutableStateFlow<Double?>(null)
    val sayItSummary = MutableStateFlow("")

    private val cabinCompensator = CabinCompensator()
    private val transparencyLogic = TransparencyLogic()
    private val zoneStabilizer = Physiology.ZoneStabilizer()
    private val ducks = DuckCoordinator(playerProvider)
    private var lastPhysioInterventionMs = 0L
    private var routineShelfFiredForDay = -1L
    private val firedCapsules = HashSet<String>()
    private var locationListener: LocationListener? = null
    private var stepListener: SensorEventListener? = null
    private val _stepsPerMinute = MutableStateFlow(0f)
    val stepsPerMinute: StateFlow<Float> = _stepsPerMinute.asStateFlow()
    private var lastStepCount = -1L
    private var lastStepAtMs = 0L

    val deafLevels = deafBandController.levels
    val attestationBlocks = attestationTap.blockCount
    val attestationHead = attestationTap.headHash
    val isAttesting: Boolean get() = attestationTap.isRecording

    init {
        voiceHost.init()
        scope.launch {
            store.prefs.collect { p ->
                _prefs.value = p
                applyFeatureStates(p)
            }
        }
        scope.launch { startTrackObserver() }
        scope.launch { startMicFeatures() }
        scope.launch { startEqOverlay() }
        scope.launch { startWearBridge() }
        scope.launch { startDeafWatch() }
    }

    // region prefs

    fun updatePrefs(transform: (OtherworldlyPrefs) -> OtherworldlyPrefs) {
        scope.launch { storeMutex.withLock { store.update(transform) } }
    }

    private fun applyFeatureStates(p: OtherworldlyPrefs) {
        loadHearingFromPrefs(p)
        deafBandController.setSourceEnabled("otherworldly", p.deafFirst || p.infrasound || p.breathFocus)
        mic.ringEnabled = p.roomReplayBuffer
        val needsMic = p.transparency || p.cabinConcert || p.roomReplayBuffer
        if (needsMic && hasMicPermission()) mic.start() else if (!needsMic) mic.stop()
        if (!p.cabinConcert) { cabinCompensator.reset(); _cabinGains.value = emptyList() }
        if (!p.transparency) { transparencyLogic.reset(); _transparencyCaption.value = null }
        syncLocationAndSteps(p)
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    // endregion

    // region ducking

    /** Refcounted volume ducking: DJ lines and transparency share one stack. */
    private class DuckCoordinator(private val playerProvider: dagger.Lazy<MusicPlayer>) {
        private val holders = HashMap<String, Float>()
        private var baseVolume = -1f

        @Synchronized
        fun acquire(id: String, factor: Float) {
            val player = playerProvider.get()
            if (holders.isEmpty()) baseVolume = player.state.value.appVolume
            holders[id] = factor.coerceIn(0.02f, 1f)
            apply(player)
        }

        @Synchronized
        fun release(id: String) {
            holders.remove(id)
            val player = playerProvider.get()
            if (holders.isEmpty()) {
                val restore = if (baseVolume >= 0f) baseVolume else player.state.value.appVolume
                baseVolume = -1f
                player.setAppVolume(restore)
            } else apply(player)
        }

        private fun apply(player: MusicPlayer) {
            val min = holders.values.minOrNull() ?: 1f
            val base = if (baseVolume >= 0f) baseVolume else player.state.value.appVolume
            player.setAppVolume((base * min).coerceIn(0f, 1f))
        }
    }

    // endregion

    // region track observation: DJ, skip telemetry, precognitive skip/cache

    private suspend fun startTrackObserver() {
        var previous: PlayableTrack? = null
        var previousPositionMs = 0L
        var previousDurationMs = 0L
        var precogFadedKey: String? = null
        player.state.collect { state ->
            val current = state.current
            val prev = previous
            if (current != null && prev != null && current.title != prev.title) {
                val key = listeningTrackKey(prev.title, prev.artist)
                recordSkipIfEarly(key, previousPositionMs, previousDurationMs, state.positionMs)
                precogFadedKey = null
                maybeNarrate(current)
                maybeFireRoutineShelf(state)
            }
            if (current != null) {
                previousPositionMs = state.positionMs
                previousDurationMs = state.durationMs
                maybePrecognitiveFade(current, state.positionMs, state.durationMs, precogFadedKey) { precogFadedKey = it }
            }
            previous = current
        }
    }

    private fun recordSkipIfEarly(key: String, positionMs: Long, durationMs: Long, newPositionMs: Long) {
        val p = prefs.value
        if (!p.precognitiveSkip) return
        if (positionMs < SkipPredictor.EARLY_SKIP_MS && durationMs > 60_000L && newPositionMs < positionMs + 5_000L) {
            scope.launch {
                storeMutex.withLock {
                    store.update { cur ->
                        val events = decodeSkips(cur.skipEventsJson).toMutableList()
                        events += SkipEvent(key, System.currentTimeMillis(), positionMs, durationMs)
                        cur.copy(skipEventsJson = json.encodeToString(events.takeLast(500)))
                    }
                }
            }
        }
    }

    private fun maybePrecognitiveFade(track: PlayableTrack, positionMs: Long, durationMs: Long, fadedKey: String?, markFaded: (String?) -> Unit) {
        if (!prefs.value.precognitiveSkip) return
        if (positionMs !in 18_000L..26_000L || durationMs < 60_000L) return
        val key = listeningTrackKey(track.title, track.artist)
        if (fadedKey == key) return
        val events = decodeSkips(prefs.value.skipEventsJson)
        if (!SkipPredictor.shouldPreFade(events, key)) return
        markFaded(key)
        scope.launch {
            ducks.acquire("precog", 0.0f)
            delay(1_800L)
            ducks.release("precog")
            player.next()
        }
    }

    private fun maybeFireRoutineShelf(state: com.lastwave.app.playback.MusicPlayerState) {
        if (!prefs.value.precognitiveCache || !state.isPlaying) return
        val today = TasteEngine.dayStart(System.currentTimeMillis())
        if (routineShelfFiredForDay == today) return
        routineShelfFiredForDay = today
        scope.launch {
            val snap = loadTaste()
            val keys = TasteEngine.routineShelf(snap.events, System.currentTimeMillis())
            val byKey = snap.stats.associateBy { it.trackKey }
            val shelf = keys.mapNotNull { byKey[it] }.take(8)
            if (shelf.isNotEmpty()) {
                player.playNext(shelf.map { it.toPlayable() })
            }
        }
    }

    private fun maybeNarrate(track: PlayableTrack) {
        val p = prefs.value
        if (!p.voiceHostDj || !voiceHost.available.value) return
        if (player.state.value.isJamActive) return
        val line = djLineFor(track, p) ?: return
        ducks.acquire("dj", 0.22f)
        voiceHost.speak(line) { ducks.release("dj") }
    }

    fun narrateCurrentNow() {
        val track = player.state.value.current ?: return
        val line = djLineFor(track, prefs.value, force = true) ?: return
        ducks.acquire("dj", 0.22f)
        voiceHost.speak(line) { ducks.release("dj") }
    }

    private fun djLineFor(track: PlayableTrack, p: OtherworldlyPrefs, force: Boolean = false): String? {
        val key = listeningTrackKey(track.title, track.artist)
        val stories = decodeStories(p.storiesJson)
        val story = stories[key]
        val nowPlaying = "${track.title} by ${track.artist}"
        if (!story.isNullOrBlank()) {
            return when (p.djPersona) {
                "hype" -> "Lets go. $nowPlaying. $story"
                "curator" -> "$nowPlaying. You told me: $story"
                else -> "Coming up, $nowPlaying. Here's why it's here: $story"
            }
        }
        if (force) {
            return when (p.djPersona) {
                "hype" -> "Now playing $nowPlaying. Turn it up."
                "curator" -> "Now playing $nowPlaying, a strong pick from your library."
                "minimal" -> "$nowPlaying."
                else -> "And now, $nowPlaying. Enjoy the ride."
            }
        }
        // Auto-lines only when the track matters to the history (avoid chatter).
        return when (p.djPersona) {
            "hype" -> "Next up, $nowPlaying."
            "curator" -> "Next, $nowPlaying — one of your regulars."
            "minimal" -> null
            else -> "Next up on LastWave: $nowPlaying."
        }
    }

    // endregion

    // region mic features

    private suspend fun startMicFeatures() {
        combine(mic.levelDb, mic.voiceRatio) { level, voice -> level to voice }.collect { (level, voice) ->
            val p = prefs.value
            if (p.transparency && hasMicPermission()) {
                val event = transparencyLogic.update(level, voice, System.currentTimeMillis())
                if (event.kind != com.lastwave.app.data.otherworldly.engine.RoomEventKind.NONE) {
                    _transparencyCaption.value = event.caption
                    ducks.acquire("transparency", event.duckFactor)
                    scope.launch {
                        delay(3_000L)
                        ducks.release("transparency")
                        delay(4_000L)
                        if (_transparencyCaption.value == event.caption) _transparencyCaption.value = null
                    }
                }
            }
        }
    }

    private suspend fun startEqOverlay() {
        // Cabin compensation updates on its own slow tick; other layers merge here.
        launchCabinTick()
        combine(prefs, _cabinGains, _hearing, _sayItVocalGainDb) { p, cabin, hearingState, vocal ->
            buildOverlay(p, cabin, hearingState, vocal)
        }.collect { filters -> autoEqController.setOverlayFilters(filters) }
    }

    private fun launchCabinTick() {
        scope.launch {
            while (true) {
                delay(2_000L)
                val p = prefs.value
                if (!p.cabinConcert || !hasMicPermission() || !mic.isRunning) {
                    if (_cabinGains.value.isNotEmpty()) _cabinGains.value = emptyList()
                    continue
                }
                val levels = mic.cabinLevels.value
                if (levels.isNotEmpty()) {
                    val bands = cabinCompensator.update(levels)
                    // Round to 0.5 dB steps so the native publish does not churn.
                    val rounded = bands.map { it.copy(gainDb = kotlin.math.round(it.gainDb * 2) / 2.0) }
                    if (rounded != _cabinGains.value) _cabinGains.value = rounded
                }
            }
        }
    }

    private fun buildOverlay(
        p: OtherworldlyPrefs,
        cabin: List<EqBand>,
        hearingState: StoredHearing,
        sayItVocal: Double?,
    ): List<PeqFilter> {
        val out = ArrayList<PeqFilter>()
        fun add(bands: List<EqBand>) = bands.forEach { b ->
            out += PeqFilter(PeqFilterType.PEAKING, b.frequencyHz, b.gainDb, b.q, enabled = true)
        }
        if (p.cabinConcert) add(cabin)
        if (p.hearingCompensation) {
            add(HearingCurve.compensationBands(hearingState.leftDbByFreq.mapKeys { it.key.toDouble() }))
            add(HearingCurve.compensationBands(hearingState.rightDbByFreq.mapKeys { it.key.toDouble() }))
        }
        if (p.voiceRescue) {
            // Presence lift + gentle bed scoop — labelled EQ rescue, not stems.
            add(listOf(EqBand(2500.0, 3.0, 0.9), EqBand(400.0, -2.0, 0.8), EqBand(120.0, -3.0, 0.7)))
        }
        when (p.masterFixPreset) {
            "deharsh" -> add(listOf(EqBand(7000.0, -2.5, 1.0), EqBand(2500.0, -1.5, 1.2)))
            "deess" -> add(listOf(EqBand(6000.0, -3.5, 1.6), EqBand(7500.0, -2.0, 1.4)))
            "restore" -> add(listOf(EqBand(60.0, 2.0, 0.7), EqBand(12000.0, 2.5, 0.8), EqBand(300.0, -1.5, 1.0)))
        }
        sayItVocal?.let { add(listOf(EqBand(1000.0, it, 0.9))) }
        return out
    }

    // endregion

    // region wear: heart-rate in, deaf patterns out

    private val wearListener = com.google.android.gms.wearable.DataClient.OnDataChangedListener { events: DataEventBuffer ->
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearableProtocol.PATH_HEART_RATE) {
                val map = com.google.android.gms.wearable.DataMapItem.fromDataItem(event.dataItem).dataMap
                val raw = map.getString("json") ?: continue
                val hr = runCatching { json.decodeFromString<WearHeartRate>(raw) }.getOrNull() ?: continue
                _heartRate.value = hr
                onHeartRate(hr)
            }
        }
    }

    private suspend fun startWearBridge() {
        runCatching { Wearable.getDataClient(context).addListener(wearListener) }
    }

    private fun onHeartRate(hr: WearHeartRate) {
        if (!prefs.value.physiology || hr.bpm <= 0) return
        val resting = if (hr.restingBpm > 0) hr.restingBpm else prefs.value.restingBpm
        val zone = zoneStabilizer.update(Physiology.zoneFor(hr.bpm, resting), System.currentTimeMillis())
        if (zone != _zone.value) {
            _zone.value = zone
            maybeSteerQueue(zone)
        }
    }

    private fun maybeSteerQueue(zone: Physiology.HeartZone) {
        val now = System.currentTimeMillis()
        if (now - lastPhysioInterventionMs < 180_000L) return
        if (!player.state.value.isPlaying) return
        lastPhysioInterventionMs = now
        scope.launch {
            val snap = loadTaste()
            val target = Physiology.targetEnergy(zone)
            val pick = snap.stats
                .filter { it.playCount >= 2 }
                .minByOrNull { abs((snap.features[it.trackKey]?.intensity ?: 0.5f) - target) }
                ?: return@launch
            player.playNext(listOf(pick.toPlayable()))
        }
    }

    private suspend fun startDeafWatch() {
        // Pattern captions + watch heart-thump config from the live band tap.
        combine(deafBandController.levels, deafBandController.kick, deafBandController.vocalAccent) { l, k, v -> Triple(l, k, v) }
            .collect { (levels, kick, vocal) ->
                val p = prefs.value
                if (!p.deafFirst && !p.infrasound) {
                    _skinPattern.value = null; _caption.value = null
                    if (watchConfigSentEnabled) {
                        watchConfigSentEnabled = false
                        lastWatchPublishMs = 0L
                        publishWatchBodyConfig()
                    }
                    return@collect
                }
                watchConfigSentEnabled = true
                _skinPattern.value = DeafMapping.patternFor(levels, kick, vocal)
                _caption.value = DeafMapping.captionFor(levels, kick, vocal)
                // Throttled watch publish (2 s): local pattern loop never lags Data Layer.
                publishWatchBodyConfig()
            }
    }

    private var lastWatchPublishMs = 0L
    private var watchConfigSentEnabled = false
    private fun publishWatchBodyConfig() {
        val now = System.currentTimeMillis()
        if (now - lastWatchPublishMs < 2_000L) return
        lastWatchPublishMs = now
        val p = prefs.value
        val bpm = deafBandController.estimatedBpm.takeIf { it > 0f } ?: 120f
        val config = WearBodyConfig(
            deafFirstEnabled = p.deafFirst,
            infrasoundEnabled = p.infrasound,
            patternBpm = bpm,
            phaseAnchorMs = now,
            intensity = 0.75f,
        )
        scope.launch {
            runCatching {
                val request = PutDataMapRequest.create(WearableProtocol.PATH_BODY_CONFIG).apply {
                    dataMap.putString("json", json.encodeToString(config))
                    dataMap.putLong("ts", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(context).putDataItem(request).await()
            }
        }
    }

    // endregion

    // region location: capsules + city stride

    private fun syncLocationAndSteps(p: OtherworldlyPrefs) {
        val wantsLocation = (p.placeCapsules || p.citySoundtrack) && hasLocationPermission()
        if (wantsLocation && locationListener == null) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val listener = LocationListener { loc -> onLocation(loc) }
            locationListener = listener
            runCatching {
                lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 10_000L, 10f, listener, Looper.getMainLooper())
                lm?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 10f, listener, Looper.getMainLooper())
            }
        } else if (!wantsLocation && locationListener != null) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            runCatching { lm?.removeUpdates(locationListener!!) }
            locationListener = null
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val wantsSteps = p.citySoundtrack
        if (wantsSteps && stepListener == null) {
            val sensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val total = event.values.firstOrNull()?.toLong() ?: return
                    val now = System.currentTimeMillis()
                    if (lastStepCount >= 0 && lastStepAtMs > 0 && total >= lastStepCount) {
                        val dtMin = (now - lastStepAtMs) / 60_000f
                        if (dtMin > 0.05f) {
                            val spm = (total - lastStepCount) / dtMin
                            _stepsPerMinute.value = (0.7f * _stepsPerMinute.value + 0.3f * spm).coerceIn(0f, 220f)
                            lastStepCount = total; lastStepAtMs = now
                        }
                    } else { lastStepCount = total; lastStepAtMs = now }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            stepListener = listener
            if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        } else if (!wantsSteps && stepListener != null) {
            sm?.unregisterListener(stepListener)
            stepListener = null
            _stepsPerMinute.value = 0f
        }
    }

    private fun onLocation(loc: Location) {
        val p = prefs.value
        if (!p.placeCapsules && !p.citySoundtrack) return
        val capsules = decodeCapsules(p.capsulesJson)
        for (c in capsules) {
            val engineCapsule = PlaceCapsule(
                c.id, c.label, c.latitude, c.longitude, c.radiusMeters, c.startHour, c.endHour, c.trackKey, c.title, c.artist,
            )
            if (GeoMath.isInside(engineCapsule, loc.latitude, loc.longitude, System.currentTimeMillis())) {
                if (firedCapsules.add(c.id)) {
                    val track = PlayableTrack(title = c.title, artist = c.artist, album = null)
                    player.playNext(listOf(track))
                    _caption.value = "Place drop: ${c.label}"
                }
            } else {
                firedCapsules.remove(c.id)
            }
        }
    }

    // endregion

    // region taste data + queues

    suspend fun loadTaste(): TasteSnapshot {
        val summaries = historyDao.getTrackSummaries()
        val events = historyDao.getRecent(5_000).map {
            ListenEvent(it.trackKey, it.title, it.artist, it.listenedAtMillis, it.durationMs)
        }
        val stats = summaries.map {
            TrackStat(it.trackKey, it.title, it.artist, it.album, it.playCount, it.totalPlayTimeMs, it.lastPlayedAtMillis)
        }
        return TasteSnapshot(stats, events, TasteEngine.features(stats, events, System.currentTimeMillis()))
    }

    fun TrackStat.toPlayable(): PlayableTrack = PlayableTrack(
        title = title, artist = artist, album = album.ifBlank { null },
    )

    fun playStats(tracks: List<TrackStat>, label: String) {
        if (tracks.isEmpty()) return
        player.playQueue(tracks.map { it.toPlayable() }, 0, label)
    }

    fun playNextStats(tracks: List<TrackStat>) {
        if (tracks.isEmpty()) return
        player.playNext(tracks.map { it.toPlayable() })
    }

    fun exportMyTasteJson(snapshot: TasteSnapshot): String =
        json.encodeToString(snapshot.stats.map { PartnerTrack(it.trackKey, it.title, it.artist, it.playCount) })

    fun parsePartnerTaste(raw: String): List<TrackStat>? = runCatching {
        json.decodeFromString<List<PartnerTrack>>(raw).map {
            TrackStat(it.trackKey, it.title, it.artist, "", it.playCount, 0L, 0L)
        }
    }.getOrNull()

    fun compatibilityFor(mine: List<TrackStat>, theirs: List<TrackStat>, trackKey: String): Float {
        val maxMine = mine.maxOfOrNull { it.playCount } ?: 1L
        val maxTheir = theirs.maxOfOrNull { it.playCount } ?: 1L
        val a = mine.firstOrNull { it.trackKey == trackKey }?.playCount ?: 0L
        val b = theirs.firstOrNull { it.trackKey == trackKey }?.playCount ?: 0L
        return TasteEngine.compatibility(a, b, maxMine, maxTheir)
    }

    suspend fun filmChapters(): List<FilmChapter> {
        val snap = loadTaste()
        if (snap.events.isEmpty()) return emptyList()
        val byDay = snap.events.groupBy { TasteEngine.dayStart(it.atMs) }
        val topDays = byDay.entries.sortedByDescending { it.value.size }.take(6).sortedBy { it.key }
        val byKey = snap.stats.associateBy { it.trackKey }
        return topDays.map { (day, evs) ->
            val topKey = evs.groupingBy { it.trackKey }.eachCount().maxByOrNull { it.value }?.key
            val top = topKey?.let { byKey[it] }
            FilmChapter(
                title = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(day)),
                narration = buildString {
                    append("That day you played ${evs.size} songs. ")
                    top?.let { append("Most of all: ${it.title} by ${it.artist}.") }
                },
                atMs = day,
                trackTitle = top?.title ?: evs.first().title,
            )
        }
    }

    // endregion

    // region stories / people / hearing

    fun decodeStories(jsonText: String): Map<String, String> =
        runCatching { json.decodeFromString<Map<String, String>>(jsonText) }.getOrDefault(emptyMap())

    fun decodePeople(jsonText: String): Map<String, List<String>> =
        runCatching { json.decodeFromString<Map<String, List<String>>>(jsonText) }.getOrDefault(emptyMap())

    fun decodeCapsules(jsonText: String): List<StoredCapsule> =
        runCatching { json.decodeFromString<List<StoredCapsule>>(jsonText) }.getOrDefault(emptyList())

    fun decodeSkips(jsonText: String): List<SkipEvent> =
        runCatching { json.decodeFromString<List<SkipEvent>>(jsonText) }.getOrDefault(emptyList())

    fun setStory(trackKey: String, story: String) = updatePrefs { p ->
        val map = decodeStories(p.storiesJson).toMutableMap()
        if (story.isBlank()) map.remove(trackKey) else map[trackKey] = story.take(280)
        p.copy(storiesJson = json.encodeToString(map))
    }

    fun addPersonTrack(person: String, trackKey: String) = updatePrefs { p ->
        val map = decodePeople(p.peopleJson).toMutableMap()
        val list = (map[person].orEmpty() + trackKey).distinct()
        map[person] = list.take(200)
        p.copy(peopleJson = json.encodeToString(map))
    }

    fun addCapsule(capsule: StoredCapsule) = updatePrefs { p ->
        val list = decodeCapsules(p.capsulesJson) + capsule
        p.copy(capsulesJson = json.encodeToString(list.takeLast(50)))
    }

    fun removeCapsule(id: String) {
        firedCapsules.remove(id)
        updatePrefs { p ->
            p.copy(capsulesJson = json.encodeToString(decodeCapsules(p.capsulesJson).filter { it.id != id }))
        }
    }

    fun setHearingThreshold(ear: String, freqHz: Double, thresholdDb: Double?) {
        val current = _hearing.value
        val next = if (ear == "R") current.copy(
            rightDbByFreq = current.rightDbByFreq + (freqHz.toString() to thresholdDb),
        ) else current.copy(leftDbByFreq = current.leftDbByFreq + (freqHz.toString() to thresholdDb))
        _hearing.value = next
        scope.launch { storeMutex.withLock { store.update { it.copy(hearingJson = json.encodeToString(next)) } } }
    }

    fun setSealScore(ear: String, score: Float) {
        val current = _hearing.value
        val next = if (ear == "R") current.copy(sealRight = score) else current.copy(sealLeft = score)
        _hearing.value = next
        scope.launch { storeMutex.withLock { store.update { it.copy(hearingJson = json.encodeToString(next)) } } }
    }

    fun loadHearingFromPrefs(p: OtherworldlyPrefs) {
        if (p.hearingJson.isNotBlank()) {
            _hearing.value = runCatching { json.decodeFromString<StoredHearing>(p.hearingJson) }.getOrDefault(StoredHearing())
        }
    }

    // endregion

    // region Say-It / Whisper / attestation

    fun applySayIt(text: String): SayItConstraints {
        val parsed = SayItParser.parse(text)
        _sayItVocalGainDb.value = parsed.vocalGainDb
        sayItSummary.value = buildString {
            append("Understood: ")
            append(parsed.rawText)
            parsed.energyLevel?.let { append(". Energy target ${(it * 100).toInt()}%.") }
            parsed.vocalGainDb?.let { append(if (it < 0) " Vocals lowered." else " Vocals lifted.") }
            if (parsed.excludedMoods.isNotEmpty()) append(" Avoiding: ${parsed.excludedMoods.joinToString()}.")
        }
        scope.launch {
            val snap = loadTaste()
            val candidates = snap.stats.filter { it.playCount >= 2 }
            val target = parsed.energyLevel ?: when (parsed.energyDirection) {
                SayItConstraints.EnergyDirection.CLIMBING -> 0.85f
                SayItConstraints.EnergyDirection.FALLING -> 0.3f
                else -> null
            }
            if (target != null) {
                val pick = candidates.minByOrNull { abs((snap.features[it.trackKey]?.intensity ?: 0.5f) - target) }
                pick?.let { player.playNext(listOf(it.toPlayable())) }
            }
        }
        return parsed
    }

    fun clearSayItVocal() { _sayItVocalGainDb.value = null }

    fun handleWhisper(text: String): String {
        return when (SayItParser.parseWhisper(text)) {
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.NEXT -> { player.next(); "Next track" }
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.PREVIOUS -> { player.previous(); "Previous track" }
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.PAUSE -> { player.pause(); "Paused" }
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.RESUME -> { player.togglePlayPause(); "Playing" }
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.VOLUME_UP -> {
                val v = player.state.value.appVolume; player.setAppVolume((v + 0.12f).coerceAtMost(1f)); "Volume up"
            }
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.VOLUME_DOWN -> {
                val v = player.state.value.appVolume; player.setAppVolume((v - 0.12f).coerceAtLeast(0f)); "Volume down"
            }
            com.lastwave.app.data.otherworldly.engine.WhisperCommand.NONE -> "Not understood"
        }
    }

    fun startAttestation() = attestationTap.start()

    fun stopAttestation(routeNote: String): Pair<AttestationChain.Certificate, String> {
        val cert = attestationTap.stop(routeNote = routeNote)
        val jsonText = cert.toJson(attestationTap.chain.snapshotBlocks())
        return cert to jsonText
    }

    fun enhanceConcertWav(samples: FloatArray): FloatArray =
        DspRepair.noiseGate(DspRepair.dcBlock(samples))

    // endregion

    companion object {
        @Serializable
        data class PartnerTrack(val trackKey: String, val title: String, val artist: String, val playCount: Long)
    }
}

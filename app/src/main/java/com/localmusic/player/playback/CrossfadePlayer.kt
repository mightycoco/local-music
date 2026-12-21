package com.localmusic.player.playback

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** One session player; the second native queue is private and allocated only near an overlap. */
@UnstableApi
class CrossfadePlayer(
    looper: Looper,
    private val createPlayer: () -> ExoPlayer,
    private val beforePlay: () -> Boolean = { true },
    private val canContinuePlayback: () -> Boolean = { true },
    private val onExplicitPauseOrStop: () -> Unit = {},
    private val onCurrentEngineChanged: (ExoPlayer?) -> Unit = {}
) : SimpleBasePlayer(looper) {
    private data class Entry(val uid: Long, val item: MediaItem)
    private inner class Engine(val player: ExoPlayer) {
        var gain = 1f
        var audioAdvancing = false
        var pausedAtItemEnd = false
        var releaseFailed = false
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (released || this@Engine !in engines()) return
                if (events.size() == 1 && events.contains(Player.EVENT_VOLUME_CHANGED)) return
                if (this@Engine === current) {
                    captureCurrent()
                    if (events.contains(Player.EVENT_TIMELINE_CHANGED)) rebuildTimeline()
                    invalidateState()
                }
                scheduleTick()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (this@Engine !== current || released) return
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    cancelStandby()
                    skippedVisit = null
                    captureCurrent()
                    signalDiscontinuity(reason)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT) releaseFailed = true
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (released || this@Engine !in engines()) return
                if (playWhenReady) pausedAtItemEnd = false
                else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    pausedAtItemEnd = true
                    scheduleTick()
                }
            }
        }
        val analytics = object : AnalyticsListener {
            override fun onAudioPositionAdvancing(
                eventTime: AnalyticsListener.EventTime,
                playoutStartSystemTimeMs: Long
            ) {
                val periodUid = eventTime.mediaPeriodId?.periodUid
                val matchesCurrentPeriod = periodUid != null &&
                    player.currentTimeline.getIndexOfPeriod(periodUid) == player.currentPeriodIndex
                if (!released && this@Engine in engines() && matchesCurrentPeriod) {
                    audioAdvancing = true
                    scheduleTick()
                }
            }
        }

        init {
            player.addListener(listener)
            player.addAnalyticsListener(analytics)
        }
    }
    private data class Reservation(val outgoingUid: Long, val incomingUid: Long)
    private inner class Fade(val tail: Engine, val progress: CrossfadeProgress)
    private inner class GainRamp(val engine: Engine, val from: Float, val startedAt: Long)

    private val handler = Handler(looper)
    private var current: Engine? = null
    private var standby: Engine? = null
    private var reservation: Reservation? = null
    private var fade: Fade? = null
    private var gainRamp: GainRamp? = null
    private var startingIncoming = false
    private var incomingStartProgress: CrossfadeProgress? = null
    private val entries = mutableListOf<Entry>()
    private var nextUid = 1L
    private var shuffledUids = emptyList<Long>()
    private var cachedTimeline: Timeline = Timeline.EMPTY
    private var savedIndex = 0
    private var savedPosition = 0L
    private var playIntent = false
    private var prepared = false
    private var enabled = false
    private var durationSeconds = 5
    private var crossfadeSuppressed = false
    private var localPlaybackAllowed = true
    private var focusSuppressed = false
    private var focusMultiplier = 1f
    private var logicalVolume = 1f
    private var logicalRepeat = Player.REPEAT_MODE_OFF
    private var logicalShuffle = false
    private var parameters = PlaybackParameters.DEFAULT
    private var attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    private var playlistMetadata = MediaMetadata.EMPTY
    private var skippedVisit: Long? = null
    // Dropping an engine reference does not prove a failed playback-thread release completed.
    // Only recreating the service can clear this failure; route changes must never reopen audio.
    private var releaseBarrierError: PlaybackException? = null
    private var released = false
    private var tickPosted = false
    private var discontinuityReason: Int? = null
    private val tick = Runnable {
        tickPosted = false
        if (!released) {
            updateGainRamp()
            updateCrossfade()
            if (gainRamp != null || needsCrossfadeTicks()) {
                scheduleTick(if (fade != null || startingIncoming || gainRamp != null) 20L else 200L)
            }
        }
    }

    fun updateSettings(enabled: Boolean, durationSeconds: Int) {
        verifyApplicationThread()
        this.enabled = enabled
        this.durationSeconds = durationSeconds.coerceIn(0, 30)
        if (!enabled || this.durationSeconds == 0) {
            collapseFade(smoothGain = true)
            releaseStandby()
        }
        scheduleTick()
    }

    fun setCrossfadeSuppressed(suppressed: Boolean) {
        verifyApplicationThread()
        crossfadeSuppressed = suppressed
        if (suppressed) {
            collapseFade()
            releaseStandby()
        }
        scheduleTick()
    }

    fun setLocalPlaybackAllowed(allowed: Boolean) {
        verifyApplicationThread()
        localPlaybackAllowed = allowed && releaseBarrierError == null
        if (releaseBarrierError != null) {
            invalidateState()
            return
        }
        if (!localPlaybackAllowed) {
            captureCurrent()
            playIntent = false
            prepared = false
            engines().forEach { it.player.playWhenReady = false }
            collapseFade()
            cancelStandby()
            engines().forEach { it.player.playWhenReady = false; it.player.stop() }
        }
        invalidateState()
    }

    /** Focus changes preserve user intent and do not call the explicit pause/stop hook. */
    fun setFocusSuppressed(suppressed: Boolean) {
        verifyApplicationThread()
        focusSuppressed = suppressed
        fade?.progress?.advance(SystemClock.elapsedRealtime(), false)
        incomingStartProgress?.advance(SystemClock.elapsedRealtime(), false)
        engines().forEach { engine ->
            engine.player.playWhenReady = !suppressed && localPlaybackAllowed && playIntent &&
                (engine === current || engine === fade?.tail || startingIncoming) && canContinuePlayback()
        }
        invalidateState()
        scheduleTick()
    }

    fun setFocusMultiplier(multiplier: Float) {
        verifyApplicationThread()
        focusMultiplier = multiplier.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 1f
        applyVolumes()
    }

    /** Release is the pinned API's bounded playback-thread barrier, unlike optimistic STATE_IDLE. */
    fun stopAndReleaseEngines(): Boolean {
        verifyApplicationThread()
        captureCurrent()
        playIntent = false
        prepared = false
        handler.removeCallbacks(tick)
        tickPosted = false
        val allocated = engines()
        reservation = null
        startingIncoming = false
        incomingStartProgress = null
        fade = null
        gainRamp = null
        current = null
        standby = null
        onCurrentEngineChanged(null)
        val successful = allocated.map(::releaseEngine).all { it }
        invalidateState()
        return successful && releaseBarrierError == null
    }

    override fun getState(): State {
        val engine = current?.player
        val position = savedPosition
        val playbackState = if (releaseBarrierError != null) Player.STATE_IDLE
            else engine?.playbackState ?: Player.STATE_IDLE
        val builder = State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaylist(cachedTimeline, engine?.currentTracks ?: Tracks.EMPTY, engine?.mediaMetadata)
            .setCurrentMediaItemIndex(if (entries.isEmpty()) C.INDEX_UNSET else savedIndex)
            .setContentPositionMs(PositionSupplier { engine?.currentPosition ?: position })
            .setContentBufferedPositionMs(PositionSupplier { engine?.bufferedPosition ?: position })
            .setTotalBufferedDurationMs(PositionSupplier { engine?.totalBufferedDuration ?: 0L })
            .setPlayWhenReady(playIntent, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .setPlaybackSuppressionReason(if (focusSuppressed) Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS else Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            .setPlayerError(releaseBarrierError ?: engine?.playerError)
            .setRepeatMode(logicalRepeat)
            .setShuffleModeEnabled(logicalShuffle)
            .setPlaybackParameters(parameters)
            .setAudioAttributes(attributes)
            .setVolume(logicalVolume)
            .setPlaylistMetadata(playlistMetadata)
            // ExoPlayer can briefly report isLoading while its state is already IDLE/ENDED
            // during stop, clear, and handoff transitions. SimpleBasePlayer rejects that
            // combination, so only expose loading in states where Media3 permits it.
            .setIsLoading(shouldReportLoading(playbackState, engine?.isLoading == true))
        discontinuityReason?.let {
            builder.setPositionDiscontinuity(it, savedPosition)
            discontinuityReason = null
        }
        return builder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!playWhenReady) onExplicitPauseOrStop()
        playIntent = playWhenReady && releaseBarrierError == null && beforePlay() && localPlaybackAllowed
        // A successful explicit Play gate has acquired focus; Android need not send a gain callback
        // when requestAudioFocus returns GRANTED synchronously after a previous transient loss.
        if (playIntent) focusSuppressed = false
        if (playIntent && entries.isNotEmpty()) {
            val engine = ensureCurrent()
            if (!prepared || engine.player.playbackState == Player.STATE_IDLE) {
                engine.player.prepare()
                prepared = true
            }
        }
        fade?.progress?.advance(SystemClock.elapsedRealtime(), false)
        incomingStartProgress?.advance(SystemClock.elapsedRealtime(), false)
        engines().forEach { engine ->
            engine.player.playWhenReady = playIntent && !focusSuppressed &&
                (engine === current || engine === fade?.tail || startingIncoming)
        }
        scheduleTick()
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (localPlaybackAllowed && entries.isNotEmpty()) {
            ensureCurrent().player.prepare()
            prepared = true
        }
        return done()
    }

    override fun handleStop(): ListenableFuture<*> {
        onExplicitPauseOrStop()
        captureCurrent()
        playIntent = false
        prepared = false
        engines().forEach { it.player.playWhenReady = false }
        collapseFade()
        cancelStandby()
        current?.player?.let { it.playWhenReady = false; it.stop() }
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        stopAndReleaseEngines()
        released = true
        handler.removeCallbacksAndMessages(null)
        return done()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        logicalRepeat = repeatMode
        if (fade == null) cancelStandby()
        engines().forEach { it.player.repeatMode = repeatMode }
        return done()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        logicalShuffle = shuffleModeEnabled
        if (fade == null) cancelStandby()
        engines().forEach { it.player.shuffleModeEnabled = shuffleModeEnabled }
        return done()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        collapseFade()
        cancelStandby()
        parameters = playbackParameters
        engines().forEach { it.player.playbackParameters = playbackParameters }
        return done()
    }

    override fun handleSetVolume(volume: Float): ListenableFuture<*> {
        logicalVolume = volume
        applyVolumes()
        return done()
    }

    override fun handleSetAudioAttributes(audioAttributes: AudioAttributes, handleAudioFocus: Boolean): ListenableFuture<*> {
        attributes = audioAttributes
        engines().forEach { it.player.setAudioAttributes(audioAttributes, false) }
        return done()
    }

    override fun handleSetPlaylistMetadata(mediaMetadata: MediaMetadata): ListenableFuture<*> {
        playlistMetadata = mediaMetadata
        return done()
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        collapseFade()
        cancelStandby()
        val remaining = entries.toMutableList()
        entries.clear()
        mediaItems.forEach { item ->
            val match = remaining.indexOfFirst { it.item.mediaId == item.mediaId && it.item.localConfiguration?.uri == item.localConfiguration?.uri }
            entries += if (match >= 0) remaining.removeAt(match).copy(item = item) else Entry(nextUid++, item)
        }
        savedIndex = if (entries.isEmpty()) 0 else startIndex.takeIf { it != C.INDEX_UNSET }?.coerceIn(entries.indices) ?: 0
        savedPosition = startPositionMs.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
        skippedVisit = null
        updateShuffleOrder()
        current?.player?.setMediaItems(mediaItems, savedIndex, savedPosition)
        current?.let(::configureShuffle)
        if (entries.isEmpty()) {
            onExplicitPauseOrStop()
            playIntent = false
            current?.player?.playWhenReady = false
        }
        rebuildTimeline()
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        val append = index == entries.size
        if (!append) { collapseFade(); cancelStandby() }
        val retained = currentUid()
        val oldSuccessor = reservation?.incomingUid
        entries.addAll(index, mediaItems.map { Entry(nextUid++, it) })
        updateShuffleOrder()
        current?.player?.addMediaItems(index, mediaItems)
        if (append) {
            fade?.tail?.player?.addMediaItems(index, mediaItems)
            if (reservation != null) standby?.player?.addMediaItems(index, mediaItems)
        }
        savedIndex = retained?.let { uid -> entries.indexOfFirst { it.uid == uid } }?.takeIf { it >= 0 } ?: 0
        engines().filter { it.player.mediaItemCount == entries.size }.forEach(::configureShuffle)
        rebuildTimeline()
        if (oldSuccessor != null && entries.getOrNull(successorIndex())?.uid != oldSuccessor) cancelStandby()
        return done()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> =
        editQueue {
            val moving = entries.subList(fromIndex, toIndex).toList()
            entries.subList(fromIndex, toIndex).clear()
            entries.addAll(newIndex, moving)
            current?.player?.moveMediaItems(fromIndex, toIndex, newIndex)
        }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> = editQueue {
        entries.subList(fromIndex, toIndex).clear()
        current?.player?.removeMediaItems(fromIndex, toIndex)
        if (entries.isEmpty()) {
            onExplicitPauseOrStop()
            playIntent = false
            current?.player?.playWhenReady = false
        }
    }

    private fun editQueue(edit: () -> Unit): ListenableFuture<*> {
        val retainedUid = currentUid()
        val retainedPosition = savedPosition
        collapseFade()
        cancelStandby()
        edit()
        updateShuffleOrder()
        current?.let(::configureShuffle)
        if (current != null) captureCurrent()
        else {
            val retainedIndex = entries.indexOfFirst { it.uid == retainedUid }
            if (retainedIndex >= 0) {
                savedIndex = retainedIndex
                savedPosition = retainedPosition
            } else savedPosition = 0L
        }
        savedIndex = if (entries.isEmpty()) 0 else savedIndex.coerceIn(entries.indices)
        rebuildTimeline()
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        collapseFade()
        cancelStandby()
        if (entries.isEmpty() || mediaItemIndex == C.INDEX_UNSET) return done()
        savedIndex = mediaItemIndex.coerceIn(entries.indices)
        savedPosition = positionMs.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0
        val duration = current?.player?.currentTimeline?.takeIf { savedIndex < it.windowCount }
            ?.getWindow(savedIndex, Timeline.Window())?.durationMs ?: C.TIME_UNSET
        val endingWindow = CrossfadePolicy.windowMillis(durationSeconds, duration, speed = parameters.speed)
        skippedVisit = entries[savedIndex].uid.takeIf {
            duration > 0 && savedPosition > 0 &&
                CrossfadePolicy.remainingMillis(duration, savedPosition, parameters.speed) <= endingWindow
        }
        current?.player?.seekTo(savedIndex, savedPosition)
        signalDiscontinuity(Player.DISCONTINUITY_REASON_SEEK)
        return done()
    }

    private fun ensureCurrent(): Engine = current ?: newEngine().also { engine ->
        current = engine
        engine.player.setMediaItems(entries.map(Entry::item), savedIndex, savedPosition)
        configureShuffle(engine)
        onCurrentEngineChanged(engine.player)
    }

    private fun newEngine(): Engine {
        check(releaseBarrierError == null) { "Could not finish stopping playback. Restart the app." }
        return Engine(createPlayer()).also {
            it.player.playWhenReady = false
            it.player.setAudioAttributes(attributes, false)
            it.player.playbackParameters = parameters
            it.player.repeatMode = logicalRepeat
            it.player.shuffleModeEnabled = logicalShuffle
            it.player.volume = logicalVolume * focusMultiplier
        }
    }

    private fun updateCrossfade() {
        if (releaseBarrierError != null) return
        val active = current ?: return
        captureCurrent()
        val ongoing = fade
        if (ongoing != null) {
            if (active.player.playerError != null || active.player.playbackState == Player.STATE_BUFFERING ||
                ongoing.tail.player.playerError != null || ongoing.tail.player.playbackState == Player.STATE_ENDED ||
                ongoing.tail.pausedAtItemEnd) {
                collapseFade()
                return
            }
            val gain = ongoing.progress.advance(SystemClock.elapsedRealtime(), active.player.isPlaying && ongoing.tail.player.isPlaying)
            active.gain = gain.coerceAtLeast(0.001f)
            ongoing.tail.gain = 1f - active.gain
            applyVolumes()
            if (gain >= 1f) collapseFade()
            return
        }
        if (startingIncoming) {
            val candidate = standby
            val reserved = reservation
            if (candidate == null || reserved == null || !localPlaybackAllowed ||
                candidate.player.playerError != null || reserved.outgoingUid != currentUid()) {
                cancelStandby()
                skippedVisit = currentUid()
                return
            }
            val permitted = playIntent && !focusSuppressed && !crossfadeSuppressed && canContinuePlayback()
            val waited = incomingStartProgress?.advance(SystemClock.elapsedRealtime(), permitted) ?: 0f
            if (!permitted) return
            if (!candidate.audioAdvancing && waited >= 1f) {
                skippedVisit = currentUid()
                cancelStandby()
                return
            }
            if (candidate.audioAdvancing && candidate.player.isPlaying &&
                (active.player.isPlaying || active.pausedAtItemEnd || active.player.playbackState == Player.STATE_ENDED)) {
                val remaining = CrossfadePolicy.remainingMillis(active.player.duration, active.player.currentPosition, parameters.speed)
                val planned = CrossfadePolicy.windowMillis(durationSeconds, active.player.duration, candidate.player.duration, parameters.speed)
                commitIncoming(active, candidate, minOf(planned, remaining))
            }
            return
        }
        if (!enabled || durationSeconds == 0 || crossfadeSuppressed || focusSuppressed || !playIntent ||
            !localPlaybackAllowed || !active.player.isPlaying || logicalRepeat == Player.REPEAT_MODE_ONE || currentUid() == skippedVisit) return
        val index = savedIndex
        val next = successorIndex()
        if (next == C.INDEX_UNSET || next == index || !local(entries[index].item) || !local(entries[next].item) ||
            entries[index].item.mediaId == entries[next].item.mediaId || !eligibleTimeline(active.player, index)) {
            cancelStandby()
            return
        }
        val outgoingDuration = active.player.duration
        val remaining = CrossfadePolicy.remainingMillis(outgoingDuration, active.player.currentPosition, parameters.speed)
        val estimate = entries[next].item.mediaMetadata.extras?.getLong(DURATION_EXTRA)?.takeIf { it > 0 }
        val provisional = CrossfadePolicy.windowMillis(durationSeconds, outgoingDuration, estimate, parameters.speed)
        if (remaining > provisional + CrossfadePolicy.PREPARE_LEAD_MILLIS) return
        var incoming = standby
        if (incoming == null || reservation?.incomingUid != entries[next].uid) {
            cancelStandby()
            try {
                incoming = standby ?: newEngine()
                standby = incoming
                reservation = Reservation(entries[index].uid, entries[next].uid)
                incoming.gain = 0f
                applyVolumes()
                incoming.player.setMediaItems(entries.map(Entry::item), next, 0L)
                configureShuffle(incoming)
                incoming.player.prepare()
            } catch (_: Exception) {
                skippedVisit = currentUid()
                releaseStandby()
                return
            }
        }
        val candidate = incoming ?: return
        if (candidate.player.playerError != null) {
            skippedVisit = currentUid()
            releaseStandby()
            return
        }
        if (candidate.player.playbackState != Player.STATE_READY || !eligibleTimeline(candidate.player, next)) return
        val planned = CrossfadePolicy.windowMillis(durationSeconds, outgoingDuration, candidate.player.duration, parameters.speed)
        if (remaining > planned) return
        val actual = CrossfadePolicy.actualOverlapMillis(planned, remaining)
        if (actual == 0L) { cancelStandby(); skippedVisit = currentUid(); return }
        if (!startingIncoming) {
            if (!canContinuePlayback()) return
            active.player.pauseAtEndOfMediaItems = true
            startingIncoming = true
            incomingStartProgress = CrossfadeProgress(2_000L).also {
                it.advance(SystemClock.elapsedRealtime(), true)
            }
            candidate.player.play()
        }
        if (candidate.audioAdvancing && candidate.player.isPlaying && active.player.isPlaying) {
            commitIncoming(active, candidate, actual)
        }
    }

    private fun commitIncoming(active: Engine, candidate: Engine, actual: Long) {
        candidate.gain = 0.001f
        active.gain = 0.999f
        current = candidate
        standby = null
        reservation = null
        startingIncoming = false
        incomingStartProgress = null
        fade = Fade(active, CrossfadeProgress(actual).also { it.advance(SystemClock.elapsedRealtime(), true) })
        candidate.player.pauseAtEndOfMediaItems = false
        captureCurrent()
        skippedVisit = null
        applyVolumes()
        rebuildTimeline()
        onCurrentEngineChanged(candidate.player)
        signalDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        if (actual < CrossfadePolicy.MIN_OVERLAP_MILLIS) collapseFade()
    }

    private fun eligibleTimeline(player: ExoPlayer, index: Int): Boolean {
        val timeline = player.currentTimeline
        if (index !in 0 until timeline.windowCount) return false
        val window = timeline.getWindow(index, Timeline.Window())
        return window.durationMs > 0 && window.isSeekable && !window.isDynamic && !window.isLive
    }

    private fun local(item: MediaItem): Boolean =
        item.mediaMetadata.extras?.getString(SOURCE_EXTRA) == "LOCAL" &&
            item.localConfiguration?.uri?.scheme in setOf("content", "file")

    private fun collapseFade(smoothGain: Boolean = false) {
        val tail = fade?.tail
        fade = null
        if (tail != null) {
            tail.player.playWhenReady = false
            tail.player.stop()
            tail.player.clearMediaItems()
            tail.player.pauseAtEndOfMediaItems = false
            standby = tail
        }
        if (startingIncoming) cancelStandby()
        gainRamp = null
        current?.let {
            if (smoothGain && it.gain < 1f && it.player.isPlaying) {
                gainRamp = GainRamp(it, it.gain, SystemClock.elapsedRealtime())
            } else it.gain = 1f
            it.player.pauseAtEndOfMediaItems = false
        }
        applyVolumes()
    }

    private fun updateGainRamp() {
        val ramp = gainRamp ?: return
        if (ramp.engine !== current) { gainRamp = null; return }
        val progress = ((SystemClock.elapsedRealtime() - ramp.startedAt) / 40f).coerceIn(0f, 1f)
        ramp.engine.gain = ramp.from + (1f - ramp.from) * progress
        applyVolumes()
        if (progress >= 1f) gainRamp = null
    }

    private fun needsCrossfadeTicks(): Boolean {
        if (releaseBarrierError != null) return false
        if (fade != null || startingIncoming) return playIntent && !focusSuppressed
        if (!enabled || durationSeconds == 0 || !localPlaybackAllowed || crossfadeSuppressed ||
            focusSuppressed || !playIntent || current?.player?.isPlaying != true ||
            logicalRepeat == Player.REPEAT_MODE_ONE || currentUid() == skippedVisit) return false
        val currentItem = entries.getOrNull(savedIndex)?.item ?: return false
        val nextItem = entries.getOrNull(successorIndex())?.item ?: return false
        return currentItem.mediaId != nextItem.mediaId && local(currentItem) && local(nextItem)
    }

    private fun cancelStandby() {
        val resumeNative = startingIncoming
        reservation = null
        startingIncoming = false
        incomingStartProgress = null
        standby?.let {
            it.player.playWhenReady = false
            it.player.stop()
            it.player.clearMediaItems()
            it.audioAdvancing = false
            it.pausedAtItemEnd = false
        }
        current?.player?.pauseAtEndOfMediaItems = false
        if (resumeNative && playIntent && localPlaybackAllowed && !focusSuppressed && canContinuePlayback()) {
            current?.player?.playWhenReady = true
        }
    }

    private fun releaseStandby() {
        val idle = standby
        // Even a broken stop call must not prevent attempting the actual release barrier.
        runCatching { cancelStandby() }
        idle?.let(::releaseEngine)
        standby = null
    }

    private fun releaseEngine(engine: Engine): Boolean {
        var successful = runCatching {
            engine.player.stopAndReleaseSafely() && !engine.releaseFailed
        }.getOrDefault(false)
        if (runCatching { engine.player.removeListener(engine.listener) }.isFailure) successful = false
        if (runCatching { engine.player.removeAnalyticsListener(engine.analytics) }.isFailure) successful = false
        if (!successful) failClosedAfterRelease()
        return successful
    }

    private fun failClosedAfterRelease() {
        if (releaseBarrierError == null) {
            releaseBarrierError = PlaybackException(
                "Could not finish stopping playback. Restart the app.", null,
                PlaybackException.ERROR_CODE_TIMEOUT
            )
        }
        playIntent = false
        localPlaybackAllowed = false
        prepared = false
        reservation = null
        startingIncoming = false
        incomingStartProgress = null
        gainRamp = null
        handler.removeCallbacks(tick)
        tickPosted = false
        // Keep remaining references for later cleanup, but never let a healthy engine continue
        // alongside one whose release could not be confirmed. Attempt every stop independently.
        engines().forEach {
            runCatching { it.player.volume = 0f }
            runCatching { it.player.playWhenReady = false }
            runCatching { it.player.stop() }
        }
        invalidateState()
    }

    private fun captureCurrent() {
        current?.player?.let {
            if (entries.isNotEmpty()) savedIndex = it.currentMediaItemIndex.coerceIn(entries.indices)
            savedPosition = it.currentPosition.coerceAtLeast(0L)
        }
    }

    private fun engines(): List<Engine> = listOfNotNull(current, standby, fade?.tail).distinct()
    private fun currentUid(): Long? = entries.getOrNull(savedIndex)?.uid
    private fun successorIndex(): Int = if (entries.isEmpty()) C.INDEX_UNSET else
        cachedTimeline.getNextWindowIndex(savedIndex, logicalRepeat, logicalShuffle)

    private fun applyVolumes() = engines().forEach {
        it.player.volume = if (releaseBarrierError != null) 0f else
            (logicalVolume * focusMultiplier * it.gain).coerceIn(0f, 1f)
    }

    private fun updateShuffleOrder() {
        val valid = entries.map(Entry::uid).toSet()
        val retained = shuffledUids.filter(valid::contains)
        val retainedIds = retained.toSet()
        shuffledUids = retained + entries.map(Entry::uid).filterNot(retainedIds::contains).shuffled()
    }

    private fun configureShuffle(engine: Engine) {
        val indicesByUid = entries.mapIndexed { index, entry -> entry.uid to index }.toMap()
        val indices = shuffledUids.map { uid -> indicesByUid.getValue(uid) }.toIntArray()
        engine.player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(indices, 0L))
        engine.player.shuffleModeEnabled = logicalShuffle
    }

    private fun rebuildTimeline() {
        if (entries.isEmpty()) { cachedTimeline = Timeline.EMPTY; return }
        val nativeTimeline = current?.player?.currentTimeline
        val data = entries.mapIndexed { index, entry ->
            val builder = MediaItemData.Builder(entry.uid).setMediaItem(entry.item)
            if (nativeTimeline != null && index < nativeTimeline.windowCount) {
                val window = nativeTimeline.getWindow(index, Timeline.Window())
                builder.setDurationUs(window.durationUs).setIsSeekable(window.isSeekable)
                    .setIsDynamic(window.isDynamic).setDefaultPositionUs(window.defaultPositionUs)
                    .setLiveConfiguration(window.liveConfiguration)
            }
            builder.build()
        }
        val base = State.Builder().setPlaylist(data).build().timeline
        val indicesByUid = entries.mapIndexed { index, entry -> entry.uid to index }.toMap()
        val order = shuffledUids.map { uid -> indicesByUid.getValue(uid) }.toIntArray()
        val lastIndex = entries.lastIndex
        cachedTimeline = object : ForwardingTimeline(base) {
            override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int = if (shuffleModeEnabled) order.first() else 0
            override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int = if (shuffleModeEnabled) order.last() else lastIndex
            override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
                if (!shuffleModeEnabled) return super.getNextWindowIndex(windowIndex, repeatMode, false)
                if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
                val position = order.indexOf(windowIndex)
                return order.getOrNull(position + 1) ?: if (repeatMode == Player.REPEAT_MODE_ALL) order.first() else C.INDEX_UNSET
            }
            override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
                if (!shuffleModeEnabled) return super.getPreviousWindowIndex(windowIndex, repeatMode, false)
                if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
                val position = order.indexOf(windowIndex)
                return order.getOrNull(position - 1) ?: if (repeatMode == Player.REPEAT_MODE_ALL) order.last() else C.INDEX_UNSET
            }
        }
    }

    private fun signalDiscontinuity(reason: Int) {
        discontinuityReason = reason
        invalidateState()
    }

    private fun scheduleTick(delayMillis: Long = 0L) {
        if (!released && releaseBarrierError == null && !tickPosted) {
            tickPosted = true
            handler.postDelayed(tick, delayMillis)
        }
    }

    private fun done(): ListenableFuture<Void?> = Futures.immediateVoidFuture()

    companion object {
        const val SOURCE_EXTRA = "local_music.source"
        const val DURATION_EXTRA = "local_music.duration_ms"
        private val COMMANDS = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP,
            Player.COMMAND_RELEASE, Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SET_SPEED_AND_PITCH, Player.COMMAND_SET_SHUFFLE_MODE,
            Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            Player.COMMAND_SET_PLAYLIST_METADATA, Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_GET_AUDIO_ATTRIBUTES,
            Player.COMMAND_SET_AUDIO_ATTRIBUTES, Player.COMMAND_GET_VOLUME, Player.COMMAND_SET_VOLUME,
            Player.COMMAND_GET_TRACKS
        ).build()
    }
}

internal fun shouldReportLoading(playbackState: Int, isLoading: Boolean): Boolean =
    isLoading && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED

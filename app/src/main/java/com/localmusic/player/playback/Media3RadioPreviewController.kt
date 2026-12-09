package com.localmusic.player.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.localmusic.player.domain.model.RadioStation
import com.localmusic.player.domain.repository.RadioPreviewController
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class RadioPreviewState(val owner: String? = null, val station: RadioStation? = null, val error: String? = null)
internal object RadioPreviewEvents {
    val state = MutableStateFlow(RadioPreviewState())
}

/** App adapter only. The playback service owns the separate preview engine. */
@UnstableApi
class Media3RadioPreviewController(context: Context) : RadioPreviewController {
    private val owner = UUID.randomUUID().toString()
    private val connection = PlaybackSessionConnection(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableStation = MutableStateFlow<RadioStation?>(null)
    private val mutableError = MutableStateFlow<String?>(null)
    override val previewStation = mutableStation.asStateFlow()
    override val previewError = mutableError.asStateFlow()
    private var requested = false
    private var closed = false
    private var requestGeneration = 0L

    init {
        scope.launch {
            RadioPreviewEvents.state.collect { state ->
                mutableStation.value = state.station.takeIf { state.owner == owner }
                mutableError.value = state.error.takeIf { state.owner == owner }
            }
        }
    }

    override fun play(station: RadioStation) {
        if (closed) return
        requested = true
        mutableError.value = null
        val generation = ++requestGeneration
        connection.send(onError = { message ->
            if (!closed && requestGeneration == generation) {
                mutableStation.value = null
                mutableError.value = message
            }
        }) { it.startPreview(owner, station) }
    }

    override fun stop() {
        if (closed || !requested) return
        requested = false
        requestGeneration++
        mutableStation.value = null
        connection.cancelPending()
        connection.send(supersedesPlayback = false) { it.stopPreview(owner) }
    }

    override fun close() {
        if (closed) return
        closed = true
        requestGeneration++
        scope.cancel()
        mutableStation.value = null
        mutableError.value = null
        // The service stops this controller's preview on disconnect, including an in-flight start.
        // Never reconnect solely to clean up a disposed UI owner.
        connection.cancelPending()
        connection.close()
    }
}

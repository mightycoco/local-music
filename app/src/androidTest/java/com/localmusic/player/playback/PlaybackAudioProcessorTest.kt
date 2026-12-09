package com.localmusic.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackAudioProcessorTest {
    @Test fun pcm8VisualizationPreservesEveryByteAndReadsUnsignedSilenceCorrectly() {
        val levels = mutableListOf<List<Float>>()
        val processor = PlaybackAudioProcessor(levels::add)
        val wasVisualizerEnabled = PlaybackVisualizer.enabled
        try {
            PlaybackVisualizer.setEnabled(true)
            processor.setEnabled(true)
            processor.configure(AudioProcessor.AudioFormat(8_000, 1, C.ENCODING_PCM_8BIT))
            processor.flush()
            // Unsigned PCM8: 0x80 is silence; 0x00 and 0xff are the opposite full-scale peaks.
            val samples = byteArrayOf(0, 0x80.toByte(), 0xff.toByte()) + ByteArray(16) { 0x80.toByte() }
            val input = ByteBuffer.allocateDirect(samples.size + 8).apply {
                putInt(0x12345678)
                put(samples)
                putInt(0x76543210)
                flip()
                position(4)
                limit(4 + samples.size)
            }

            processor.queueInput(input)

            val output = processor.output
            val actual = ByteArray(output.remaining()).also(output::get)
            assertArrayEquals("Visualization must not consume samples before they reach the sink", samples, actual)
            assertFalse(input.hasRemaining())
            val bars = levels.single()
            assertEquals(19, bars.size)
            assertTrue("Negative full-scale peak was lost", bars[0] > 0.99f)
            assertTrue("Unsigned PCM8 silence was shown as a peak", bars[1] < 0.01f)
            assertTrue("Positive full-scale peak was lost", bars[2] > 0.99f)
            assertTrue(bars.drop(3).all { it < 0.01f })
        } finally {
            processor.reset()
            PlaybackVisualizer.setEnabled(wasVisualizerEnabled)
        }
    }
}

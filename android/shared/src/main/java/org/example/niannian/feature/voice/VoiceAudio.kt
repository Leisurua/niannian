package org.example.niannian.feature.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import okio.Buffer

internal class PcmBuffer(private val capacityBytes: Long = 24_000L * 2 * 300) {
    private val pending = Buffer()
    private val lock = ReentrantLock()
    private val readable = lock.newCondition()
    private var ended = false

    fun append(data: ByteArray): Boolean = lock.withLock {
        if (ended) return true
        if (pending.size + data.size > capacityBytes) return false
        pending.write(data)
        readable.signal()
        true
    }

    fun read(output: ByteArray, minimumPendingBytes: Long = 1L): Int = lock.withLock {
        require(minimumPendingBytes in 1..capacityBytes)
        var remaining = TimeUnit.SECONDS.toNanos(15)
        while (pending.size < minimumPendingBytes && !ended) {
            check(remaining > 0) { "Audio timeout" }
            remaining = readable.awaitNanos(remaining)
        }
        pending.read(output)
    }

    fun end() = lock.withLock {
        ended = true
        readable.signal()
    }

    fun cancel() = lock.withLock {
        pending.clear()
        ended = true
        readable.signal()
    }
}

/** In-memory PCM only; bounded buffers, cancellation invalidates late callbacks. */
class PcmPlayer {
    private companion object {
        const val STARTUP_BUFFER_BYTES = 24_000L * 2 * 400 / 1000
    }

    private class Playback(val failed: (String) -> Unit) {
        val buffer = PcmBuffer()
        var track: AudioTrack? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val trackLock = Any()
    @Volatile private var playback: Playback? = null

    fun start(started: () -> Unit, finished: () -> Unit, failed: (String) -> Unit) = startAtRate(started, finished, failed, 1f)

    private fun startAtRate(started: () -> Unit, finished: () -> Unit, failed: (String) -> Unit, rate: Float) {
        stop()
        val session = Playback(failed)
        playback = session
        Thread {
            var output: AudioTrack? = null
            try {
                val minimum = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                require(minimum > 0)
                output = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(maxOf(minimum, 8192)).build()
                synchronized(trackLock) {
                    if (playback !== session) return@Thread
                    session.track = output
                }
                val data = ByteArray(8192)
                var playing = false
                var written = 0L
                while (playback === session) {
                    val starting = !playing
                    val size = session.buffer.read(data, if (starting) STARTUP_BUFFER_BYTES else 1L)
                    if (size < 0) break
                    var offset = 0
                    if (starting) synchronized(trackLock) {
                        if (playback !== session) return@Thread
                        val primed = output.write(data, 0, size, AudioTrack.WRITE_NON_BLOCKING)
                        check(primed >= 0)
                        offset = primed
                        written += primed / 2
                        output.play()
                        if (rate != 1f) output.playbackParams = android.media.PlaybackParams().setSpeed(rate).setPitch(1f)
                        playing = true
                    }
                    while (offset < size && playback === session) {
                        val count = output.write(data, offset, size - offset, AudioTrack.WRITE_BLOCKING)
                        check(count > 0); offset += count; written += count / 2
                    }
                    if (starting) main.post { if (playback === session) started() }
                }
                while (playback === session && (output.playbackHeadPosition.toLong() and 0xffffffffL) < written) Thread.sleep(20)
                main.post { if (playback === session) { stop(); finished() } }
            } catch (_: Exception) {
                main.post { if (playback === session) { stop(); session.failed("声音播放不可用，请查看文字。") } }
            } finally {
                synchronized(trackLock) {
                    session.track = null
                    runCatching { output?.release() }
                }
            }
        }.apply { isDaemon = true; name = "niannian-pcm" }.start()
    }

    fun chunk(data: ByteArray) {
        require(data.isNotEmpty() && data.size <= 8192 && data.size % 2 == 0)
        append(data)
    }

    fun playPreview(data: ByteArray, finished: () -> Unit, failed: (String) -> Unit, rate: Float = 1f) {
        require(data.isNotEmpty() && data.size % 2 == 0)
        startAtRate({}, finished, failed, rate)
        append(data)
        finish()
    }

    private fun append(data: ByteArray) {
        val session = playback ?: return
        if (!session.buffer.append(data)) {
            stop()
            session.failed("本次音频过长，已停止播放。您可以查看文字。")
        }
    }

    fun finish() { playback?.buffer?.end() }

    fun stop() = synchronized(trackLock) {
        val session = playback ?: return@synchronized
        playback = null
        session.buffer.cancel()
        runCatching { session.track?.pause() }
        runCatching { session.track?.flush() }
        Unit
    }
}

class VoiceRecorder(private val context: Context) {
    @Volatile private var active = false
    @Volatile private var recorder: AudioRecord? = null
    private var thread: Thread? = null
    private var result: ByteArray? = null
    private var cancelled = false
    @Synchronized
    fun start() {
        check(thread?.isAlive != true)
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("请先允许麦克风权限。")
        }
        val minimum = AudioRecord.getMinBufferSize(24000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        require(minimum > 0)
        val input = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 24000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 8192))
        if (input.state != AudioRecord.STATE_INITIALIZED) {
            input.release()
            error("录音设备无法初始化。")
        }
        recorder = input; result = null; cancelled = false; active = true
        try {
            input.startRecording()
        } catch (error: Exception) {
            active = false; recorder = null; input.release()
            throw error
        }
        thread = Thread {
            val bytes = ByteArrayOutputStream()
            try {
                val buffer = ByteArray(4096)
                while (active && bytes.size() < 24000 * 2 * 60) {
                    val size = input.read(buffer, 0, minOf(buffer.size, 24000 * 2 * 60 - bytes.size()))
                    if (size <= 0) break
                    bytes.write(buffer, 0, size)
                }
                synchronized(this) {
                    if (!cancelled && bytes.size() >= 24000 * 2 * 10) result = wav(bytes.toByteArray())
                }
            } finally { active = false; runCatching { input.stop() }; input.release(); recorder = null }
        }.apply { isDaemon = true; name = "niannian-record"; start() }
    }
    fun finish(): ByteArray {
        active = false; runCatching { recorder?.stop() }; thread?.join(2000)
        return synchronized(this) {
            val audio = result
            result = null
            if (audio == null) cancelled = true
            audio ?: error("请录制至少10秒清晰语音。")
        }
    }
    @Synchronized
    fun cancel() { active = false; cancelled = true; result = null; runCatching { recorder?.stop() } }
    companion object {
        fun wav(pcm: ByteArray): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(24000).putInt(48000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(pcm.size).put(pcm).array()
        fun pcm(wav: ByteArray): ByteArray {
            require(wav.size >= 44 && String(wav, 0, 4) == "RIFF" && String(wav, 8, 4) == "WAVE")
            val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
            var offset = 12; var valid = false
            while (offset + 8 <= wav.size) {
                val size = buffer.getInt(offset + 4); require(size >= 0 && size <= wav.size - offset - 8)
                val kind = String(wav, offset, 4)
                if (kind == "fmt ") {
                    require(size >= 16 && buffer.getShort(offset + 8).toInt() == 1 && buffer.getShort(offset + 10).toInt() == 1
                        && buffer.getInt(offset + 12) == 24000 && buffer.getShort(offset + 22).toInt() == 16)
                    valid = true
                }
                if (kind == "data") { require(valid && size % 2 == 0); return wav.copyOfRange(offset + 8, offset + 8 + size) }
                offset += 8 + size + size % 2
            }
            error("WAV data missing")
        }
    }
}

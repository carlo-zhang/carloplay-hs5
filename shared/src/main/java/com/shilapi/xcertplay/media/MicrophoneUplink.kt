package com.shilapi.xcertplay.media

import android.media.AudioFormat as AndroidAudioFormat
import android.media.AudioRecord
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import com.shilapi.xcertplay.airplay.AudioCodecKind
import com.shilapi.xcertplay.airplay.MicrophoneConfig
import com.shilapi.xcertplay.airplay.MicrophoneCounters
import com.shilapi.xcertplay.airplay.MicrophonePacketizer
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures one PCM microphone stream and sends it back to the phone as sealed CarPlay RTP.
 *
 * The recorder runs only while the matching audio stream is active, so callers start this after
 * the first downlink audio packet and close it on stream teardown.
 */
internal class MicrophoneUplink(
    private val config: MicrophoneConfig,
    private val onDiagnostic: (String) -> Unit = {},
    private val audioManager: AudioManager? = null,
    private val callGainDb: () -> Int = { 0 },
) : Closeable {
    private val running = AtomicBoolean(false)
    private val stats = MicrophoneCaptureStats(config, report = { message ->
        Log.i(TAG, message)
        onDiagnostic(message)
    })
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var opusEncoder: OpusEncoder? = null
    @Volatile private var effects: List<AudioEffect> = emptyList()
    private var thread: Thread? = null

    @Synchronized
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true

        val channelMask = if (config.channels >= 2) {
            AndroidAudioFormat.CHANNEL_IN_STEREO
        } else {
            AndroidAudioFormat.CHANNEL_IN_MONO
        }
        val minBuffer = AudioRecord.getMinBufferSize(
            config.sampleRate,
            channelMask,
            AndroidAudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            Log.w(TAG, "microphone unavailable rate=${config.sampleRate} channels=${config.channels}")
            stats.failure(MicrophoneFailureStage.MIN_BUFFER, code = minBuffer)
            running.set(false)
            return false
        }

        val source = when (config.audioType) {
            "telephony" -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            "speechrecognition" -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            else -> MediaRecorder.AudioSource.MIC
        }
        val nextEncoder = if (config.codec == AudioCodecKind.OPUS) {
            OpusEncoder(config.bitrate ?: 48_000).takeIf { it.available }
        } else {
            null
        }
        if (config.codec == AudioCodecKind.OPUS && nextEncoder == null) {
            Log.w(TAG, "microphone Opus encoder is unavailable")
            stats.failure(MicrophoneFailureStage.ENCODER)
            running.set(false)
            return false
        }
        val bufferSize = maxOf(minBuffer * 2, config.frameBytes * 4)
        val nextSocket = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), 0))
            }
        } catch (error: Exception) {
            Log.e(TAG, "microphone socket creation failed", error)
            stats.failure(MicrophoneFailureStage.SOCKET_CREATION, error)
            nextEncoder?.close()
            running.set(false)
            return false
        }

        socket = nextSocket
        opusEncoder = nextEncoder
        return try {
            val nextRecorder = try {
                openRecorder(source, channelMask, bufferSize)
            } catch (error: RuntimeException) {
                if (error is SecurityException || !canRetry()) throw error
                retryRecorder("start", channelMask, bufferSize)
            }
            thread = Thread({ capture(nextRecorder, nextSocket, channelMask, bufferSize) }, "carplay-mic").apply {
                isDaemon = true
                start()
            }
            true
        } catch (error: Exception) {
            Log.e(TAG, "microphone recording failed", error)
            stats.failure(MicrophoneFailureStage.RECORDING, error)
            release()
            false
        }
    }

    private var retryUsed = false

    private fun canRetry() = config.audioType == "telephony" && !retryUsed && running.get()

    // Keep the original socket, encoder and RTP counters across an input failure.
    @Synchronized
    private fun retryRecorder(reason: String, channelMask: Int, bufferSize: Int): AudioRecord {
        check(canRetry())
        retryUsed = true
        releaseRecorder()
        runCatching { onDiagnostic("Microphone: retry type=telephony source=MIC reason=$reason") }
        return openRecorder(MediaRecorder.AudioSource.MIC, channelMask, bufferSize)
    }

    @Synchronized
    private fun openRecorder(source: Int, channelMask: Int, bufferSize: Int): AudioRecord {
        check(running.get())
        val record = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(
                AndroidAudioFormat.Builder()
                    .setEncoding(AndroidAudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(config.sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setBufferSizeInBytes(bufferSize)
            .build()
        recorder = record
        check(record.state == AudioRecord.STATE_INITIALIZED)
        preferCarMicrophone(record)
        if (config.audioType == "telephony") effects = voiceEffects(record.audioSessionId)
        check(running.get())
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        stats.started(routeType(record), fallback = retryUsed)
        return record
    }

    private fun preferCarMicrophone(record: AudioRecord) {
        if (config.audioType != "telephony") return
        try {
            val inputs = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS).orEmpty()
            val microphone = inputs.firstOrNull {
                it.isSource && it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
            }
            val result = when {
                microphone == null -> "system-default-no-built-in"
                record.setPreferredDevice(microphone) -> "built-in-requested"
                else -> "system-default-request-rejected"
            }
            // Preference acceptance does not prove the HAL's actual route. Capture stats below
            // query routedDevice after recording starts and throughout the stream.
            val message = "Microphone: input type=telephony selection=$result " +
                "preferredType=${microphone?.type ?: "none"} " +
                "availableInputTypes=${inputs.map { it.type }.distinct()}"
            Log.i(TAG, message)
            runCatching { onDiagnostic(message) }
        } catch (error: RuntimeException) {
            Log.w(TAG, "could not select built-in microphone; using system call input", error)
            runCatching { onDiagnostic("Microphone: input type=telephony selection=system-default " +
                "error=${error.javaClass.simpleName}") }
        }
    }

    private fun voiceEffects(sessionId: Int): List<AudioEffect> = listOfNotNull(
        enabledEffect("AEC") {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(sessionId) else null
        },
        enabledEffect("NS") {
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(sessionId) else null
        },
    )

    // Advertised effects may still fail to initialize on a vendor ROM. Keep recording without them.
    private fun enabledEffect(name: String, create: () -> AudioEffect?): AudioEffect? {
        var effect: AudioEffect? = null
        try {
            effect = create()
            if (effect != null) {
                val status = effect.setEnabled(true)
                if (status == AudioEffect.SUCCESS && effect.enabled) {
                    Log.i(TAG, "microphone effect=$name enabled=true")
                    return effect
                }
                Log.w(TAG, "microphone effect=$name could not be enabled status=$status")
            } else {
                Log.i(TAG, "microphone effect=$name unavailable")
            }
        } catch (error: RuntimeException) {
            Log.w(TAG, "microphone effect=$name unavailable; continuing without it", error)
        }
        effect?.let(::releaseEffect)
        return null
    }

    private fun releaseEffect(effect: AudioEffect) {
        try {
            effect.release()
        } catch (error: RuntimeException) {
            Log.w(TAG, "microphone effect release failed", error)
        }
    }

    private fun capture(initial: AudioRecord, socket: DatagramSocket, channelMask: Int, bufferSize: Int) {
        var active = initial
        val frame = ByteArray(config.frameBytes)
        val counters = MicrophoneCounters()
        val routeInfo = { routeType(active) }
        var lastGain = -1
        var filled = 0
        var emptySince = 0L
        try {
            while (running.get()) {
                stats.reading()
                val count = try {
                    active.read(frame, filled, frame.size - filled, AudioRecord.READ_BLOCKING)
                } catch (error: RuntimeException) {
                    if (error is SecurityException || !canRetry()) throw error
                    AudioRecord.ERROR
                }
                if (!running.get()) break
                stats.read(count)
                if (count == 0) {
                    val now = System.nanoTime()
                    if (emptySince == 0L) emptySince = now
                    if (now - emptySince < EMPTY_READ_TIMEOUT_NS) {
                        stats.flush(routeType = routeInfo)
                        Thread.sleep(5)
                        continue
                    }
                }
                emptySince = 0L
                if (count <= 0) {
                    stats.failure(MicrophoneFailureStage.READ, code = count)
                    if (!canRetry()) break
                    stats.flush(ended = true, routeType = routeInfo)
                    active = retryRecorder(if (count == 0) "empty" else "read", channelMask, bufferSize)
                    filled = 0
                    continue
                }
                filled += count
                if (filled == frame.size && running.get()) {
                    stats.frame(frame)
                    if (config.audioType == "telephony") {
                        val gain = callGainDb()
                        if (gain != lastGain) {
                            lastGain = gain
                            runCatching { onDiagnostic("Microphone: telephony gainDb=$gain") }
                        }
                        CallMicrophoneGain.apply(frame, gain)
                    }
                    sendFrame(socket, counters, frame)
                    filled = 0
                }
                stats.flush(routeType = routeInfo)
            }
        } catch (error: Exception) {
            if (running.get()) {
                Log.e(TAG, "microphone capture failed", error)
                stats.failure(MicrophoneFailureStage.CAPTURE, error)
            }
        } finally {
            stats.flush(ended = true, routeType = routeInfo)
            running.set(false)
            release()
        }
    }

    private fun sendFrame(socket: DatagramSocket, counters: MicrophoneCounters, frame: ByteArray) {
        if (config.codec != AudioCodecKind.OPUS) {
            stats.encoded(1, 0)
            sendPacket(socket, counters, MicrophonePacketizer.toWirePcm(frame), config.samplesPerPacket)
            return
        }
        val bodies = opusEncoder?.encode(frame).orEmpty()
        stats.encoded(bodies.size, if (bodies.isEmpty()) 1 else bodies.count { it.isEmpty() })
        bodies.forEach { body ->
            sendPacket(
                socket = socket,
                counters = counters,
                body = body,
                samples = config.samplesPerPacket,
            )
        }
    }

    private fun sendPacket(
        socket: DatagramSocket,
        counters: MicrophoneCounters,
        body: ByteArray,
        samples: Int,
    ) {
        val packet = MicrophonePacketizer.sealPacket(
            key = config.key,
            payloadType = config.payloadType,
            counters = counters,
            body = body,
            samples = samples,
        )
        try {
            socket.send(DatagramPacket(packet, packet.size, config.host, config.port))
            stats.sent()
        } catch (error: Exception) {
            stats.sendFailed()
            if (running.get()) throw error
        }
    }

    private fun routeType(recorder: AudioRecord): Int? = runCatching { recorder.routedDevice?.type }.getOrNull()

    override fun close() {
        if (!running.compareAndSet(true, false)) {
            release()
            return
        }
        try {
            recorder?.stop()
        } catch (_: Exception) {
            // Best effort; release below is authoritative.
        }
        try {
            socket?.close()
        } catch (_: Exception) {
            // Best effort.
        }
        thread?.let { worker ->
            try {
                worker.join(CLOSE_JOIN_MILLIS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (worker.isAlive) worker.interrupt()
        }
        release()
    }

    @Synchronized
    private fun release() {
        running.set(false)
        releaseRecorder()
        val currentSocket = socket
        socket = null
        runCatching { currentSocket?.close() }
        val currentEncoder = opusEncoder
        opusEncoder = null
        currentEncoder?.close()
    }

    private fun releaseRecorder() {
        val currentEffects = effects
        effects = emptyList()
        currentEffects.forEach(::releaseEffect)
        val currentRecorder = recorder
        recorder = null
        try {
            currentRecorder?.release()
        } catch (_: Exception) {
            // Best effort.
        }
    }

    private companion object {
        const val TAG = "xcertplay-usb"
        const val EMPTY_READ_TIMEOUT_NS = 1_500_000_000L
        const val CLOSE_JOIN_MILLIS = 500L
    }
}

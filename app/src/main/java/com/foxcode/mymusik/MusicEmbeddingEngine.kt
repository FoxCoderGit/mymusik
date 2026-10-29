package com.foxcode.mymusik

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jtransforms.fft.FloatFFT_1D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class MusicEmbeddingEngine(private val context: Context) {
    private val appContext = context.applicationContext
    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val musicSession: OrtSession by lazy { createSession(MUSICNN_FILE) }
    private val relaxedSession: OrtSession by lazy { createSession(MOOD_RELAXED_FILE) }
    private val happySession: OrtSession by lazy { createSession(MOOD_HAPPY_FILE) }
    private val partySession: OrtSession by lazy { createSession(MOOD_PARTY_FILE) }
    private val window = FloatArray(FRAME_SIZE) { index ->
        (0.5 - 0.5 * cos(2.0 * Math.PI * index / (FRAME_SIZE - 1))).toFloat()
    }
    private val fft = FloatFFT_1D(FRAME_SIZE.toLong())
    private val melWeights: Array<FloatArray> by lazy { buildMelWeights() }
    private val musicConfig: MusicConfig by lazy { detectMusicConfig(musicSession) }
    private val headConfigs: Map<HeadKind, HeadConfig> by lazy {
        mapOf(
            HeadKind.RELAXED to detectHeadConfig(relaxedSession, relaxedIndex = 1),
            HeadKind.HAPPY to detectHeadConfig(happySession, relaxedIndex = 0),
            HeadKind.PARTY to detectHeadConfig(partySession, relaxedIndex = 1)
        )
    }

    suspend fun analyze(track: TrackEntity): TrackAnalysis = withContext(Dispatchers.Default) {
        val uri = track.contentUri.toUri()
        val samples = AudioDecoder.decodeToMonoResampled(
            context = appContext,
            uri = uri,
            targetSampleRate = SAMPLE_RATE,
            maxSamples = SAMPLE_RATE * MAX_ANALYSIS_SECONDS
        )
        if (samples.isEmpty()) {
            return@withContext TrackAnalysis(
                embedding = FloatArray(EMBEDDING_SIZE),
                moodRelaxed = 0f,
                moodHappy = 0f,
                moodParty = 0f
            )
        }

        val patches = createPatches(samples)
        val accumulated = FloatArray(musicConfig.embeddingSize)

        patches.forEach { patch ->
            val embedding = runMusicEmbedding(patch)
            for (i in embedding.indices) {
                accumulated[i] += embedding[i]
            }
        }

        if (patches.isNotEmpty()) {
            for (i in accumulated.indices) {
                accumulated[i] /= patches.size.toFloat()
            }
        }
        normalize(accumulated)

        TrackAnalysis(
            embedding = accumulated,
            moodRelaxed = runHead(HeadKind.RELAXED, accumulated),
            moodHappy = runHead(HeadKind.HAPPY, accumulated),
            moodParty = runHead(HeadKind.PARTY, accumulated)
        )
    }

    private fun createSession(assetName: String): OrtSession {
        val modelBytes = appContext.assets.open(assetName).use { it.readBytes() }
        return environment.createSession(modelBytes, OrtSession.SessionOptions())
    }

    private fun detectMusicConfig(session: OrtSession): MusicConfig {
        val inputName = session.inputNames.first()
        val embeddingOutput = session.outputInfo.entries.firstNotNullOfOrNull { (name, info) ->
            val tensorInfo = info as? TensorInfo ?: return@firstNotNullOfOrNull null
            val dims = tensorInfo.shape.filter { it > 0 }.map(Long::toInt)
            if (dims.lastOrNull() == EMBEDDING_SIZE) {
                name to EMBEDDING_SIZE
            } else {
                null
            }
        } ?: (session.outputNames.first() to EMBEDDING_SIZE)

        return MusicConfig(
            inputName = inputName,
            outputName = embeddingOutput.first,
            embeddingSize = embeddingOutput.second
        )
    }

    private fun detectHeadConfig(session: OrtSession, relaxedIndex: Int): HeadConfig {
        val inputName = session.inputNames.first()
        val outputName = session.outputInfo.entries.firstNotNullOfOrNull { (name, info) ->
            val tensorInfo = info as? TensorInfo ?: return@firstNotNullOfOrNull null
            val dims = tensorInfo.shape.filter { it > 0 }.map(Long::toInt)
            if (dims.lastOrNull() == 2) name else null
        } ?: session.outputNames.first()
        return HeadConfig(inputName = inputName, outputName = outputName, positiveIndex = relaxedIndex)
    }

    private fun runMusicEmbedding(patch: FloatArray): FloatArray {
        val config = musicConfig
        val inputShape = longArrayOf(1, 1, PATCH_SIZE.toLong(), MEL_BANDS.toLong())
        val inputTensor = OnnxTensor.createTensor(
            environment,
            FloatBuffer.wrap(patch),
            inputShape
        )

        return try {
            musicSession.run(mapOf(config.inputName to inputTensor)).use { result ->
                val output = result.get(config.outputName).orElse(null)?.value
                extractFloatArray(output, config.embeddingSize)
            }
        } finally {
            inputTensor.close()
        }
    }

    private fun runHead(kind: HeadKind, embedding: FloatArray): Float {
        val session = when (kind) {
            HeadKind.RELAXED -> relaxedSession
            HeadKind.HAPPY -> happySession
            HeadKind.PARTY -> partySession
        }
        val config = headConfigs.getValue(kind)
        val inputTensor = OnnxTensor.createTensor(
            environment,
            FloatBuffer.wrap(embedding),
            longArrayOf(embedding.size.toLong())
        )

        return try {
            session.run(mapOf(config.inputName to inputTensor)).use { result ->
                val output = result.get(config.outputName).orElse(null)?.value
                val values = extractFloatArray(output, 2)
                values.getOrElse(config.positiveIndex) { 0f }.coerceIn(0f, 1f)
            }
        } finally {
            inputTensor.close()
        }
    }

    private fun createPatches(samples: FloatArray): List<FloatArray> {
        val frames = mutableListOf<FloatArray>()
        var offset = 0
        while (offset + FRAME_SIZE <= samples.size) {
            frames += computeLogMelFrame(samples, offset)
            offset += HOP_SIZE
        }

        if (frames.isEmpty()) {
            frames += computeLogMelFrame(centerPad(samples, FRAME_SIZE), 0)
        }

        val patches = mutableListOf<FloatArray>()
        if (frames.size < PATCH_SIZE) {
            patches += flattenPatch(List(PATCH_SIZE) { frames[min(it, frames.lastIndex)] })
            return patches
        }

        var patchStart = 0
        while (patchStart + PATCH_SIZE <= frames.size) {
            patches += flattenPatch(frames.subList(patchStart, patchStart + PATCH_SIZE))
            patchStart += PATCH_HOP_FRAMES
        }

        if (patches.isEmpty()) {
            patches += flattenPatch(frames.take(PATCH_SIZE))
        }

        return patches
    }

    private fun computeLogMelFrame(samples: FloatArray, offset: Int): FloatArray {
        val frame = FloatArray(FRAME_SIZE)
        for (i in 0 until FRAME_SIZE) {
            frame[i] = samples.getOrElse(offset + i) { 0f } * window[i]
        }

        val zeroPhased = FloatArray(FRAME_SIZE)
        val half = FRAME_SIZE / 2
        System.arraycopy(frame, half, zeroPhased, 0, FRAME_SIZE - half)
        System.arraycopy(frame, 0, zeroPhased, FRAME_SIZE - half, half)

        fft.realForward(zeroPhased)
        val spectrum = magnitudeSpectrum(zeroPhased)
        val mel = FloatArray(MEL_BANDS)

        for (band in 0 until MEL_BANDS) {
            val weights = melWeights[band]
            var sum = 0f
            for (bin in weights.indices) {
                sum += spectrum[bin] * weights[bin]
            }
            mel[band] = kotlin.math.log10(1f + sum * 10_000f)
        }

        return mel
    }

    private fun magnitudeSpectrum(values: FloatArray): FloatArray {
        val spectrum = FloatArray(FRAME_SIZE / 2 + 1)
        spectrum[0] = kotlin.math.abs(values[0])
        spectrum[FRAME_SIZE / 2] = kotlin.math.abs(values[1])
        for (k in 1 until FRAME_SIZE / 2) {
            val real = values[2 * k]
            val imag = values[2 * k + 1]
            spectrum[k] = sqrt(real * real + imag * imag)
        }
        return spectrum
    }

    private fun flattenPatch(frames: List<FloatArray>): FloatArray {
        val patch = FloatArray(PATCH_SIZE * MEL_BANDS)
        var index = 0
        frames.forEach { frame ->
            frame.forEach { value ->
                patch[index++] = value
            }
        }
        return patch
    }

    private fun buildMelWeights(): Array<FloatArray> {
        val fftBins = FRAME_SIZE / 2 + 1
        val fftFreqs = FloatArray(fftBins) { index -> index * SAMPLE_RATE.toFloat() / FRAME_SIZE }
        val melMin = hzToSlaneyMel(0f)
        val melMax = hzToSlaneyMel(SAMPLE_RATE / 2f)
        val melPoints = FloatArray(MEL_BANDS + 2) { index ->
            melMin + (melMax - melMin) * index / (MEL_BANDS + 1)
        }
        val hzPoints = melPoints.map(::slaneyMelToHz)
        val weights = Array(MEL_BANDS) { FloatArray(fftBins) }

        for (melIndex in 0 until MEL_BANDS) {
            val lower = hzPoints[melIndex]
            val center = hzPoints[melIndex + 1]
            val upper = hzPoints[melIndex + 2]

            for (bin in 0 until fftBins) {
                val freq = fftFreqs[bin]
                val value = when {
                    freq < lower || freq > upper -> 0f
                    freq <= center -> (freq - lower) / max(center - lower, 1e-6f)
                    else -> (upper - freq) / max(upper - center, 1e-6f)
                }
                weights[melIndex][bin] = value.coerceAtLeast(0f)
            }

            val enorm = 2f / max(upper - lower, 1e-6f)
            for (bin in 0 until fftBins) {
                weights[melIndex][bin] *= enorm
            }
        }

        return weights
    }

    private fun hzToSlaneyMel(frequency: Float): Float {
        val fSp = 200f / 3f
        val minLogHz = 1000f
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4f) / 27f
        return if (frequency < minLogHz) {
            frequency / fSp
        } else {
            minLogMel + ln(frequency / minLogHz) / logStep
        }
    }

    private fun slaneyMelToHz(mel: Float): Float {
        val fSp = 200f / 3f
        val minLogHz = 1000f
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4f) / 27f
        return if (mel < minLogMel) {
            mel * fSp
        } else {
            minLogHz * exp(logStep * (mel - minLogMel))
        }
    }

    private fun extractFloatArray(value: Any?, expectedSize: Int): FloatArray {
        return when (value) {
            is FloatArray -> value.copyOf(expectedSize)
            is Array<*> -> {
                val nested = value.firstOrNull()
                when (nested) {
                    is FloatArray -> nested.copyOf(expectedSize)
                    else -> FloatArray(expectedSize)
                }
            }
            else -> FloatArray(expectedSize)
        }
    }

    private fun centerPad(samples: FloatArray, targetSize: Int): FloatArray {
        val result = FloatArray(targetSize)
        if (samples.isEmpty()) return result
        val start = ((targetSize - samples.size) / 2).coerceAtLeast(0)
        val copyLength = min(samples.size, targetSize)
        System.arraycopy(samples, 0, result, start, copyLength)
        return result
    }

    private fun normalize(values: FloatArray) {
        var normSq = 0f
        values.forEach { normSq += it * it }
        val norm = sqrt(normSq)
        if (norm > 0f) {
            for (index in values.indices) {
                values[index] /= norm
            }
        }
    }

    private data class MusicConfig(
        val inputName: String,
        val outputName: String,
        val embeddingSize: Int
    )

    private data class HeadConfig(
        val inputName: String,
        val outputName: String,
        val positiveIndex: Int
    )

    private enum class HeadKind {
        RELAXED,
        HAPPY,
        PARTY
    }

    companion object {
        const val EMBEDDING_VERSION = 2
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SIZE = 512
        private const val HOP_SIZE = 256
        private const val MEL_BANDS = 96
        private const val PATCH_SIZE = 187
        private const val PATCH_HOP_FRAMES = 93
        private const val EMBEDDING_SIZE = 200
        private const val MAX_ANALYSIS_SECONDS = 75
        private const val MUSICNN_FILE = "msd-musicnn-1.onnx"
        private const val MOOD_RELAXED_FILE = "mood_relaxed-msd-musicnn-1.onnx"
        private const val MOOD_HAPPY_FILE = "mood_happy-msd-musicnn-1.onnx"
        private const val MOOD_PARTY_FILE = "mood_party-msd-musicnn-1.onnx"
    }
}

private object AudioDecoder {
    fun decodeToMonoResampled(
        context: Context,
        uri: Uri,
        targetSampleRate: Int,
        maxSamples: Int
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { parcel ->
                extractor.setDataSource(parcel.fileDescriptor)
            } ?: return FloatArray(0)

            var trackIndex = -1
            var format: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = index
                    format = candidate
                    break
                }
            }

            if (trackIndex == -1 || format == null) {
                return FloatArray(0)
            }

            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val expectedPcmSamples = ((maxSamples.toLong() * sampleRate) / targetSampleRate).toInt()
                .coerceAtLeast(maxSamples) * channelCount

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            val pcm = ArrayList<Float>(expectedPcmSamples)
            val bufferInfo = MediaCodec.BufferInfo()
            var inputEnded = false
            var outputEnded = false

            while (!outputEnded && pcm.size < expectedPcmSamples) {
                if (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                sampleSize,
                                extractor.sampleTime,
                                0
                            )
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (outputIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val bytes = ByteArray(bufferInfo.size)
                            outputBuffer.get(bytes)
                            val shortBuffer = ByteBuffer.wrap(bytes)
                                .order(ByteOrder.LITTLE_ENDIAN)
                                .asShortBuffer()
                            while (shortBuffer.hasRemaining()) {
                                pcm += (shortBuffer.get() / 32768f).coerceIn(-1f, 1f)
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        outputEnded = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    }
                }
            }

            val mono = toMono(pcm.toFloatArray(), channelCount)
            if (mono.isEmpty()) return FloatArray(0)
            val resampled = if (sampleRate == targetSampleRate) mono else resampleLinear(mono, sampleRate, targetSampleRate)
            if (resampled.size > maxSamples) resampled.copyOf(maxSamples) else resampled
        } catch (_: Exception) {
            FloatArray(0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun toMono(samples: FloatArray, channelCount: Int): FloatArray {
        if (channelCount <= 1) return samples
        val frameCount = samples.size / channelCount
        val mono = FloatArray(frameCount)
        var sampleIndex = 0
        for (frame in 0 until frameCount) {
            var sum = 0f
            repeat(channelCount) {
                sum += samples[sampleIndex++]
            }
            mono[frame] = sum / channelCount
        }
        return mono
    }

    private fun resampleLinear(samples: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        if (samples.isEmpty() || fromRate == toRate) return samples
        val outLength = (samples.size.toDouble() * toRate / fromRate).toInt().coerceAtLeast(1)
        val result = FloatArray(outLength)
        val ratio = fromRate.toDouble() / toRate.toDouble()
        for (index in 0 until outLength) {
            val sourcePosition = index * ratio
            val left = sourcePosition.toInt().coerceIn(0, samples.lastIndex)
            val right = (left + 1).coerceAtMost(samples.lastIndex)
            val fraction = (sourcePosition - left).toFloat()
            result[index] = samples[left] * (1f - fraction) + samples[right] * fraction
        }
        return result
    }
}

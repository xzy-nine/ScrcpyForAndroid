package io.github.miuzarte.scrcpyforandroid.services

import android.media.MediaCodec
import android.media.MediaFormat
import com.xzyht.notifyrelay.base.log.Logger
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.Codec
import java.nio.ByteBuffer

/**
 * 音频录制器的编解码骨架。
 *
 * 四个录制输出（AAC/ADTS、AAC/MP4、PCM/WAV、MP4 视频+音频）都走同一条链路：
 * 配置包建解码器 → 每包喂入 → 解码出 PCM → 编码成 AAC → 交给 [writeEncodedAac]。
 * 差异只在最后一步写到哪里，以及少数格式细节，因此由子类实现这三个钩子：
 *
 * - [writeEncodedAac]：一段 AAC 编码输出的去向（ADTS 文件 / muxer / 无）
 * - [onEncoderFormatChanged]：编码器报告输出格式时的处理（MP4 需在此登记 track）
 * - [onFinalDrainFailed]：收尾排空失败时的处理
 *
 * 解码器与编码器的创建、排空、结束信号、PCM 缓冲复用都在本类，子类不重复实现。
 */
abstract class AudioRecorderBase(
    protected val inputCodec: Codec,
    bitRate: Int,
) {
    protected val decoderBufferInfo: MediaCodec.BufferInfo = MediaCodec.BufferInfo()
    protected val encoderBufferInfo: MediaCodec.BufferInfo = MediaCodec.BufferInfo()
    protected val outputBitRate: Int = bitRate.takeIf { it > 0 } ?: DEFAULT_AAC_BIT_RATE

    protected var decoder: MediaCodec? = null
    protected var encoder: MediaCodec? = null
    private var released = false
    private var decoderPrepared = inputCodec == Codec.RAW
    private var encoderPrepared = false
    private var decoderInputEnded = false
    private var encoderInputEnded = false
    protected var encoderOutputEnded = false
    private var reusablePcmBuffer = ByteArray(0)

    /**
     * 编码器产出一段 AAC 数据。
     *
     * [buffer] 已按 [info] 的 offset/size 设好 position 与 limit，直接读其当前窗口即可；
     * 需要字节副本的实现自行按 info 拷贝。
     */
    protected open fun writeEncodedAac(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
    ) = Unit

    /**
     * 是否把解码出的 PCM 再编码成 AAC。
     *
     * 为 false 时解码结果直接交给 [writePcm]，不创建编码器；PCM 直录（WAV）走这条路径。
     */
    protected open val encodesAudio: Boolean = true

    /** 未编码的 PCM 数据去向；仅当 [encodesAudio] 为 false 时调用。 */
    protected open fun writePcm(
        data: ByteArray,
        size: Int,
    ) = Unit

    /** 编码器报告输出格式变化时调用；默认忽略。 */
    protected open fun onEncoderFormatChanged() = Unit

    /** 收尾排空失败时调用；默认不处理。 */
    protected open fun onFinalDrainFailed(cause: Throwable) {
        Logger.w(TAG, "release(): final drain failed", cause)
    }

    /** 本类的日志标签，由子类给出具体录制器名。 */
    protected abstract val tag: String

    fun feedPacket(
        data: ByteArray,
        ptsUs: Long,
        isConfig: Boolean,
    ) {
        if (released) return
        if (isConfig) {
            if (inputCodec != Codec.RAW) {
                prepareDecoder(data)
            }
            return
        }

        if (!encodesAudio && inputCodec == Codec.RAW) {
            writePcm(data, data.size)
            return
        }

        ensureEncoder()

        if (inputCodec == Codec.RAW) {
            queuePcmToEncoder(data, ptsUs)
            drainEncoder()
            return
        }

        if (!decoderPrepared) return
        val currentDecoder = decoder ?: return
        val inputIndex = currentDecoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
        if (inputIndex < 0) {
            drainDecoder()
            drainEncoder()
            return
        }
        val inputBuffer = currentDecoder.getInputBuffer(inputIndex) ?: return
        inputBuffer.clear()
        inputBuffer.put(data)
        currentDecoder.queueInputBuffer(inputIndex, 0, data.size, ptsUs, 0)
        drainDecoder()
        drainEncoder()
    }

    /** 排空并释放编解码器；子类在 [onReleaseExtra] 里关闭自己的输出。 */
    fun release() {
        if (released) return
        released = true
        runCatching {
            signalEndOfStream()
            drainDecoder()
            drainEncoder()
        }.onFailure { onFinalDrainFailed(it) }
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        decoder = null
        encoder = null
        onReleaseExtra()
    }

    /** 子类释放输出资源的钩子；此时编解码器已停止。 */
    protected open fun onReleaseExtra() = Unit

    private fun prepareDecoder(config: ByteArray) {
        if (decoderPrepared || released) return
        runCatching {
            val format = AudioCodecShared.inputFormat(inputCodec, config) ?: return
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            decoder = codec
            decoderPrepared = true
        }.onFailure {
            Logger.w(tag, "prepareDecoder(): codec=$inputCodec failed", it)
        }
    }

    /** 按输入编码格式构造解码器配置；子类重建自己的解码器时复用。 */
    protected fun createInputFormat(config: ByteArray): MediaFormat? =
        AudioCodecShared.inputFormat(inputCodec, config)

    private fun ensureEncoder() {
        if (encoderPrepared || released) return
        val format = AudioCodecShared.aacEncoderFormat(outputBitRate)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        encoder = codec
        encoderPrepared = true
    }

    private fun drainDecoder() {
        val currentDecoder = decoder ?: return
        while (true) {
            when (val index = currentDecoder.dequeueOutputBuffer(decoderBufferInfo, 0L)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> return
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                else -> {
                    if (index < 0) continue
                    val outputBuffer = currentDecoder.getOutputBuffer(index)
                    if (outputBuffer != null && decoderBufferInfo.size > 0) {
                        ensurePcmBufferCapacity(decoderBufferInfo.size)
                        outputBuffer.position(decoderBufferInfo.offset)
                        outputBuffer.limit(decoderBufferInfo.offset + decoderBufferInfo.size)
                        outputBuffer.get(reusablePcmBuffer, 0, decoderBufferInfo.size)
                        if (encodesAudio) {
                            queuePcmToEncoder(
                                reusablePcmBuffer,
                                decoderBufferInfo.presentationTimeUs,
                                decoderBufferInfo.size,
                            )
                        } else {
                            writePcm(reusablePcmBuffer, decoderBufferInfo.size)
                        }
                    }
                    val eos = decoderBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    currentDecoder.releaseOutputBuffer(index, false)
                    if (eos) {
                        decoderInputEnded = true
                        if (encodesAudio) signalEncoderEndOfStream()
                        return
                    }
                }
            }
        }
    }

    /**
     * 把一段 PCM 切块送进编码器。
     *
     * 供子类在自管编码器时复用（[NativeMp4Recorder] 的音视频双轨路径）；本类的单轨
     * 编码走同一条实现。
     */
    protected fun queuePcmToEncoder(
        data: ByteArray,
        ptsUs: Long,
        sizeOverride: Int = data.size,
    ) {
        val currentEncoder = encoder ?: return
        var remaining = sizeOverride
        var offset = 0
        while (remaining > 0) {
            val inputIndex = currentEncoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (inputIndex < 0) {
                drainEncoder()
                return
            }
            val inputBuffer = currentEncoder.getInputBuffer(inputIndex) ?: return
            val chunkSize = minOf(inputBuffer.capacity(), remaining)
            inputBuffer.clear()
            inputBuffer.put(data, offset, chunkSize)
            val chunkPtsUs = ptsUs + pcmBytesToDurationUs(offset)
            currentEncoder.queueInputBuffer(inputIndex, 0, chunkSize, chunkPtsUs, 0)
            offset += chunkSize
            remaining -= chunkSize
        }
    }

    private fun drainEncoder() {
        val currentEncoder = encoder ?: return
        while (true) {
            when (val index = currentEncoder.dequeueOutputBuffer(encoderBufferInfo, 0L)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> return
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> onEncoderFormatChanged()
                else -> {
                    if (index < 0) continue
                    val outputBuffer = currentEncoder.getOutputBuffer(index)
                    val codecConfig =
                        encoderBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (outputBuffer != null &&
                        encoderBufferInfo.size > 0 &&
                        !codecConfig
                    ) {
                        outputBuffer.position(encoderBufferInfo.offset)
                        outputBuffer.limit(encoderBufferInfo.offset + encoderBufferInfo.size)
                        writeEncodedAac(outputBuffer, encoderBufferInfo)
                    }
                    val eos = encoderBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    currentEncoder.releaseOutputBuffer(index, false)
                    if (eos) {
                        encoderOutputEnded = true
                        return
                    }
                }
            }
        }
    }

    private fun signalEndOfStream() {
        if (inputCodec != Codec.RAW && !decoderInputEnded) {
            val currentDecoder = decoder ?: return
            val inputIndex = currentDecoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (inputIndex >= 0) {
                currentDecoder.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    0L,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
                decoderInputEnded = true
            }
            return
        }
        signalEncoderEndOfStream()
    }

    protected fun signalEncoderEndOfStream() {
        if (encoderInputEnded || encoderOutputEnded) return
        val currentEncoder = encoder ?: return
        val inputIndex = currentEncoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
        if (inputIndex >= 0) {
            currentEncoder.queueInputBuffer(
                inputIndex,
                0,
                0,
                0L,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
            )
            encoderInputEnded = true
        }
    }

    private fun ensurePcmBufferCapacity(requiredSize: Int) {
        if (reusablePcmBuffer.size < requiredSize) {
            reusablePcmBuffer = ByteArray(requiredSize)
        }
    }

    private fun pcmBytesToDurationUs(byteCount: Int): Long =
        AudioCodecShared.pcmBytesToDurationUs(byteCount)

    protected companion object {
        const val TAG = "AudioRecorderBase"
        const val SAMPLE_RATE = AudioCodecShared.SAMPLE_RATE
        const val CHANNEL_COUNT = AudioCodecShared.CHANNEL_COUNT
        const val PCM_ENCODING = AudioCodecShared.PCM_ENCODING
        const val CODEC_TIMEOUT_US = AudioCodecShared.CODEC_TIMEOUT_US
        const val DEFAULT_AAC_BIT_RATE = AudioCodecShared.DEFAULT_AAC_BIT_RATE
    }
}

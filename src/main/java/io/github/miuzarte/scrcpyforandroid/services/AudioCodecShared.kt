package io.github.miuzarte.scrcpyforandroid.services

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.Codec
import java.nio.ByteBuffer

/**
 * 音频录制器共用的编解码片段。
 *
 * 这些是纯构造与纯计算，不持有状态：解码器配置、编码器配置、PCM 切块送编码器。
 * 单轨录制走 [AudioRecorderBase]，音视频双轨的 [NativeMp4Recorder] 直接调用本对象，
 * 两条路径共用同一份实现而不是各自复制。
 */
object AudioCodecShared {
    const val SAMPLE_RATE = 48_000
    const val CHANNEL_COUNT = 2
    const val PCM_ENCODING = 2
    const val CODEC_TIMEOUT_US = 10_000L
    const val OPUS_SEEK_PREROLL_NS = 80_000_000L
    const val DEFAULT_AAC_BIT_RATE = 128_000
    const val MAX_ENCODER_INPUT_SIZE = 16 * 1024
    const val BYTES_PER_SECOND_PCM_16_STEREO = SAMPLE_RATE * CHANNEL_COUNT * 2

    /** 按输入编码格式构造解码器配置；不支持的格式返回 null。 */
    fun inputFormat(
        codec: Codec,
        config: ByteArray,
    ): MediaFormat? =
        when (codec) {
            Codec.OPUS -> opusFormat(config)
            Codec.AAC -> aacFormat(config)
            Codec.FLAC -> flacFormat(config)
            else -> null
        }

    /** AAC 编码器配置（48 kHz 双声道、AAC LC）。 */
    fun aacEncoderFormat(bitRate: Int): MediaFormat =
        MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            SAMPLE_RATE,
            CHANNEL_COUNT,
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_PCM_ENCODING, PCM_ENCODING)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_ENCODER_INPUT_SIZE)
        }

    /**
     * 把一段 PCM 按编码器输入缓冲容量切块送入。
     *
     * 输入缓冲满时调用 [onBlocked] 让调用方排空编码输出，然后结束本次投递；
     * 剩余字节由调用方在下一次投递时重新送入。
     */
    fun queuePcm(
        encoder: MediaCodec,
        data: ByteArray,
        ptsUs: Long,
        sizeOverride: Int = data.size,
        onBlocked: () -> Unit,
    ) {
        var remaining = sizeOverride
        var offset = 0
        while (remaining > 0) {
            val inputIndex = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (inputIndex < 0) {
                onBlocked()
                return
            }
            val inputBuffer = encoder.getInputBuffer(inputIndex) ?: return
            val chunkSize = minOf(inputBuffer.capacity(), remaining)
            inputBuffer.clear()
            inputBuffer.put(data, offset, chunkSize)
            val chunkPtsUs = ptsUs + pcmBytesToDurationUs(offset)
            encoder.queueInputBuffer(inputIndex, 0, chunkSize, chunkPtsUs, 0)
            offset += chunkSize
            remaining -= chunkSize
        }
    }

    /** PCM 字节数换算成微秒时长（16 bit 双声道）。 */
    fun pcmBytesToDurationUs(byteCount: Int): Long =
        byteCount.toLong() * 1_000_000L / BYTES_PER_SECOND_PCM_16_STEREO

    /** 小端 64 位缓冲，Opus 的 codecDelay / seekPreroll 需要。 */
    fun longBuffer(value: Long): ByteBuffer =
        ByteBuffer.allocate(8).order(java.nio.ByteOrder.nativeOrder()).apply {
            putLong(value)
            flip()
        }

    private fun opusFormat(opusHead: ByteArray): MediaFormat =
        MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_OPUS,
            SAMPLE_RATE,
            CHANNEL_COUNT,
        ).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(opusHead))
            if (opusHead.size >= 12) {
                val preSkip =
                    ((opusHead[11].toInt() and 0xFF) shl 8) or (opusHead[10].toInt() and 0xFF)
                val codecDelayNs = preSkip.toLong() * 1_000_000_000L / SAMPLE_RATE
                setByteBuffer("csd-1", longBuffer(codecDelayNs))
                setByteBuffer("csd-2", longBuffer(OPUS_SEEK_PREROLL_NS))
            }
        }

    private fun aacFormat(config: ByteArray): MediaFormat =
        MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            SAMPLE_RATE,
            CHANNEL_COUNT,
        ).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(config))
        }

    private fun flacFormat(config: ByteArray): MediaFormat =
        MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_FLAC,
            SAMPLE_RATE,
            CHANNEL_COUNT,
        ).apply {
            if (config.isNotEmpty()) {
                setByteBuffer("csd-0", ByteBuffer.wrap(config))
            }
        }
}

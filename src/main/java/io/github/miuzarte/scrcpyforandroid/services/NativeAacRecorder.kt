package io.github.miuzarte.scrcpyforandroid.services

import android.media.MediaCodec
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.Codec
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * 把输入音频转成带 ADTS 头的 AAC 裸流文件。
 *
 * 编解码链路见 [AudioRecorderBase]；本类只负责在每个 AAC 包前写 7 字节 ADTS 头，
 * 使裸流可被独立播放器识别。
 */
class NativeAacRecorder(
    outputFile: File,
    inputCodec: Codec,
    bitRate: Int,
) : AudioRecorderBase(inputCodec, bitRate) {
    private val output = FileOutputStream(outputFile)

    override val tag: String = "NativeAacRecorder"

    override fun writeEncodedAac(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
    ) {
        val data = ByteArray(info.size)
        buffer.get(data)
        output.write(adtsHeader(info.size))
        output.write(data)
    }

    override fun onReleaseExtra() {
        runCatching { output.flush() }
        runCatching { output.close() }
    }

    /** ADTS 头：固定 48 kHz、双声道、AAC LC。 */
    private fun adtsHeader(payloadSize: Int): ByteArray {
        val packetSize = payloadSize + ADTS_HEADER_SIZE
        val profile = 2
        val freqIndex = 3
        val channelConfig = CHANNEL_COUNT
        return byteArrayOf(
            0xFF.toByte(),
            0xF1.toByte(),
            (((profile - 1) shl 6) or (freqIndex shl 2) or (channelConfig shr 2)).toByte(),
            ((((channelConfig and 3) shl 6) or (packetSize shr 11)).and(0xFF)).toByte(),
            ((packetSize shr 3) and 0xFF).toByte(),
            ((((packetSize and 7) shl 5) or 0x1F).and(0xFF)).toByte(),
            0xFC.toByte(),
        )
    }

    companion object {
        private const val ADTS_HEADER_SIZE = 7
    }
}

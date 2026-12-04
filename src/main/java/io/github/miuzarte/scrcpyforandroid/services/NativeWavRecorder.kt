package io.github.miuzarte.scrcpyforandroid.services

import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.Codec
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 把输入音频解码成 PCM 后按 WAV 容器落盘。
 *
 * 编解码链路见 [AudioRecorderBase]；本类不编码，解码出的 PCM 直接追加，
 * 收尾时回填 44 字节 WAV 头。文件先占位头部再追加，因此可用 [RandomAccessFile] 回写。
 */
class NativeWavRecorder(
    outputFile: File,
    inputCodec: Codec,
) : AudioRecorderBase(inputCodec, 0) {
    private val output = RandomAccessFile(outputFile, "rw")

    private var bytesWritten = 0L

    override val tag: String = "NativeWavRecorder"

    override val encodesAudio: Boolean = false

    init {
        output.setLength(0)
        output.write(ByteArray(WAV_HEADER_SIZE))
    }

    override fun writePcm(
        data: ByteArray,
        size: Int,
    ) {
        output.write(data, 0, size)
        bytesWritten += size
    }

    override fun onReleaseExtra() {
        runCatching {
            output.seek(0)
            output.write(wavHeader(bytesWritten))
        }
        runCatching { output.close() }
    }

    private fun wavHeader(dataSize: Long): ByteArray {
        val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        val riffSize = (dataSize + 36L).coerceAtMost(UInt.MAX_VALUE.toLong()).toInt()
        val pcmSize = dataSize.coerceAtMost(UInt.MAX_VALUE.toLong()).toInt()
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(riffSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(CHANNEL_COUNT.toShort())
        header.putInt(SAMPLE_RATE)
        header.putInt(AudioCodecShared.BYTES_PER_SECOND_PCM_16_STEREO)
        header.putShort((CHANNEL_COUNT * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmSize)
        return header.array()
    }

    companion object {
        private const val WAV_HEADER_SIZE = 44
    }
}

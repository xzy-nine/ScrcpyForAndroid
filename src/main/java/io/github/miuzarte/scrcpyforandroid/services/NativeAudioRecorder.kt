package io.github.miuzarte.scrcpyforandroid.services

import android.media.MediaCodec
import android.media.MediaMuxer
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.Codec
import java.io.File
import java.nio.ByteBuffer

/**
 * 把输入音频转成 MP4 容器里的单条 AAC 音轨。
 *
 * 编解码链路见 [AudioRecorderBase]；本类只负责把编码输出写进 [MediaMuxer]：
 * 编码器首次报告输出格式时登记 track 并启动 muxer，此后每个样本按 track 写入。
 */
class NativeAudioRecorder(
    outputFile: File,
    inputCodec: Codec,
    bitRate: Int,
) : AudioRecorderBase(inputCodec, bitRate) {
    private val muxer = MediaMuxer(
        outputFile.absolutePath,
        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
    )

    private var trackIndex = -1
    private var muxerStarted = false

    override val tag: String = "NativeAudioRecorder"

    override fun onEncoderFormatChanged() {
        if (trackIndex >= 0) {
            throw IllegalStateException("encoder output format changed twice")
        }
        val currentEncoder = encoder ?: return
        trackIndex = muxer.addTrack(currentEncoder.outputFormat)
        muxer.start()
        muxerStarted = true
    }

    override fun writeEncodedAac(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
    ) {
        // muxer 未启动说明编码器尚未报告格式，样本没有归属 track，只能丢弃。
        if (!muxerStarted || trackIndex < 0) return
        muxer.writeSampleData(trackIndex, buffer, info)
    }

    override fun onReleaseExtra() {
        runCatching {
            if (muxerStarted) {
                muxer.stop()
            }
        }
        runCatching { muxer.release() }
    }
}

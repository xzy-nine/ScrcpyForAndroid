package io.github.miuzarte.scrcpyforandroid.services

import io.github.miuzarte.scrcpyforandroid.scrcpy.ClientOptions
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.AudioSource
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.CameraFacing
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.Codec
import io.github.miuzarte.scrcpyforandroid.scrcpy.Shared.VideoSource
import com.xzyht.notifyrelay.domain.feature.scrcpy.model.ScrcpyOptions
import com.xzyht.notifyrelay.domain.feature.scrcpy.model.ScrcpySettings

/**
 * 把统一配置翻译成引擎启动参数。
 *
 * 界面与各平台入口共用这一处映射，避免同一份字段解释散落到调用点。
 * 读取配置字段一律带 `this@toClientOptions` 限定：`apply` 作用域内同名属性指向 [ClientOptions]。
 *
 * @return 可直接交给 [io.github.miuzarte.scrcpyforandroid.scrcpy.Scrcpy.start] 的参数
 */
fun ScrcpySettings.toClientOptions(): ClientOptions {
    val config = this
    return ClientOptions().apply {
        video = !config.noVideo
        audio = config.audioEnabled
        control = !config.noControl
        videoCodec = Codec.fromString(config.videoCodec, Codec.Type.VIDEO)
        audioCodec = Codec.fromString(config.audioCodec, Codec.Type.AUDIO)
        videoBitRate = (config.videoBitrate.toFloatOrNull()?.times(1_000_000) ?: 0f).toInt()
        audioBitRate = (config.audioBitrate.filter(Char::isDigit).toIntOrNull() ?: 0) * 1_000
        maxSize = (config.maxSize.toIntOrNull() ?: 0).toUShort()
        maxFps = config.maxFps
        videoSource = VideoSource.fromString(config.videoSource)
        if (config.videoSource == "camera") {
            cameraId = config.cameraId
            cameraFacing = CameraFacing.fromString(config.cameraFacing)
            cameraSize = ScrcpyOptions.cameraSizeValue(config)
            cameraAr = config.cameraAspectRatio
            cameraFps = (config.cameraFps.toIntOrNull() ?: 0).toUShort()
            cameraHighSpeed = config.cameraHighSpeed
        }
        audioSource = AudioSource.fromString(ScrcpyOptions.audioSourceValue(config))
        audioDup = config.audioDup
        audioPlayback = !config.audioPlaybackDisabled
        requireAudio = config.requireAudio
        displayId = config.displayId.toIntOrNull() ?: -1
        newDisplay = ScrcpyOptions.buildNewDisplay(config)
        crop = ScrcpyOptions.buildCrop(config).orEmpty()
        videoEncoder = config.videoEncoder
        audioEncoder = config.audioEncoder
        videoCodecOptions = config.videoCodecOptions
        audioCodecOptions = config.audioCodecOptions
        turnScreenOff = config.screenOff && !config.noControl
    }
}

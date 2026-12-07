package io.github.miuzarte.scrcpyforandroid.services

import com.xzyht.notifyrelay.domain.feature.scrcpy.model.ScrcpySettings
import com.xzyht.notifyrelay.data.config.ScrcpySettingsStore

/**
 * 子模块内的配置读写入口。
 *
 * 配置结构与键由 :data 的 [ScrcpySettings] 与 [ScrcpySettingsStore] 统一承载，
 * 本文件只提供子模块内部使用的短名入口。
 */

/** 读取当前配置；[deviceUuid] 为空时按设备字段取默认值。 */
internal fun loadScrcpySettings(deviceUuid: String? = null): ScrcpySettings = ScrcpySettingsStore.load(deviceUuid)

/** 保存配置。 */
internal fun saveScrcpySettings(
    deviceUuid: String?,
    settings: ScrcpySettings,
) = ScrcpySettingsStore.save(deviceUuid, settings)

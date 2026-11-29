package io.github.miuzarte.scrcpyforandroid.services

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import notifyrelay.data.config.ScrcpyDefaults

/**
 * 设备快捷方式的 Intent 构造。
 *
 * 固定快捷方式与动态快捷方式共用同一份目标与参数约定：目标活动由宿主给出，
 * 子模块不引用宿主的活动类；参数键以 `shortcut_` 为前缀，与活动侧的读取键一致。
 */
internal object ShortcutIntents {
    const val EXTRA_IP = "shortcut_device_ip"
    const val EXTRA_PORT = "shortcut_device_port"
    const val EXTRA_NAME = "shortcut_device_name"
    const val EXTRA_UUID = "shortcut_device_uuid"

    /**
     * 构造指向目标活动的启动 Intent。
     *
     * @param context 调用方上下文
     * @param targetActivity 目标活动
     * @param deviceIp 设备地址
     * @param devicePort adb 端口
     * @param deviceName 设备显示名
     * @param deviceUuid 设备标识；无此概念的入口传空
     */
    fun build(
        context: Context,
        targetActivity: Class<*>,
        deviceIp: String,
        devicePort: Int = ScrcpyDefaults.ADB_PORT,
        deviceName: String,
        deviceUuid: String = "",
    ): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            component = ComponentName(context, targetActivity)
            putExtra(EXTRA_IP, deviceIp)
            putExtra(EXTRA_PORT, devicePort)
            putExtra(EXTRA_NAME, deviceName)
            if (deviceUuid.isNotBlank()) putExtra(EXTRA_UUID, deviceUuid)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
}

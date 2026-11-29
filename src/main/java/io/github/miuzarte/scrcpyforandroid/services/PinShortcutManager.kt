package io.github.miuzarte.scrcpyforandroid.services

import android.content.Context
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Icon
import notifyrelay.data.config.ScrcpyDefaults

/**
 * 桌面快捷方式创建。
 *
 * 目标活动由调用方给出：全屏投屏活动属于宿主应用，子模块不引用具体类。
 */
object PinShortcutManager {
    /**
     * 请求固定一个设备快捷方式。
     *
     * @param context 调用方上下文
     * @param targetActivity 快捷方式启动的活动
     * @param iconResId 快捷方式图标
     * @param deviceName 设备显示名
     * @param deviceIp 设备地址
     * @param devicePort adb 端口
     * @return 系统是否接受请求
     */
    fun createPinnedShortcut(
        context: Context,
        targetActivity: Class<*>,
        iconResId: Int,
        deviceName: String,
        deviceIp: String,
        devicePort: Int = ScrcpyDefaults.ADB_PORT,
    ): Boolean {
        val shortcutManager = context.getSystemService(android.content.pm.ShortcutManager::class.java) ?: return false
        if (!shortcutManager.isRequestPinShortcutSupported) return false

        return try {
            val shortcut =
                ShortcutInfo.Builder(context, "pinned_" + deviceIp + "_" + devicePort)
                    .setShortLabel(deviceName)
                    .setLongLabel(deviceName)
                    .setIcon(Icon.createWithResource(context, iconResId))
                    .setIntent(
                        ShortcutIntents.build(
                            context = context,
                            targetActivity = targetActivity,
                            deviceIp = deviceIp,
                            devicePort = devicePort,
                            deviceName = deviceName,
                        ),
                    )
                    .build()
            shortcutManager.requestPinShortcut(shortcut, null)
        } catch (_: Exception) {
            false
        }
    }
}

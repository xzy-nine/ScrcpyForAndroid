package io.github.miuzarte.scrcpyforandroid.services

import android.content.Context
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Icon

/**
 * 动态快捷方式更新。
 *
 * 目标活动与图标由调用方给出，子模块不引用宿主的具体活动类。
 */
object DynamicShortcutManager {
    private const val MAX_SHORTCUTS = 4

    /**
     * 把在线设备同步为动态快捷方式。
     *
     * @param context 调用方上下文
     * @param targetActivity 快捷方式启动的活动
     * @param iconResId 快捷方式图标
     */
    fun updateShortcuts(
        context: Context,
        targetActivity: Class<*>,
        iconResId: Int,
    ) {
        val shortcutManager = context.getSystemService(android.content.pm.ShortcutManager::class.java) ?: return

        val shortcuts =
            loadOnlineDevicesFromApp()
                .filter { it.deviceType?.lowercase() != "pc" }
                .take(MAX_SHORTCUTS)
                .map { device ->
                    ShortcutInfo.Builder(context, "device_" + device.uuid)
                        .setShortLabel(device.displayName)
                        .setIcon(Icon.createWithResource(context, iconResId))
                        .setIntent(
                            ShortcutIntents.build(
                                context = context,
                                targetActivity = targetActivity,
                                deviceIp = device.ip,
                                deviceName = device.displayName,
                                deviceUuid = device.uuid,
                            ),
                        )
                        .build()
                }

        try {
            shortcutManager.dynamicShortcuts = shortcuts
        } catch (_: Exception) {
        }
    }
}

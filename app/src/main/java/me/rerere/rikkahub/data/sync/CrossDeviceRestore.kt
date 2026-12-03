package me.rerere.rikkahub.data.sync

import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Avatar
import java.io.File

/**
 * 备份在设备 A 生成、在设备 B 恢复时的核心判定（RM-046）。
 *
 * 只做纯计算：不读盘、不碰 Room、不改备份格式。输入是已经解码好的设置与暂存区里的文件清单，
 * 输出是恢复后应当落盘的设置。属于「那台设备」而不属于「这份数据」的东西都在这里定死：
 *
 * - 托管文件引用：由 [BackupFileUris.restoreReference] 判定；备份包里带着的文件改写到目标设备的
 *   filesDir，包外引用原样保留（目标机上恰好有同名文件也不绑定）。
 * - Web 服务开关与访问口令：恢复后一律是关闭与空口令。备份里通常已经是这个值（导出时清空），
 *   但旧版本、原版 RikkaHub 或手工构造的包可能带着 true 与别人的口令；设备 B 不该因为恢复一次备份
 *   就对外监听，也不该接受设备 A 的访问口令。
 * - 启动次数不在 [Settings] 里：它随备份包的 settings.json 携带，恢复时写回备份值，不在这个对象里处理。
 */
internal object CrossDeviceRestore {
    /**
     * 启动次数在恢复后的取值：备份包里带的是产生备份那台设备上的计数，恢复时按备份值写回，
     * 和它当年还在 [Settings] 里时的行为一致；更早的备份没有这个字段，按 0 恢复。
     */
    fun launchCountAfterRestore(backupLaunchCount: Int?): Int = backupLaunchCount ?: 0

    fun settingsAfterRestore(
        settings: Settings,
        filesDir: File,
        folders: Set<String>,
        staged: Set<String>,
    ): Settings {
        fun relocate(value: String) = BackupFileUris.restoreUri(value, filesDir, folders, staged)
        fun avatar(value: Avatar) = if (value is Avatar.Image) value.copy(url = relocate(value.url)) else value
        return settings.copy(
            webServerEnabled = false,
            webServerAccessPassword = "",
            displaySetting = settings.displaySetting.copy(userAvatar = avatar(settings.displaySetting.userAvatar)),
            assistants = settings.assistants.map { assistant ->
                assistant.copy(avatar = avatar(assistant.avatar), background = assistant.background?.let(::relocate))
            },
        )
    }
}

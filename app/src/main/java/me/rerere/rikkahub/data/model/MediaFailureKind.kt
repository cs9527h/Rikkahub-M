package me.rerere.rikkahub.data.model

/**
 * 一次生成失败的原因分类。
 *
 * [retryable] 表示「再点一次重试有意义」：临时网络问题、限流、服务端 5xx、空结果、本地写文件失败
 * 都可以重试；密钥无效、参数被接口拒绝、额度用尽、厂商配置被删掉则是重试也不会自己好，
 * 界面据此只保留「重新生成」（换一个版本重新提交），不再把「重试」摆给用户。
 */
enum class MediaFailureKind(val retryable: Boolean) {
    /** 网络抖动、连接被重置等临时错误 */
    TRANSIENT(true),

    /** 请求超时 */
    TIMEOUT(true),

    /** 被限流，等一会儿还能再试 */
    RATE_LIMITED(true),

    /** 服务端 5xx */
    SERVER_ERROR(true),

    /** 服务端说成功，但结果里没有可用的文件（空 b64、0 字节下载） */
    EMPTY_RESULT(true),

    /** 结果下载到本地时写文件失败（没有更细的原因，例如重命名失败） */
    SAVE_FAILED(true),

    /** 本地存储空间不足，清出空间后可以重试 */
    STORAGE_FULL(true),

    /** 应用没有写结果文件的权限，重试不会自己好，要用户自己处理 */
    PERMISSION_DENIED(false),

    /** 本地写入过程中的 I/O 错误（目录被删、设备断开等），可以重试 */
    IO_ERROR(true),

    /** 服务端的任务被撤销 */
    REMOTE_CANCELLED(true),

    /** 服务端的任务过期，结果已不可取 */
    EXPIRED(true),

    /** 应用进程在生成途中结束，任务被中断 */
    INTERRUPTED(true),

    /** 密钥无效或没有权限 */
    AUTHENTICATION(false),

    /** 参数或请求被接口明确拒绝 */
    INVALID_REQUEST(false),

    /** 额度用尽 / 账户欠费 */
    QUOTA_EXCEEDED(false),

    /** 记录的厂商已经从设置里删除 */
    PROVIDER_MISSING(false),

    /** 未能归类的错误：保留重试，让用户自己决定 */
    UNKNOWN(true);

    companion object {
        /** 解析数据库里存的名字；认不出来（旧记录、手工改坏）时按 [UNKNOWN] 处理 */
        fun fromStorage(value: String?): MediaFailureKind? =
            value?.let { name -> entries.firstOrNull { it.name == name } }

        fun retryable(kind: MediaFailureKind?): Boolean = kind?.retryable ?: true
    }
}

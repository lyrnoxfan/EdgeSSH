package com.lyrnox.edgessh.ssh

/** SFTP 绝对路径。目录项和文档提供方给出的名称都只允许是一个分量。 */
internal object RemotePaths {
    fun nameError(name: String): String? = when {
        name.isBlank() -> "请输入名称"
        name.trim() == "." || name.trim() == ".." -> "请使用 . 和 .. 以外的名称"
        '/' in name || '\\' in name -> "名称中请勿使用 / 或 \\"
        name.any { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' } ->
            "名称中含有控制字符"
        '\ufffd' in name || (name.any { it.isSurrogate() } && !Charsets.UTF_8.newEncoder().canEncode(name)) ->
            "名称编码无效"
        else -> null
    }

    fun checkedName(name: String): String {
        nameError(name)?.let { throw IllegalArgumentException(it) }
        return name // 保留合法空格，避免操作到另一个文件。
    }

    fun directory(path: String): String {
        require(path.startsWith('/')) { "请使用远端绝对路径" }
        val clean = path.trimEnd('/').ifEmpty { "/" }
        if (clean != "/") clean.drop(1).split('/').forEach { checkedName(it) }
        return clean
    }

    fun target(path: String): String {
        require(path != "/" && !path.endsWith('/')) { "请选择具体的文件或文件夹" }
        return directory(path)
    }

    fun join(parent: String, name: String): String =
        "${directory(parent).trimEnd('/')}/${checkedName(name)}"

    fun parent(path: String): String = directory(path).substringBeforeLast('/').ifEmpty { "/" }
}

/** 用显式栈做后序遍历。isDirectory 必须查询当前对象自身（lstat），而非链接目标。 */
internal fun deleteRemoteTree(
    root: String,
    allowDirectory: Boolean,
    isDirectory: (String) -> Boolean,
    children: (String) -> List<String>,
    removeFile: (String) -> Unit,
    removeDirectory: (String) -> Unit,
    checkActive: () -> Unit,
) {
    data class Step(val path: String, val visited: Boolean = false)
    val stack = ArrayDeque<Step>()
    stack.addLast(Step(RemotePaths.target(root)))
    while (stack.isNotEmpty()) {
        checkActive()
        val (path, visited) = stack.removeLast()
        if (visited) {
            removeDirectory(path)
        } else if (!isDirectory(path)) {
            checkActive()
            removeFile(path)
        } else {
            check(path != root || allowDirectory) { "文件已变成目录，请刷新后重试" }
            stack.addLast(Step(path, visited = true))
            children(path).forEach { name ->
                if (name != "." && name != "..") {
                    stack.addLast(Step(RemotePaths.join(path, name)))
                }
            }
            // 列目录期间若被换成链接，在操作任何子项前停止。
            check(isDirectory(path)) { "目录类型已变化，请刷新后重试" }
        }
    }
}

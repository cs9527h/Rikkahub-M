package me.rerere.workspace

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * 把项目模板的文件区复制到一个全新的工作区。
 *
 * 只复制 FILES 区：`linux/` 里的 Rootfs 是运行时缓存，复制它既慢又会把旧设备架构带过去。
 * 符号链接一律拒绝，避免模板把项目目录外的文件带进新项目；目标目录必须为空，绝不覆盖。
 */
object WorkspaceTemplateCopier {
    data class Result(val files: Int, val directories: Int, val bytes: Long)

    class UnsafeTemplateEntryException(path: Path) :
        IOException("Template contains a symbolic link or special file: $path")

    fun copyFiles(sourceFiles: Path, targetFiles: Path): Result {
        require(Files.isDirectory(sourceFiles)) { "Template source is not a directory: $sourceFiles" }
        require(!Files.exists(targetFiles)) { "Template destination already exists: $targetFiles" }
        require(!targetFiles.startsWith(sourceFiles)) { "Template destination must be outside the source tree" }
        Files.createDirectories(targetFiles)

        var files = 0
        var directories = 0
        var bytes = 0L
        Files.walkFileTree(sourceFiles, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(dir)) throw UnsafeTemplateEntryException(dir)
                val relative = sourceFiles.relativize(dir)
                val target = targetFiles.resolve(relative.toString())
                if (relative.toString().isNotEmpty()) {
                    Files.createDirectory(target)
                    directories++
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Files.isSymbolicLink(file) || !attrs.isRegularFile) {
                    throw UnsafeTemplateEntryException(file)
                }
                val target = targetFiles.resolve(sourceFiles.relativize(file).toString())
                Files.copy(file, target)
                files++
                bytes += attrs.size()
                return FileVisitResult.CONTINUE
            }
        })
        return Result(files = files, directories = directories, bytes = bytes)
    }
}

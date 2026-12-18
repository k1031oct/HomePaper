package app.homepaper.prototype.domain.backup

import java.io.File

/**
 * Pure-Kotlin helper for pre-restore local directory snapshot and rollback-safe swap.
 *
 * Ensures existing local document images remain recoverable even if an I/O or database
 * commit error happens mid-restore.
 */
object BackupDirectorySwapper {

    fun copyDirectoryContents(sourceDir: File, destDir: File) {
        destDir.deleteRecursively()
        destDir.mkdirs()
        if (!sourceDir.exists()) return
        sourceDir.listFiles()?.forEach { child ->
            if (child.isFile) {
                child.copyTo(File(destDir, child.name), overwrite = true)
            }
        }
    }

    fun replaceDirectoryFromIncoming(
        targetDir: File,
        incomingDir: File,
        rollbackDir: File,
        onAfterFilesCopied: () -> Unit = {},
    ) {
        if (!rollbackDir.exists()) {
            throw IllegalStateException("復元前退避ディレクトリが存在しません。")
        }
        try {
            targetDir.mkdirs()
            targetDir.listFiles()?.forEach { child ->
                if (!child.deleteRecursively()) {
                    throw IllegalStateException("既存画像ファイルの置換準備に失敗しました: ${child.name}")
                }
            }
            incomingDir.listFiles()?.forEach { incoming ->
                if (incoming.isFile) {
                    incoming.copyTo(File(targetDir, incoming.name), overwrite = true)
                }
            }
            onAfterFilesCopied()
        } catch (e: Exception) {
            runCatching { restoreDirectoryFromRollback(targetDir, rollbackDir) }
            throw e
        }
    }

    fun restoreDirectoryFromRollback(targetDir: File, rollbackDir: File) {
        if (!rollbackDir.exists()) return
        targetDir.mkdirs()
        targetDir.listFiles()?.forEach { child ->
            if (!child.deleteRecursively()) {
                throw IllegalStateException("ロールバック復元中にファイル削除に失敗しました: ${child.name}")
            }
        }
        rollbackDir.listFiles()?.forEach { f ->
            if (f.isFile) {
                f.copyTo(File(targetDir, f.name), overwrite = true)
            }
        }
    }

    /**
     * Executes a full copy-to-rollback -> swap -> optional commit hook sequence,
     * rolling back [targetDir] if any error occurs before completion.
     */
    fun executeWithRollback(
        targetDir: File,
        incomingDir: File,
        rollbackDir: File,
        onAfterFilesCopied: () -> Unit = {},
    ) {
        copyDirectoryContents(targetDir, rollbackDir)
        replaceDirectoryFromIncoming(
            targetDir = targetDir,
            incomingDir = incomingDir,
            rollbackDir = rollbackDir,
            onAfterFilesCopied = onAfterFilesCopied,
        )
        rollbackDir.deleteRecursively()
    }
}

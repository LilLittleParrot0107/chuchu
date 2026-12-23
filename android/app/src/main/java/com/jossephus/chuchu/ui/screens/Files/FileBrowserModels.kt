package com.jossephus.chuchu.ui.screens.Files

import java.util.Locale

enum class ConnectionTab {
    Terminal,
    Files,
}

/** Hai nua cua tab Files: duyet file, va trang thai may. */
enum class FilesSegment {
    File,
    Machine,
}

enum class FileEntryType {
    Directory,
    File,
    Symlink,
    Other,
}

enum class FileSort {
    Name,
    Size,
    Modified,
}

data class FileBrowserEntry(
    val name: String,
    val path: String,
    val type: FileEntryType,
    val sizeBytes: Long? = null,
    val modifiedAtText: String? = null,
)

data class UploadProgress(
    val fileName: String,
    val bytesWritten: Long,
    val totalBytes: Long,
    val fileIndex: Int,
    val totalFiles: Int,
) {
    val percent: Int get() = if (totalBytes > 0) (bytesWritten * 100 / totalBytes).toInt().coerceAtMost(100) else 0
}

data class FileBrowserUiState(
    val currentPath: String = "/",
    val entries: List<FileBrowserEntry> = emptyList(),
    val sort: FileSort = FileSort.Name,
    val isLoading: Boolean = false,
    val error: String? = null,
    val resolvedHomePath: String? = null,
    val uploadProgress: UploadProgress? = null,
)

fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes b"
        bytes < 1024 * 1024 -> "${String.format(Locale.US, "%.1f", bytes / 1024.0)} kb"
        bytes < 1024 * 1024 * 1024 -> "${String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))} mb"
        else -> "${String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0 * 1024.0))} gb"
    }
}

/**
 * Boc dau nhay cho duong dan truoc khi dan vao terminal.
 *
 * Ten file tu dien thoai hay co dau cach ("Anh chup man hinh.png") — dan tho vao
 * shell la gay lam hai doi so. Khong co ky tu kho thi de nguyen cho de doc.
 */
fun shellQuotePath(path: String): String =
    if (path.none { it.isWhitespace() || it in "'\"\\$`&;|<>()*?[]#~!" }) path
    else "'" + path.replace("'", "'\\''") + "'"

/**
 * Trang thai nua MACHINE.
 *
 * [readout] giu lai ca khi [error] khac null: mat mang thi van co so cu de nhin,
 * con tuoi that thi lay tu `readout.snapshot.ts` — khong bao gio ve so nguoi
 * nhu so song.
 */
data class MachineUiState(
    val readout: com.jossephus.chuchu.data.model.machine.MachineReadout? = null,
    val error: String? = null,
)

/**
 * Chon thu muc home that su trong cac nguon co the co.
 *
 * Loai "/" va chuoi rong: goc KHONG BAO GIO la home cua nguoi dung, ma no chui
 * vao rat de — `sftpRealpath` tra "/" khi khong co engine, va cache home cua tab
 * cung giu "/" neu tab Files mo luc phien chua ket noi xong. Nhan "/" la di tao
 * "/inbox", mkdir bi tu choi, roi upload chet voi "SFTP open protocol error"
 * (bug user gap 3/9/2026).
 */
fun pickRemoteHome(vararg candidates: String?): String? =
    candidates.asSequence()
        .mapNotNull { it?.trim()?.trimEnd('/')?.takeIf { p -> p.isNotEmpty() } }
        .firstOrNull()

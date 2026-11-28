package com.vinda98.ytdlp

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/**
 * ffmpeg 由 youtubedl-android 的 ffmpeg 模块以 jniLibs 形式打包:
 *   libffmpeg.so      —— 真正的可执行文件(打包成 .so 才能进 APK,落在 nativeLibraryDir)
 *   libffmpeg.zip.so  —— 其依赖的共享库(libavcodec 等),需解压到磁盘供 dlopen
 *   libffprobe.so     —— 探测用,随包附带
 *
 * 可执行文件必须在 nativeLibraryDir(受 W^X 限制,应用私有目录不能 exec),
 * 共享库目录通过 LD_LIBRARY_PATH 传给子进程。
 */
object FfmpegInstaller {

    private const val ZIP_LIB = "libffmpeg.zip.so"
    private const val EXE_LIB = "libffmpeg.so"
    private const val DIR_NAME = "ffmpeg"

    /**
     * 解压共享库(按大小做版本校验,APK 更新后自动重解压)。
     * 返回 (可执行文件路径, LD_LIBRARY_PATH);缺文件抛 IllegalStateException。
     */
    @Synchronized
    fun install(context: Context): Pair<String, String> {
        val nativeDir: String = context.applicationInfo.nativeLibraryDir
        val exe = File(nativeDir, EXE_LIB)
        val source = File(nativeDir, ZIP_LIB)
        check(exe.exists() && source.exists()) {
            "native 库缺失(extractNativeLibs 未开启?): $nativeDir"
        }
        val targetDir = File(context.noBackupFilesDir, DIR_NAME)
        val usrLib = File(targetDir, "usr/lib")

        val expectedSize = source.length().toString()
        val marker = File(targetDir, ".installed")
        if (!usrLib.isDirectory || marker.readTextOrNull() != expectedSize) {
            targetDir.deleteRecursively()
            targetDir.mkdirs()
            ZipInputStream(source.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val out = File(targetDir, entry.name)
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                    zis.closeEntry()
                }
            }
            marker.writeText(expectedSize)
        }
        // 共享库查找路径 = 解压目录 + nativeLibraryDir(libc++_shared.so 在后者)
        return exe.absolutePath to "$usrLib:$nativeDir"
    }

    private fun File.readTextOrNull(): String? = runCatching { readText() }.getOrNull()
}

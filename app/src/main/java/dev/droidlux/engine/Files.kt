package dev.droidlux.engine

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** File helpers that never follow symlinks: a rootfs is full of absolute links that point at the real phone. */
object Fs {
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun deleteTree(dir: File) {
        if (!Files.exists(dir.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(dir.toPath(), object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(d: Path, a: BasicFileAttributes): FileVisitResult {
                d.toFile().setWritable(true, true); d.toFile().setExecutable(true, true); d.toFile().setReadable(true, true)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult { Files.delete(f); return FileVisitResult.CONTINUE }
            override fun visitFileFailed(f: Path, e: IOException): FileVisitResult { Files.deleteIfExists(f); return FileVisitResult.CONTINUE }
            override fun postVisitDirectory(d: Path, e: IOException?): FileVisitResult { Files.delete(d); return FileVisitResult.CONTINUE }
        })
    }

    fun treeSize(dir: File): Long {
        if (!dir.exists()) return 0
        var total = 0L
        Files.walkFileTree(dir.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult { total += a.size(); return FileVisitResult.CONTINUE }
            override fun visitFileFailed(f: Path, e: IOException) = FileVisitResult.CONTINUE
        })
        return total
    }

    /**
     * Finds [path] inside a rootfs, following symlinks the way the Linux system would (absolute links point into
     * [root], not at the phone). Returns the real file, or null if it does not exist or the links loop.
     */
    fun resolveIn(root: File, path: String): File? {
        var parts = ArrayDeque(path.split('/').filter { it.isNotEmpty() && it != "." })
        var cur = root
        var hops = 0
        while (parts.isNotEmpty()) {
            val name = parts.removeFirst()
            if (name == "..") { if (cur != root) cur = cur.parentFile ?: root; continue }
            val next = File(cur, name)
            val p = next.toPath()
            if (Files.isSymbolicLink(p)) {
                if (++hops > 40) return null
                val target = Files.readSymbolicLink(p).toString()
                val rest = ArrayDeque(target.split('/').filter { it.isNotEmpty() && it != "." })
                rest.addAll(parts)
                parts = rest
                if (target.startsWith("/")) cur = root
                continue
            }
            if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return null
            cur = next
        }
        return cur
    }

    /** Resolves a tar entry name inside [root], or null if it would land outside it. */
    fun inside(root: File, name: String): File? {
        if (name.split('/').any { it == ".." }) return null
        val target = File(root, name.removePrefix("./").removePrefix("/"))
        val canonRoot = root.canonicalPath + File.separator
        // canonicalPath of the parent resolves any symlink an earlier entry planted.
        val parent = target.parentFile?.canonicalPath?.plus(File.separator) ?: return null
        return if (parent.startsWith(canonRoot) || parent == canonRoot) File(parent, target.name) else null
    }
}

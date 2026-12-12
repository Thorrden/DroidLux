package dev.droidlux.engine

import android.os.Build
import java.io.File

/**
 * Recognises what kind of file the user dropped in and explains, in plain words, why one can't boot.
 * DroidLux boots Linux *file systems* (rootfs archives) under proot. Whole-disk images need a virtual machine.
 */
object Importer {
    enum class Kind(val label: String) {
        Tar("tar archive"), Gzip("gzip-compressed file"), Xz("xz-compressed file"), Bzip2("bzip2-compressed file"),
        Zstd("zstd-compressed file"), Lz4("lz4-compressed file"),
        Iso("ISO 9660 disc image"), Qcow2("QEMU qcow2 disk image"), Vdi("VirtualBox VDI disk image"),
        Vmdk("VMware VMDK disk image"), Vhd("Hyper-V VHD/VHDX disk image"), Ext("raw ext2/3/4 disk image"),
        Gpt("raw disk image with a GPT partition table"), Mbr("raw disk image with an MBR partition table"),
        Squashfs("SquashFS image"), Zip("ZIP archive"), SevenZip("7-Zip archive"), Deb("Debian package (.deb)"),
        Elf("program (ELF binary)"), Unknown("unrecognised file"),
    }

    /** How many leading bytes [detect] wants: enough to reach the ISO 9660 signature at 32769. */
    const val HEAD = 34 * 1024

    fun detect(h: ByteArray): Kind {
        fun at(off: Int, vararg b: Int) = h.size >= off + b.size && b.indices.all { h[off + it].toInt() and 0xFF == b[it] }
        fun ascii(off: Int, s: String) = at(off, *s.map { it.code }.toIntArray())
        return when {
            ascii(257, "ustar") -> Kind.Tar
            at(0, 0x1F, 0x8B) -> Kind.Gzip
            at(0, 0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00) -> Kind.Xz
            ascii(0, "BZh") -> Kind.Bzip2
            at(0, 0x28, 0xB5, 0x2F, 0xFD) -> Kind.Zstd
            at(0, 0x04, 0x22, 0x4D, 0x18) -> Kind.Lz4
            at(0, 0x51, 0x46, 0x49, 0xFB) -> Kind.Qcow2
            ascii(0, "<<< ") || at(64, 0x7F, 0x10, 0xDA, 0xBE) -> Kind.Vdi
            ascii(0, "KDMV") || ascii(0, "# Disk DescriptorFile") -> Kind.Vmdk
            ascii(0, "conectix") || ascii(0, "vhdxfile") -> Kind.Vhd
            ascii(32769, "CD001") -> Kind.Iso
            ascii(0, "hsqs") -> Kind.Squashfs
            at(0, 0x50, 0x4B, 0x03, 0x04) -> Kind.Zip
            at(0, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> Kind.SevenZip
            ascii(0, "!<arch>") -> Kind.Deb
            at(0, 0x7F, 0x45, 0x4C, 0x46) -> Kind.Elf
            at(1080, 0x53, 0xEF) -> Kind.Ext
            ascii(512, "EFI PART") -> Kind.Gpt
            at(510, 0x55, 0xAA) -> Kind.Mbr
            looksLikeOldTar(h) -> Kind.Tar
            else -> Kind.Unknown
        }
    }

    /** Pre-POSIX tar has no "ustar" magic; its header checksum still has to add up. */
    private fun looksLikeOldTar(h: ByteArray): Boolean {
        if (h.size < 512) return false
        val stored = String(h, 148, 8, Charsets.US_ASCII).trim(' ', '\u0000').toIntOrNull(8) ?: return false
        var sum = 0
        for (i in 0 until 512) sum += if (i in 148 until 156) 32 else h[i].toInt() and 0xFF
        return sum == stored && h[0].toInt() != 0
    }

    /** Null when DroidLux can boot this kind, otherwise why not and what to do instead. */
    fun explain(k: Kind): String? = when (k) {
        Kind.Tar, Kind.Gzip, Kind.Xz, Kind.Bzip2 -> null
        Kind.Zstd, Kind.Lz4 -> "This is a ${k.label}. DroidLux can't unpack that compression yet. Recompress it as .tar.gz or .tar.xz."
        Kind.Iso -> "This is an ISO installer image. An ISO boots a kernel inside a virtual machine, which Android won't let apps do without root. " +
            "Use the distro's rootfs or \"minimal root filesystem\" download (.tar.gz / .tar.xz) instead."
        Kind.Qcow2, Kind.Vdi, Kind.Vmdk, Kind.Vhd, Kind.Gpt, Kind.Mbr ->
            "This is a ${k.label}. Whole disks need a virtual machine (such as QEMU). DroidLux boots the files inside a system: " +
                "on a computer, mount the image and pack its root folder with: tar -czpf rootfs.tar.gz -C /mnt/image ."
        Kind.Ext -> "This is a ${k.label}. Android can't mount it without root. On a computer run: " +
            "sudo mount -o loop image.img /mnt && sudo tar -czpf rootfs.tar.gz -C /mnt ."
        Kind.Squashfs -> "This is a SquashFS image (used inside live ISOs). Unpack it with unsquashfs on a computer and pack the result as .tar.gz."
        Kind.Zip, Kind.SevenZip -> "This is a ${k.label}. Linux systems lose their permissions and links in that format. Use a .tar.gz or .tar.xz rootfs."
        Kind.Deb -> "This is a single software package, not a whole system. Install a system first, then install packages inside it."
        Kind.Elf -> "This is a program, not a Linux system."
        Kind.Unknown -> "DroidLux doesn't recognise this file. It expects a Linux root filesystem archive (.tar, .tar.gz, .tar.xz or .tar.bz2)."
    }

    /** ELF e_machine of [f], or null if it isn't an ELF file. */
    fun elfMachine(f: File): Int? = runCatching {
        f.inputStream().use { s ->
            val h = ByteArray(20)
            if (s.read(h) < 20 || h[0].toInt() != 0x7F || h[1].toInt() != 'E'.code) return null
            (h[18].toInt() and 0xFF) or ((h[19].toInt() and 0xFF) shl 8)
        }
    }.getOrNull()

    fun archName(machine: Int) = when (machine) {
        0xB7 -> "ARM 64-bit (aarch64)"; 0x28 -> "ARM 32-bit (armhf)"; 0x3E -> "x86 64-bit"; 0x03 -> "x86 32-bit"
        0xF3 -> "RISC-V"; 0x08 -> "MIPS"; 0x15 -> "PowerPC 64-bit"; else -> "an unknown CPU (ELF machine $machine)"
    }

    private fun abiMachine(abi: String) = when (abi) {
        "arm64-v8a" -> 0xB7; "armeabi-v7a", "armeabi" -> 0x28; "x86_64" -> 0x3E; "x86" -> 0x03; else -> -1
    }

    /** True if a program built for [machine] runs natively on one of [abis] (the device's supported ABIs). */
    fun archOk(machine: Int, abis: List<String> = Build.SUPPORTED_ABIS.toList()) = abis.any { abiMachine(it) == machine }

    /** Rootfs archives often wrap everything in one top folder; move its contents up so / is the system root. */
    fun hoistSingleDir(root: File) {
        val kids = root.listFiles().orEmpty()
        val only = kids.singleOrNull() ?: return
        if (!only.isDirectory || only.name in setOf("etc", "usr", "bin")) return
        if (!File(only, "etc").exists() && !File(only, "usr").exists()) return
        only.listFiles().orEmpty().forEach { it.renameTo(File(root, it.name)) }
        only.delete()
    }

    fun family(root: File): String = when {
        Fs.resolveIn(root, "usr/bin/apt-get") != null -> "apt"
        Fs.resolveIn(root, "sbin/apk") != null -> "apk"
        Fs.resolveIn(root, "usr/bin/pacman") != null -> "pacman"
        Fs.resolveIn(root, "usr/bin/dnf") != null -> "dnf"
        Fs.resolveIn(root, "usr/bin/zypper") != null -> "zypper"
        Fs.resolveIn(root, "usr/bin/xbps-install") != null -> "xbps"
        else -> "unknown"
    }

    fun osRelease(root: File): Map<String, String> {
        val f = Fs.resolveIn(root, "etc/os-release") ?: Fs.resolveIn(root, "usr/lib/os-release") ?: return emptyMap()
        return runCatching {
            f.readLines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 } }
                .associate { (k, v) -> k.trim() to v.trim().trim('"', '\'') }
        }.getOrDefault(emptyMap())
    }

    /** Checks an unpacked rootfs; returns why it can't boot here, or null if it looks bootable. */
    fun validate(root: File, abis: List<String> = Build.SUPPORTED_ABIS.toList()): String? {
        if (Fs.resolveIn(root, "etc") == null) return "There's no /etc folder, so this isn't a Linux root filesystem."
        val sh = Fs.resolveIn(root, "bin/sh") ?: return "There's no /bin/sh, so nothing in this system can start."
        if (Fs.resolveIn(root, "usr/bin/env") == null && Fs.resolveIn(root, "bin/env") == null)
            return "There's no /usr/bin/env, which DroidLux needs to start the system cleanly."
        val m = elfMachine(sh) ?: return null // a script shell; the test boot will tell
        if (!archOk(m, abis)) return "This system is built for ${archName(m)}, but this device runs ${abis.joinToString()}. " +
            "Download the ${if (abis.first() == "x86_64") "x86_64 (amd64)" else "arm64 (aarch64)"} version instead."
        return null
    }

    /** Turns common failure output into a sentence a person can act on. */
    fun explainOutput(lines: List<String>): String? {
        val text = lines.takeLast(80).joinToString("\n")
        return when {
            "No space left" in text -> "The device ran out of storage."
            "Temporary failure resolving" in text || "Could not resolve" in text || "DNS" in text && "fail" in text ->
                "Linux couldn't reach the internet (DNS lookup failed). Check your connection or the DNS servers in Boot settings."
            "Unable to locate package" in text || "unable to select packages" in text || "target not found" in text ->
                "This package isn't available for this system's version or CPU."
            "Could not get lock" in text || "unable to lock database" in text -> "Another install is running inside this system. Wait and try again."
            "Exec format error" in text -> "A program in this system is built for a different CPU."
            "Function not implemented" in text || "Operation not permitted" in text ->
                "The system tried something Android doesn't allow apps to do (no root)."
            else -> null
        }
    }
}

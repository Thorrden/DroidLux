package dev.droidlux

import dev.droidlux.engine.BootConfig
import dev.droidlux.engine.Catalog
import dev.droidlux.engine.DeviceInfo
import dev.droidlux.engine.Fs
import dev.droidlux.engine.Importer
import dev.droidlux.engine.Importer.Kind
import dev.droidlux.engine.Perf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ImportTest {
    private fun head(vararg at: Pair<Int, ByteArray>) = ByteArray(Importer.HEAD).also { h -> at.forEach { (o, b) -> b.copyInto(h, o) } }
    private fun b(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }

    @Test fun detectsArchivesAndDiskImages() {
        assertEquals(Kind.Tar, Importer.detect(head(257 to "ustar".toByteArray())))
        assertEquals(Kind.Gzip, Importer.detect(head(0 to b(0x1F, 0x8B))))
        assertEquals(Kind.Xz, Importer.detect(head(0 to b(0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00))))
        assertEquals(Kind.Iso, Importer.detect(head(32769 to "CD001".toByteArray())))
        assertEquals(Kind.Qcow2, Importer.detect(head(0 to b(0x51, 0x46, 0x49, 0xFB))))
        assertEquals(Kind.Ext, Importer.detect(head(1080 to b(0x53, 0xEF))))
        assertEquals(Kind.Unknown, Importer.detect(ByteArray(100)))
        assertNull(Importer.explain(Kind.Gzip))
        assertNull(Importer.explain(Kind.Iso)) // live ISOs are unpacked through an installed system
        assertNotNull(Importer.explain(Kind.Qcow2))
    }

    @Test fun findsTheRootFilesystemInsideLiveIsos() {
        assertEquals(listOf("live/filesystem.squashfs"), Importer.isoLayers(listOf("live/vmlinuz", "live/filesystem.squashfs", "live/filesystem.packages")))
        val ubuntu = listOf("casper/minimal.standard.live.squashfs", "casper/minimal.standard.squashfs", "casper/minimal.en.squashfs",
            "casper/minimal.squashfs", "casper/minimal.standard.enhanced-secureboot.squashfs", "casper/minimal.squashfs.gpg")
        assertEquals(listOf("casper/minimal.squashfs", "casper/minimal.standard.squashfs"), Importer.isoLayers(ubuntu))
        assertEquals(listOf("arch/x86_64/airootfs.sfs"), Importer.isoLayers(listOf("arch/x86_64/airootfs.sfs", "arch/boot/x86_64/vmlinuz-linux")))
        assertEquals(listOf("manjaro/x86_64/rootfs.sfs", "manjaro/x86_64/desktopfs.sfs"),
            Importer.isoLayers(listOf("manjaro/x86_64/desktopfs.sfs", "manjaro/x86_64/livefs.sfs", "manjaro/x86_64/rootfs.sfs")))
        assertNull(Importer.explainIso(ubuntu))
        assertTrue(Importer.explainIso(listOf("bootmgr", "sources/install.wim"))!!.contains("Windows"))
        assertTrue(Importer.explainIso(listOf("System/Library/CoreServices/boot.efi"))!!.contains("macOS"))
        assertTrue(Importer.explainIso(listOf("pool/main/a/apt.deb"))!!.contains("couldn't find"))
    }

    @Test fun archCheckAcceptsOnlyRunnableCpus() {
        assertTrue(Importer.archOk(0xB7, listOf("arm64-v8a")))
        assertFalse(Importer.archOk(0x3E, listOf("arm64-v8a")))
        assertTrue(Importer.archOk(0x28, listOf("arm64-v8a", "armeabi-v7a")))
    }

    @Test fun validatesRootfsAndFollowsAbsoluteSymlinksInside() {
        val root = Files.createTempDirectory("rootfs").toFile()
        try {
            assertNotNull(Importer.validate(root, listOf("x86_64"))) // empty: not a system
            File(root, "etc").mkdirs()
            File(root, "usr/bin").mkdirs()
            // ELF header for aarch64 as the shell, reached through an absolute /bin -> /usr/bin link
            File(root, "usr/bin/sh").writeBytes(b(0x7F, 'E'.code, 'L'.code, 'F'.code) + ByteArray(14) + b(0xB7, 0x00))
            File(root, "usr/bin/env").writeText("")
            val linked = runCatching { Files.createSymbolicLink(File(root, "bin").toPath(), File("/usr/bin").toPath()) }.isSuccess
            if (linked) assertEquals(File(root, "usr/bin/sh").canonicalFile, Fs.resolveIn(root, "bin/sh")?.canonicalFile)
            else File(root, "usr/bin/sh").copyTo(File(root, "bin/sh")) // Windows without symlink rights: CI on Linux covers the link
            assertNull(Importer.validate(root, listOf("arm64-v8a")))
            assertTrue(Importer.validate(root, listOf("x86_64"))!!.contains("ARM 64-bit"))
        } finally { Fs.deleteTree(root) }
    }

    @Test fun hoistsSingleTopFolder() {
        val root = Files.createTempDirectory("rootfs").toFile()
        try {
            File(root, "debian-rootfs/etc").mkdirs()
            Importer.hoistSingleDir(root)
            assertTrue(File(root, "etc").isDirectory)
            assertFalse(File(root, "debian-rootfs").exists())
        } finally { Fs.deleteTree(root) }
    }

    @Test fun bootConfigRoundTripsAndRejectsBadValues() {
        val c = BootConfig(user = "alice", cpuCores = 4, memoryLimitMb = 2048, env = "A=1\nnot valid\nB=two", binds = "/sdcard:/mnt/sd\nbad")
        assertEquals(c, BootConfig.fromJson(JSONObject(c.toJson().toString())))
        assertEquals(listOf("A=1", "B=two"), c.envPairs())
        assertEquals(listOf("/sdcard:/mnt/sd"), c.bindPairs())
        assertEquals("root", BootConfig.fromJson(JSONObject().put("user", "Robert'); rm -rf /")).user)
    }

    @Test fun everyCatalogAppHasInfoAndAnInstallRecipe() {
        val apps = Catalog.parseApps(File("src/main/assets/apps.json").readText())
        assertTrue(apps.size >= 25)
        apps.forEach { a ->
            assertTrue(a.id, a.install.isNotEmpty() && a.website.startsWith("https://") && a.license.isNotBlank())
        }
        val low = DeviceInfo("Low", "arm64-v8a", 30, 4, 2L shl 30, 8L shl 30, isTv = false, lowRam = false)
        assertFalse(Perf.estimate(apps.first { it.id == "krita" }, low).good)
        assertTrue(Perf.estimate(apps.first { it.id == "htop" }, low).good)
    }

    @Test fun repairPicksFixFromInstallerOutput() {
        val lock = dev.droidlux.engine.Installer.repair("apt", listOf("E: Could not get lock /var/lib/dpkg/lock-frontend"))
        assertTrue(lock.cmd!!.contains("rm -f /var/lib/dpkg/lock") && lock.waitMs > 5_000 && !lock.dns)
        val dns = dev.droidlux.engine.Installer.repair("apk", listOf("ERROR: temporary failure resolving dl-cdn.alpinelinux.org"))
        assertTrue(dns.dns && dns.cmd!!.startsWith("apk update"))
        assertNull(dev.droidlux.engine.Installer.repair("unknown", emptyList()).cmd)
    }
}

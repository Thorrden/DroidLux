package dev.droidlux

import dev.droidlux.engine.Catalog
import dev.droidlux.engine.Check
import dev.droidlux.engine.Compat
import dev.droidlux.engine.DeviceInfo
import dev.droidlux.engine.Tier
import dev.droidlux.engine.Fs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EngineTest {
    private val catalog = File("src/main/assets/distros.json").readText()
    private val ubuntu get() = Catalog.parseDistros(catalog).first { it.id == "ubuntu" }
    private val engineOk = Check("engine", true, "runs")
    private val phone = DeviceInfo("Test", "arm64-v8a", 35, 8, 8L shl 30, 8L shl 30, isTv = false, lowRam = false)

    @Test fun versionsMergeAndNewReleasesShowUp() {
        val known = Catalog.parseDistros(catalog)
        val index = """
            nixos;26.05;arm64;default;20261201_01:00;/images/nixos/26.05/arm64/default/20261201_01:00/
            nixos;26.11;arm64;default;20261201_01:00;/images/nixos/26.11/arm64/default/20261201_01:00/
            nixos;26.11;amd64;default;20261201_01:00;/images/nixos/26.11/amd64/default/20261201_01:00/
            debian;duke;amd64;default;20261201_01:00;/images/debian/duke/amd64/default/20261201_01:00/
            debian;trixie;amd64;cloud;20261201_01:00;/images/debian/trixie/amd64/cloud/20261201_01:00/
            openwrt;25.12;arm64;default;20261201_01:00;/images/openwrt/25.12/arm64/default/20261201_01:00/
            newos;1.0;arm64;default;20261201_01:00;/images/newos/1.0/arm64/default/20261201_01:00/
        """.trimIndent()
        val found = Catalog.discover(known, index)
        // already listed, a cloud variant and router firmware are left out; new releases and new systems come in
        assertEquals(setOf("nixos-26.11", "debian-duke", "newos-1.0"), found.map { it.id }.toSet())
        assertEquals(setOf("arm64-v8a", "x86_64"), found.first { it.id == "nixos-26.11" }.rootfs.keys)
        val groups = Catalog.groups(known + found)
        assertEquals(known.map { it.group }.distinct().size + 1, groups.size) // only "Newos" is a new card
        assertEquals("nixos-26.11", groups.first { it[0].group == "NixOS" }[0].id) // a newer numbered release becomes the default
        assertEquals("debian-13", groups.first { it[0].group == "Debian" }[0].id) // testing and codename-only releases are not the default
        assertEquals("ubuntu-26.10", groups.first { it[0].group == "Ubuntu" }[0].id) // newest by number, not catalog order
        assertEquals("alpine-edge", groups.first { it[0].group == "Alpine" }.last().id)
        assertEquals(1, groups.count { g -> g.any { it.id == "ubuntu" } && g.any { it.id == "ubuntu-22.04" } })
    }

    @Test fun catalogParses() {
        val distros = Catalog.parseDistros(catalog)
        assertTrue(distros.isNotEmpty())
        assertTrue(distros.size >= 50)
        assertEquals(distros.size, distros.map { it.id }.toSet().size)
        distros.forEach { d ->
            assertTrue(d.id, d.rootfs.isNotEmpty() && d.rootfs.keys.all { it == "arm64-v8a" || it == "x86_64" })
            assertTrue(d.id, d.website.startsWith("https://"))
            d.rootfs.values.forEach {
                // pinned: https + sha256; image server: looked up and verified against its SHA256SUMS at install time
                if (it.url.startsWith("lxc:")) assertTrue(d.id, Regex("lxc:[a-z]+/[\\w.-]+/[a-z]+").matches(it.url))
                else { assertTrue(it.url.startsWith("https://")); assertEquals(64, it.sha256.length) }
            }
        }
        val apps = Catalog.parseApps(File("src/main/assets/apps.json").readText())
        assertTrue(apps.all { it.install.isNotEmpty() })
    }

    @Test fun compatPassesOnCapablePhone() {
        val checks = Compat.evaluate(ubuntu, phone, engineOk)
        assertTrue(checks.toString(), checks.all { it.ok })
        assertEquals(Tier.High, phone.tier)
    }

    @Test fun compatBlocksWrongCpuLowSpaceOldAndroid() {
        val old = phone.copy(abi = "armeabi-v7a", sdk = 28, ramBytes = 512L shl 20, freeBytes = 100L shl 20, cores = 4)
        val checks = Compat.evaluate(ubuntu, old, engineOk)
        assertEquals(4, checks.count { !it.ok })
        assertEquals(Tier.Low, old.tier)
    }

    @Test fun sha256MatchesKnownValueAndDetectsTampering() {
        val f = Files.createTempFile("dl", ".bin").toFile()
        f.writeText("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Fs.sha256(f))
        f.appendText("x")
        assertFalse(Fs.sha256(f) == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    @Test fun tarEntriesCannotEscapeRootfs() {
        val root = Files.createTempDirectory("rootfs").toFile()
        assertNotNull(Fs.inside(root, "./etc/hosts"))
        assertNotNull(Fs.inside(root, "/usr/bin/env"))
        assertNull(Fs.inside(root, "../../evil"))
        assertNull(Fs.inside(root, "etc/../../evil"))
    }

    @Test fun deleteTreeDoesNotFollowSymlinks() {
        val outside = Files.createTempDirectory("keep").toFile().also { File(it, "precious").writeText("x") }
        val root = Files.createTempDirectory("rootfs").toFile()
        val link = File(root, "link").toPath()
        val canLink = runCatching { Files.createSymbolicLink(link, outside.toPath()) }.isSuccess
        Fs.deleteTree(root)
        assertFalse(root.exists())
        if (canLink) assertTrue(File(outside, "precious").exists())
    }
}

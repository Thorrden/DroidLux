package dev.droidlux.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Rootfs(val url: String, val sha256: String)

data class Distro(
    val id: String,
    val name: String,
    val version: String,
    val family: String,
    val description: String,
    val minFreeMb: Long,
    val minRamMb: Long,
    val color: Long,
    val website: String,
    val rootfs: Map<String, Rootfs>, // keyed by Android ABI
    val source: String = "",
    val license: String = "",
    /** Imported by the user from their own file, not from the catalog. */
    val custom: Boolean = false,
    /** Versions of one system share a group and show as one card with a version picker. */
    val group: String = name,
    /** "distro/release/variant" on images.linuxcontainers.org, or "" when not served from there. */
    val lxc: String = "",
    /** Found in the image server's live index rather than shipped in distros.json. */
    val discovered: Boolean = false,
)

data class LinuxApp(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val website: String,
    val install: Map<String, String>, // keyed by distro family
    val source: String = "",
    val license: String = "",
    val sizeMb: Int = 0,
    val minRamMb: Int = 0,
    /** "light", "medium" or "heavy": how hard it pushes the CPU. */
    val weight: String = "light",
    /** "terminal", "desktop" or "browser". */
    val runs: String = "terminal",
    val notes: String = "",
)

/** A set of apps installed with a new system, after its desktop. */
data class Kit(val id: String, val name: String, val description: String, val apps: List<String>)

object Catalog {
    private val ESSENTIALS = listOf("firefox", "evince", "vlc", "mousepad", "ristretto", "xarchiver", "galculator")
    val KITS = listOf(
        Kit("none", "Just the desktop", "Terminal and file manager only. Add apps later from Software.", emptyList()),
        Kit("essentials", "Essentials", "Web browser, document viewer, VLC, text editor, image viewer, archive manager and calculator.", ESSENTIALS),
        Kit("standard", "Standard apps", "What a desktop normally comes with: the essentials plus LibreOffice, Thunderbird, a music player, " +
            "torrents, screenshots and a task manager.",
            ESSENTIALS + listOf("libreoffice", "thunderbird", "audacious", "transmission", "flameshot", "taskmanager")),
    )

    /** Software categories in the order the Software tab shows them. */
    val CATEGORIES = listOf("AI", "Internet", "Office", "Media", "Graphics", "Games", "Education", "Science", "Developer", "Editors", "Tools", "Servers", "System")

    @Volatile private var distrosCache: List<Distro>? = null
    @Volatile private var appsCache: List<LinuxApp>? = null

    fun distros(ctx: Context) = distrosCache ?: parseDistros(asset(ctx, "distros.json"))
        .let { it + discover(it, indexFile(ctx).takeIf { f -> f.exists() }?.readText().orEmpty()) }.also { distrosCache = it }

    private fun indexFile(ctx: Context) = File(ctx.filesDir, "lxc-index-system")

    /** Downloads the image server's index so new releases and systems show up without an app update. True if it changed. */
    fun refresh(ctx: Context): Boolean = runCatching {
        val text = (java.net.URL("${Installer.LXC_BASE}/meta/1.0/index-system").openConnection() as java.net.HttpURLConnection).run {
            connectTimeout = 15_000; readTimeout = 30_000
            inputStream.bufferedReader().use { it.readText() }
        }
        val f = indexFile(ctx)
        if (f.exists() && f.readText() == text) return false
        f.writeText(text)
        distrosCache = null
        true
    }.getOrDefault(false)

    /**
     * One list per system, in catalog order. Index 0 is the default: the newest numbered release that isn't a
     * pre-release. The rest follow newest first; unnumbered versions (rolling, edge, codenames) keep catalog order at the end.
     */
    fun groups(all: List<Distro>): List<List<Distro>> = all.groupBy { it.group }.values.map { v ->
        val (numbered, other) = v.partition { num(it.version) != null }
        val sorted = numbered.sortedWith { a, b -> compareVersions(num(b.version)!!, num(a.version)!!) } + other
        val default = sorted.firstOrNull { num(it.version) != null && !PREVIEW.containsMatchIn(it.version) } ?: v.first()
        listOf(default) + (sorted - default)
    }

    private val PREVIEW = Regex("testing|development|unstable|edge|rawhide|beta|alpha|rc", RegexOption.IGNORE_CASE)

    private fun num(v: String) = Regex("""^\d+(\.\d+)*""").find(v)?.value?.split('.')?.map { it.toInt() }

    private fun compareVersions(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) (a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }).let { if (it != 0) return it }
        return 0
    }

    /** Releases in the live index that distros.json doesn't list yet, described from a sibling release. */
    internal fun discover(known: List<Distro>, index: String): List<Distro> {
        val have = known.map { it.lxc }.toSet()
        return index.lineSequence().map { it.split(';') }.filter { it.size >= 6 && it[2] in ARCH }
            .groupBy({ Triple(it[0], it[1], it[3]) }, { ARCH.getValue(it[2]) })
            .filter { (k, _) -> k.third !in SKIP_VARIANTS && k.first !in SKIP && "${k.first}/${k.second}/${k.third}" !in have }
            .map { (k, abis) ->
                val (distro, release, variant) = k
                val lxc = "$distro/$release/$variant"
                val t = known.firstOrNull { it.lxc.substringBefore('/') == distro }
                val name = t?.name ?: distro.replaceFirstChar { it.uppercase() }
                val version = release.replaceFirstChar { it.uppercase() } + if (variant != "default") " ($variant)" else ""
                Distro(
                    id = "$distro-$release-$variant".lowercase().replace(Regex("[^a-z0-9.]+"), "-").removeSuffix("-default"),
                    name = name, version = version, family = t?.family ?: "unknown",
                    description = "$name $version, as published by images.linuxcontainers.org.",
                    minFreeMb = t?.minFreeMb ?: 500, minRamMb = t?.minRamMb ?: 512, color = t?.color ?: 0xFF607D8B,
                    website = t?.website.orEmpty(), source = t?.source.orEmpty(), license = t?.license.orEmpty(),
                    rootfs = abis.distinct().associateWith { Rootfs("${Installer.LXC}$lxc", "") },
                    group = t?.group ?: name, lxc = lxc, discovered = true,
                )
            }
    }

    private val ARCH = mapOf("arm64" to "arm64-v8a", "amd64" to "x86_64")
    private val SKIP = setOf("openwrt") // router firmware: no desktop and no package recipes for it
    private val SKIP_VARIANTS = setOf("cloud", "desktop", "tinycloud")
    fun apps(ctx: Context) = appsCache ?: parseApps(asset(ctx, "apps.json")).also { appsCache = it }

    /** Systems the user imported from their own files. */
    fun customs(ctx: Context): List<Distro> = Proot.distrosDir(ctx).listFiles().orEmpty()
        .mapNotNull { dir -> File(dir, "meta.json").takeIf { it.exists() }?.let { readMeta(dir.name, it) } }

    fun find(ctx: Context, id: String): Distro? = distros(ctx).firstOrNull { it.id == id } ?: customs(ctx).firstOrNull { it.id == id }

    fun installed(ctx: Context): List<Distro> = (distros(ctx) + customs(ctx)).filter { Installer.isInstalled(ctx, it.id) }

    /** Brand logo drawable generated by scripts/fetch_logos.py, or 0 if there is none. */
    @android.annotation.SuppressLint("DiscouragedApi") // ids come from catalog data, not code
    fun logo(ctx: Context, id: String): Int {
        if (id.isBlank()) return 0
        fun find(n: String) = ctx.resources.getIdentifier("logo_" + n.replace('-', '_').replace('.', '_'), "drawable", ctx.packageName)
        return find(id).takeIf { it != 0 } ?: find(id.substringBefore('-'))
    }

    private fun asset(ctx: Context, name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }

    fun writeMeta(dir: File, d: Distro) = File(dir, "meta.json").writeText(
        JSONObject().put("name", d.name).put("version", d.version).put("family", d.family)
            .put("description", d.description).put("color", "%06X".format(d.color and 0xFFFFFF)).toString(2),
    )

    private fun readMeta(id: String, f: File): Distro? = runCatching {
        val o = JSONObject(f.readText())
        Distro(
            id = id, name = o.getString("name"), version = o.optString("version"), family = o.optString("family", "unknown"),
            description = o.optString("description"), minFreeMb = 0, minRamMb = 0,
            color = 0xFF000000 or o.optString("color", "607D8B").toLong(16), website = "", rootfs = emptyMap(), custom = true,
        )
    }.getOrNull()

    fun parseDistros(json: String): List<Distro> = JSONArray(json).objects().map { o ->
        // Pinned entries carry a URL and checksum per ABI; "lxc" entries name an image that is looked up at install time.
        val fs = o.optJSONObject("rootfs")
        val lxc = o.optString("lxc")
        val abis = o.optJSONArray("abis")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        Distro(
            id = o.getString("id"),
            name = o.getString("name"),
            version = o.getString("version"),
            family = o.getString("family"),
            description = o.getString("description"),
            minFreeMb = o.getLong("minFreeMb"),
            minRamMb = o.getLong("minRamMb"),
            color = 0xFF000000 or o.getString("color").removePrefix("#").toLong(16),
            website = o.getString("website"),
            rootfs = fs?.keys()?.asSequence()?.associateWith { abi ->
                fs.getJSONObject(abi).let { Rootfs(it.getString("url"), it.getString("sha256").lowercase()) }
            }?.takeIf { it.isNotEmpty() } ?: abis.associateWith { Rootfs("${Installer.LXC}$lxc", "") },
            source = o.optString("source"),
            license = o.optString("license"),
            group = o.optString("group").ifBlank { o.getString("name") },
            lxc = lxc,
        )
    }

    fun parseApps(json: String): List<LinuxApp> = JSONArray(json).objects().map { o ->
        val inst = o.getJSONObject("install")
        LinuxApp(
            id = o.getString("id"),
            name = o.getString("name"),
            category = o.getString("category"),
            description = o.getString("description"),
            website = o.getString("website"),
            install = inst.keys().asSequence().associateWith { inst.getString(it) },
            source = o.optString("source"),
            license = o.optString("license"),
            sizeMb = o.optInt("sizeMb"),
            minRamMb = o.optInt("minRamMb"),
            weight = o.optString("weight", "light"),
            runs = o.optString("runs", "terminal"),
            notes = o.optString("notes"),
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
}

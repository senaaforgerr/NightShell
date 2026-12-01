package dev.nightshell.terminal.files

import android.content.res.AssetManager
import org.json.JSONObject
import java.io.File

enum class IconKind { FOLDER, FILE, IMAGE, CODE, ARCHIVE, AUDIO, VIDEO, PDF, APK, FONT, TEXT, GENERIC }

data class ResolvedIcon(val asset: String?, val kind: IconKind, val label: String? = null)

/**
 * Resolves file icons from the Material Icon Theme manifest that ships in assets.
 * Exact file names win over extensions, and project manifests win over folder names,
 * so a folder with Cargo.toml reads as a Rust project instead of a plain folder.
 */
class IntelligentFileIconResolver(private val assets: AssetManager) {

    private class Index(
        val fileNames: Map<String, String>,
        val fileExtensions: Map<String, String>,
        val folderNames: Map<String, String>,
        val definitions: Map<String, String>
    )

    private val index: Index by lazy { loadIndex() }

    fun warmUp() {
        index
    }

    fun resolve(item: FileItem, project: ProjectInfo? = null): ResolvedIcon {
        if (item.isDirectory) {
            if (project?.icon != null) {
                val asset = assetFor(project.icon)
                if (asset != null) return ResolvedIcon(asset, IconKind.FOLDER, project.framework)
            }
            val folder = lookup(index.folderNames, item.name)
                ?: lookup(index.folderNames, item.name.lowercase())
            val asset = folder?.let { assetFor(it) }
            return ResolvedIcon(asset ?: assetFor("folder"), IconKind.FOLDER, project?.framework)
        }

        lookup(index.fileNames, item.name)?.let { key ->
            assetFor(key)?.let { return ResolvedIcon(it, kindOf(item.name)) }
        }
        lookup(index.fileNames, item.name.lowercase())?.let { key ->
            assetFor(key)?.let { return ResolvedIcon(it, kindOf(item.name)) }
        }
        for (dot in item.name.indices) {
            if (item.name[dot] != '.' || dot == item.name.lastIndex) continue
            val suffix = item.name.substring(dot + 1).lowercase()
            index.fileExtensions[suffix]?.let { key ->
                assetFor(key)?.let { return ResolvedIcon(it, kindOf(item.name)) }
            }
        }
        return ResolvedIcon(null, kindOf(item.name))
    }

    fun resolveDirectory(file: File): ResolvedIcon {
        val item = FileItem(
            path = VPath(StorageRoot.APP),
            file = file,
            name = file.name,
            isDirectory = true,
            isSymlink = false,
            size = 0,
            lastModified = file.lastModified(),
            readable = true,
            writable = true
        )
        return resolve(item, ProjectDetector.detect(file))
    }

    private fun kindOf(name: String): IconKind = when (FileTypes.extensionOf(name)) {
        in FileTypes.imageExtensions -> IconKind.IMAGE
        in FileTypes.audioExtensions -> IconKind.AUDIO
        in FileTypes.videoExtensions -> IconKind.VIDEO
        in FileTypes.archiveExtensions -> IconKind.ARCHIVE
        in FileTypes.fontExtensions -> IconKind.FONT
        "pdf" -> IconKind.PDF
        "apk", "aab" -> IconKind.APK
        in FileTypes.textExtensions -> IconKind.CODE
        else -> IconKind.FILE
    }

    private fun lookup(map: Map<String, String>, key: String): String? =
        map[key] ?: map[key.lowercase()]

    private fun assetFor(key: String?): String? {
        if (key.isNullOrBlank()) return null
        val path = index.definitions[key] ?: return null
        return "fileicons/$path"
    }

    private fun loadIndex(): Index {
        val json = runCatching {
            assets.open("fileicons/material-icons.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return Index(emptyMap(), emptyMap(), emptyMap(), emptyMap())
        val root = JSONObject(json)
        val definitions = mutableMapOf<String, String>()
        root.optJSONObject("iconDefinitions")?.let { object_ ->
            val keys = object_.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val path = object_.optJSONObject(key)?.optString("iconPath").orEmpty()
                if (path.isNotEmpty()) definitions[key] = path.substringAfterLast('/')
            }
        }
        return Index(
            fileNames = toStringMap(root.optJSONObject("fileNames")),
            fileExtensions = toStringMap(root.optJSONObject("fileExtensions")),
            folderNames = toStringMap(root.optJSONObject("folderNames")),
            definitions = definitions
        )
    }

    private fun toStringMap(json: JSONObject?): Map<String, String> {
        if (json == null) return emptyMap()
        val result = HashMap<String, String>(json.length())
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = json.optString(key)
        }
        return result
    }
}

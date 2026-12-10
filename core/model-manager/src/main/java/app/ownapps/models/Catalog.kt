package app.ownapps.models

import org.json.JSONObject

/** One file of a model. [size] and [sha256] are filled by tools/catalog_entry.py. */
data class ModelFile(
    val name: String,
    val url: String,
    /** Bytes; 0 = unknown (asked from the server). */
    val size: Long = 0,
    /** Lower-case hex; null = not checked. */
    val sha256: String? = null,
    /** Not needed to use the model (fetched quietly later if missing). */
    val optional: Boolean = false,
    /**
     * For a .tar.bz2 / .tar.gz / .tar: path inside the archive -> file name in the model folder.
     * The archive is checked (size, sha256), these members are written out, then it is deleted.
     */
    val extract: Map<String, String>? = null,
) {
    val isArchive: Boolean get() = extract != null
    /** The names this entry puts in the model folder. */
    val outputs: Collection<String> get() = extract?.values ?: listOf(name)
}

/**
 * A model as offered by an app. The catalog is built into the app (no server of ours):
 * a new model or version is a new catalog entry and a new app release (PLAN.md Ф8).
 */
data class ModelEntry(
    val id: String,
    val version: String,
    /** "llm", "tts", "asr", "audio", ... */
    val kind: String,
    val label: String,
    val description: String = "",
    val license: String = "",
    val licenseUrl: String? = null,
    /** Below this the model will not run. 0 = no limit. */
    val minRamMb: Int = 0,
    /** Below this it runs, but slowly or with other apps closed. 0 = same as [minRamMb]. */
    val recRamMb: Int = 0,
    val files: List<ModelFile>,
) {
    val required: List<ModelFile> get() = files.filter { !it.optional }
    val totalBytes: Long get() = files.sumOf { it.size }
}

object Catalog {
    const val SCHEMA = 1

    fun parse(json: String): List<ModelEntry> {
        val root = JSONObject(json)
        val schema = root.optInt("schema", SCHEMA)
        require(schema <= SCHEMA) { "Catalog schema $schema is newer than this app understands ($SCHEMA)" }
        val arr = root.getJSONArray("models")
        val list = (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            val fa = m.getJSONArray("files")
            val files = (0 until fa.length()).map { j ->
                val f = fa.getJSONObject(j)
                ModelFile(
                    name = f.getString("name").also(::checkName),
                    url = f.getString("url"),
                    size = f.optLong("size", 0),
                    sha256 = f.optString("sha256", "").lowercase().ifBlank { null },
                    optional = f.optBoolean("optional", false),
                    extract = f.optJSONObject("extract")?.let { x ->
                        x.keys().asSequence().associateWith { k -> x.getString(k).also(::checkName) }
                            .also { require(it.isNotEmpty()) { "Archive ${f.getString("name")} extracts nothing" } }
                    },
                )
            }
            require(files.isNotEmpty()) { "Model ${m.optString("id")} has no files" }
            val names = files.map { it.name } + files.filter { it.isArchive }.flatMap { it.outputs }
            require(names.toSet().size == names.size) { "Model ${m.optString("id")} repeats a file name" }
            ModelEntry(
                id = m.getString("id").also { require(Regex("[A-Za-z0-9._-]+").matches(it)) { "Bad model id '$it'" } },
                version = m.optString("version", "1"),
                kind = m.optString("kind", ""),
                label = m.optString("label", m.getString("id")),
                description = m.optString("description", ""),
                license = m.optString("license", ""),
                licenseUrl = m.optString("licenseUrl", "").ifBlank { null },
                minRamMb = m.optInt("minRamMb", 0),
                recRamMb = m.optInt("recRamMb", 0),
                files = files,
            )
        }
        require(list.map { it.id }.toSet().size == list.size) { "Catalog repeats a model id" }
        return list
    }

    private fun checkName(it: String) =
        require(it.isNotBlank() && !it.contains('/') && !it.contains('\\') && it != "." && it != ".." && !it.startsWith(".")) {
            "Bad file name '$it'"
        }
}

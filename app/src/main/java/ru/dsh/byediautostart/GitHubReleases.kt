package ru.dsh.byediautostart

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Последний релиз GitHub и скачивание APK — общее для обновлений приложения и ByeByeDPI. */
object GitHubReleases {

    private const val USER_AGENT = "ByeDpiAutostart"

    /** Как ещё авторы называют процессор в имени файла. */
    private val ABI_ALIASES = mapOf(
        "arm64-v8a" to listOf("arm64"),
        "armeabi-v7a" to listOf("armv7", "arm7"),
        "x86_64" to listOf("amd64"),
    )

    /** [apks] — имя файла → ссылка на скачивание, в порядке релиза. */
    class Release(
        val version: String,
        val apks: List<Pair<String, String>>,
        val digests: Map<String, String> = emptyMap(),
        val notes: String = "",
    ) {

        /** Сборка ByeByeDPI: universal, затем arm64-v8a, затем любая. */
        fun preferredApk(): String =
            (apks.firstOrNull { it.first.contains("universal", ignoreCase = true) }
                ?: apks.firstOrNull { it.first.contains("arm64-v8a", ignoreCase = true) }
                ?: apks.firstOrNull())?.second
                ?: throw IOException("В релизе нет APK")

        fun apkNamed(name: String): String =
            apks.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
                ?: throw IOException("В релизе нет APK")

        /** Имя APK под процессор телефона; без пометки процессора — первый в релизе. */
        fun apkNameFor(abi: String): String {
            // Сборка для F-Droid — отдельное приложение с другим именем пакета.
            val names = apks.map { it.first }.filterNot { it.contains("fdroid", ignoreCase = true) }
            return (listOf(abi) + ABI_ALIASES[abi].orEmpty() + "universal")
                .firstNotNullOfOrNull { key -> names.firstOrNull { it.contains(key, ignoreCase = true) } }
                ?: names.firstOrNull()
                ?: throw IOException("В релизе нет APK")
        }

        fun digestFor(name: String): String? =
            digests.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    fun latest(repo: String): Release {
        val connection = open("https://api.github.com/repos/$repo/releases/latest", 10_000, 15_000)
            .apply { setRequestProperty("Accept", "application/vnd.github+json") }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub ответил ${connection.responseCode}")
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val version = VersionComparator.normalize(json.optString("tag_name"))
            val assets = json.getJSONArray("assets")
            val allAssets = (0 until assets.length()).map { assets.getJSONObject(it) }
            val apks = allAssets
                .map { it.getString("name") to it.getString("browser_download_url") }
                .filter { it.first.endsWith(".apk", ignoreCase = true) }
            val digests = allAssets.associate { asset ->
                asset.optString("name") to asset.optString("digest")
            }.filterValues { it.isNotBlank() }
            return Release(version, apks, digests, plainNotes(json.optString("body")))
        } finally {
            connection.disconnect()
        }
    }

    /** Описание релиза без разметки Markdown — для обычного окна. */
    fun plainNotes(markdown: String): String = markdown.replace("\uFEFF", "").lines()
        .joinToString("\n") { line ->
            line.trim().replace(Regex("^#+\\s*"), "").replace(Regex("^[-*]\\s+"), "• ")
                .replace("**", "").replace("`", "")
        }
        .replace(Regex("\n{3,}"), "\n\n").trim().take(1500)

    /** Качает во временный файл и переименовывает только целиком скачанный APK. */
    fun download(url: String, target: File, onProgress: (Int) -> Unit) {
        val dir = target.parentFile ?: throw IOException("Нет папки для загрузки")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Не удалось создать папку")
        val temp = File(target.absolutePath + ".part")
        temp.delete()
        val connection = open(url, 15_000, 30_000).apply { instanceFollowRedirects = true }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("Скачивание: HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val percent = (written * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (temp.length() < 100_000L) throw IOException("Файл слишком мал")
            target.delete()
            if (!temp.renameTo(target)) throw IOException("Не удалось сохранить APK")
        } finally {
            connection.disconnect()
            temp.delete()
        }
    }

    private fun open(url: String, connectMs: Int, readMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            setRequestProperty("User-Agent", USER_AGENT)
        }
}

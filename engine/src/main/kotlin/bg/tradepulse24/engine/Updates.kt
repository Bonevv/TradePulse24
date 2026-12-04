package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** Последната версия в GitHub Releases. code е номерът на компилирането (тагът v1.0.N → N). */
@Serializable
data class UpdateInfo(val code: Int, val name: String, val notes: String = "", val apiUrl: String = "", val downloadUrl: String = "", val size: Long = 0)

@Serializable
data class UpdateState(val checked: Long = 0, val latest: UpdateInfo? = null, val error: String? = null, val notified: Int = 0)

/** Обновления директно от GitHub: приложението проверява Releases и само сваля новото APK. */
object Updates {
    private val REPO = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    fun valid(repo: String) = REPO.matches(repo.trim())

    fun code(tag: String): Int? = Regex("(\\d+)\\s*$").find(tag.trim())?.groupValues?.get(1)?.toIntOrNull()

    fun headers(token: String): Map<String, String> = buildMap {
        put("Accept", "application/vnd.github+json")
        put("X-GitHub-Api-Version", "2022-11-28")
        if (token.isNotBlank()) put("Authorization", "Bearer " + token.trim())
    }

    fun check(http: Http, repo: String, token: String): UpdateInfo {
        if (!valid(repo)) throw IllegalStateException("Не е зададено хранилище (собственик/име).")
        val response = http.get("https://api.github.com/repos/${repo.trim()}/releases/latest", headers(token), 20_000)
        when (response.code) {
            200 -> return parse(response.body)
            401 -> throw IllegalStateException("GitHub отказа токена. Провери го в Настройки → Обновления.")
            403 -> throw IllegalStateException("GitHub временно ограничи проверките (403). Опитай по-късно.")
            404 -> throw IllegalStateException(if (token.isBlank()) "Няма издание или хранилището е частно — добави GitHub токен в Настройки → Обновления." else "Няма издание в $repo или токенът няма достъп до него.")
            else -> throw IllegalStateException("GitHub отговори ${response.code}: ${shortDetail(response.body, 120)}")
        }
    }

    fun parse(body: String): UpdateInfo {
        val o = JSON.parseToJsonElement(body).jsonObject
        fun s(obj: JsonObject, k: String) = (obj[k] as? JsonPrimitive)?.contentOrNull ?: ""
        val tag = s(o, "tag_name")
        val asset = (o["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.firstOrNull { s(it, "name").endsWith(".apk", true) }
            ?: throw IllegalStateException("Последното издание ($tag) няма APK файл.")
        return UpdateInfo(code(tag) ?: 0, s(o, "name").ifBlank { tag }, s(o, "body").take(800), s(asset, "url"), s(asset, "browser_download_url"),
            (asset["size"] as? JsonPrimitive)?.longOrNull ?: 0)
    }
}

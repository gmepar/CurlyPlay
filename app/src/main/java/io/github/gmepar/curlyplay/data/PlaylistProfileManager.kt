package io.github.gmepar.curlyplay.data

import io.github.gmepar.curlyplay.remote.WebRemoteServer
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Manages extra M3U URL and Xtream Codes API playlist profiles alongside the
 * built-in primary CurlyPlay list (never mutating channels.json).
 * Xtream credentials are stored locally in SharedPreferences and NEVER exported
 * in plain-text JSON backups or returned unmasked in HTTP responses.
 */
class PlaylistProfileManager(
    private val preferencesManager: PreferencesManager
) {

    data class PlaylistProfile(
        val id: String,
        val name: String,
        val type: String,
        val url: String,
        val username: String = "",
        val password: String = "",
        val enabled: Boolean = true
    )

    fun getProfiles(): List<PlaylistProfile> {
        val raw = preferencesManager.getPlaylistProfilesJson() ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<PlaylistProfile>(arr.length().coerceAtMost(MAX_PROFILES))
            var needsEncryptionMigration = false
            for (i in 0 until arr.length().coerceAtMost(MAX_PROFILES)) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                val type = obj.optString("type", TYPE_M3U).trim().lowercase(Locale.ROOT)
                val url = obj.optString("url", "").trim()
                if (id.isEmpty() || name.isEmpty() || url.isEmpty()) continue
                if (type != TYPE_M3U && type != TYPE_XTREAM) continue
                val storedPass = obj.optString("password", "").trim()
                val decodedPass = if (type == TYPE_XTREAM && storedPass.isNotEmpty()) {
                    if (!SecureCredentialStore.isProtected(storedPass)) {
                        needsEncryptionMigration = true
                    }
                    SecureCredentialStore.decrypt(storedPass)
                } else {
                    ""
                }
                result.add(
                    PlaylistProfile(
                        id = id,
                        name = name,
                        type = type,
                        url = url,
                        username = obj.optString("username", "").trim(),
                        password = decodedPass,
                        enabled = obj.optBoolean("enabled", true)
                    )
                )
            }
            if (needsEncryptionMigration) {
                saveProfiles(result)
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getActiveProfileId(): String = preferencesManager.getActivePlaylistProfileId()

    fun setActiveProfileId(profileId: String) {
        val clean = profileId.trim()
        if (clean == ACTIVE_ALL || clean == ACTIVE_PRIMARY) {
            preferencesManager.setActivePlaylistProfileId(clean)
            return
        }
        val exists = getProfiles().any { it.id == clean }
        preferencesManager.setActivePlaylistProfileId(if (exists) clean else ACTIVE_ALL)
    }

    fun addM3uProfile(name: String, url: String): PlaylistProfile? {
        val cleanUrl = url.trim()
        if (!WebRemoteServer.isSafeExternalStreamUrl(cleanUrl)) return null
        val cleanName = WebRemoteServer.sanitizeText(name, 50).ifEmpty { "M3U სია" }
        val existing = getProfiles().toMutableList()
        if (existing.size >= MAX_PROFILES) return null
        if (existing.any { it.type == TYPE_M3U && it.url == cleanUrl }) return null

        val profile = PlaylistProfile(
            id = "m3u_${System.currentTimeMillis()}",
            name = cleanName,
            type = TYPE_M3U,
            url = cleanUrl,
            enabled = true
        )
        existing.add(profile)
        saveProfiles(existing)
        return profile
    }

    fun addXtreamProfile(
        name: String,
        serverUrl: String,
        username: String,
        password: String
    ): PlaylistProfile? {
        val cleanUrl = serverUrl.trim().trimEnd('/')
        val cleanUser = username.trim()
        val cleanPass = password.trim()
        if (!WebRemoteServer.isSafeExternalStreamUrl(cleanUrl)) return null
        if (cleanUser.isEmpty() || cleanPass.isEmpty()) return null
        if (cleanUser.length > 120 || cleanPass.length > 120) return null
        val cleanName = WebRemoteServer.sanitizeText(name, 50).ifEmpty { "Xtream IPTV" }

        val existing = getProfiles().toMutableList()
        if (existing.size >= MAX_PROFILES) return null

        val profile = PlaylistProfile(
            id = "xtream_${System.currentTimeMillis()}",
            name = cleanName,
            type = TYPE_XTREAM,
            url = cleanUrl,
            username = cleanUser,
            password = cleanPass,
            enabled = true
        )
        existing.add(profile)
        saveProfiles(existing)
        return profile
    }

    fun toggleProfileEnabled(id: String): Boolean {
        val list = getProfiles().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return false
        list[idx] = list[idx].copy(enabled = !list[idx].enabled)
        saveProfiles(list)
        return true
    }

    fun deleteProfile(id: String): Boolean {
        val list = getProfiles().toMutableList()
        val removed = list.removeAll { it.id == id }
        if (!removed) return false
        saveProfiles(list)
        if (getActiveProfileId() == id) {
            setActiveProfileId(ACTIVE_ALL)
        }
        return true
    }

    fun toSafeJsonObject(): JSONObject {
        val arr = JSONArray()
        for (p in getProfiles()) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("type", p.type)
                    .put("url", p.url)
                    .put("username", if (p.type == TYPE_XTREAM) p.username else "")
                    .put("hasPassword", p.type == TYPE_XTREAM && p.password.isNotEmpty())
                    .put("enabled", p.enabled)
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("activeProfileId", getActiveProfileId())
            .put("profiles", arr)
    }

    private fun saveProfiles(list: List<PlaylistProfile>) {
        val arr = JSONArray()
        for (p in list.take(MAX_PROFILES)) {
            val obj = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("type", p.type)
                .put("url", p.url)
                .put("enabled", p.enabled)
            if (p.type == TYPE_XTREAM) {
                obj.put("username", p.username)
                obj.put("password", SecureCredentialStore.encrypt(p.password))
            }
            arr.put(obj)
        }
        preferencesManager.setPlaylistProfilesJson(arr.toString())
    }

    companion object {
        const val TYPE_M3U = "m3u"
        const val TYPE_XTREAM = "xtream"
        const val ACTIVE_ALL = ""
        const val ACTIVE_PRIMARY = "primary"
        const val MAX_PROFILES = 15
    }
}

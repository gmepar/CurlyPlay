package io.github.gmepar.curlyplay

/**
 * Centralized runtime application metadata and HTTP User-Agent constants derived from
 * [BuildConfig] so future releases only bump `app/build.gradle.kts` and `version.json`.
 */
object AppConfig {

    val VERSION_NAME: String
        get() = BuildConfig.VERSION_NAME

    val VERSION_CODE: Int
        get() = BuildConfig.VERSION_CODE

    /** User-Agent used for CurlyPlay's GitHub, Pages, CDN, EPG, and logo infrastructure requests. */
    val GITHUB_USER_AGENT: String = "CurlyPlay/${BuildConfig.VERSION_NAME} (Android TV)"

    /** User-Agent used for Xtream Codes API requests. */
    val XTREAM_USER_AGENT: String = "CurlyPlay/${BuildConfig.VERSION_NAME} (Android TV)"

    /**
     * Standard Android TV Chrome User-Agent used for third-party IPTV HLS/MPEG-TS streams
     * so regional broadcasters and CDNs do not reject or throttle custom app User-Agents.
     */
    const val IPTV_STREAM_USER_AGENT: String =
        "Mozilla/5.0 (Linux; Android 9; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
}

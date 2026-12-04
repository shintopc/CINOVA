package eu.kanade.tachiyomi

/** Yumeiro's answer to extensions that ask which app version hosts them. */
object AppInfo {
    fun getVersionCode(): Int = com.shintopc.cinova.BuildConfig.VERSION_CODE
    fun getVersionName(): String = com.shintopc.cinova.BuildConfig.VERSION_NAME
}

package com.shintopc.cinova.desktop.security

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import java.util.Base64

/**
 * OS-backed secret encryption for Windows credentials (SMB passwords, Jellyfin/Emby/Plex tokens,
 * WebDAV passwords) using Windows DPAPI via JNA `Crypt32Util`.
 */
object WindowsDpapiSecretBox {
    private const val DPAPI_PREFIX = "dpapi:"
    private const val PLAIN_PREFIX = "plain:"

    val isDpapiAvailable: Boolean
        get() = Platform.isWindows()

    fun protect(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return if (isDpapiAvailable) {
            val encrypted = Crypt32Util.cryptProtectData(plaintext.toByteArray(Charsets.UTF_8))
            DPAPI_PREFIX + Base64.getEncoder().encodeToString(encrypted)
        } else {
            PLAIN_PREFIX + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))
        }
    }

    fun unprotect(stored: String): String? {
        if (stored.isEmpty()) return ""
        return runCatching {
            when {
                stored.startsWith(DPAPI_PREFIX) && isDpapiAvailable -> {
                    val bytes = Base64.getDecoder().decode(stored.removePrefix(DPAPI_PREFIX))
                    String(Crypt32Util.cryptUnprotectData(bytes), Charsets.UTF_8)
                }
                stored.startsWith(PLAIN_PREFIX) -> {
                    String(Base64.getDecoder().decode(stored.removePrefix(PLAIN_PREFIX)), Charsets.UTF_8)
                }
                stored.startsWith(DPAPI_PREFIX) -> null
                else -> stored // Legacy plaintext migration compatibility
            }
        }.getOrNull()
    }
}

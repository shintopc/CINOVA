package com.shintopc.cinova.desktop.security

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowsDpapiSecretBoxTest {

    @Test
    fun `round trips secrets and handles legacy plaintext`() {
        val protected = WindowsDpapiSecretBox.protect("super-secret-password")
        assertEquals("super-secret-password", WindowsDpapiSecretBox.unprotect(protected))
        assertEquals("legacy-plain", WindowsDpapiSecretBox.unprotect("legacy-plain"))
        assertEquals("", WindowsDpapiSecretBox.protect(""))
        assertEquals("", WindowsDpapiSecretBox.unprotect(""))
    }
}

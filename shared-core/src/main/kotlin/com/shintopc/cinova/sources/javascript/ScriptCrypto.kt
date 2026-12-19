package com.shintopc.cinova.sources.javascript

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM host half of the `crypto-js` shim in `provider_runtime.js` (hex in, hex out).
 */
object ScriptCrypto {
    const val MAX_BYTES = 4 * 1024 * 1024

    fun hash(alg: String, dataHex: String): String {
        val name = when (alg.uppercase()) {
            "MD5" -> "MD5"; "SHA1" -> "SHA-1"; "SHA224" -> "SHA-224"; "SHA256" -> "SHA-256"
            "SHA384" -> "SHA-384"; "SHA512" -> "SHA-512"
            else -> error("Unsupported hash $alg")
        }
        return hex(MessageDigest.getInstance(name).digest(unhex(dataHex)))
    }

    fun hmac(alg: String, keyHex: String, dataHex: String): String {
        val name = when (alg.uppercase()) {
            "MD5" -> "HmacMD5"; "SHA1" -> "HmacSHA1"; "SHA224" -> "HmacSHA224"; "SHA256" -> "HmacSHA256"
            "SHA384" -> "HmacSHA384"; "SHA512" -> "HmacSHA512"
            else -> error("Unsupported HMAC $alg")
        }
        val key = unhex(keyHex)
        val mac = Mac.getInstance(name)
        mac.init(if (key.isEmpty()) EmptyKey(name) else SecretKeySpec(key, name))
        return hex(mac.doFinal(unhex(dataHex)))
    }

    private class EmptyKey(private val alg: String) : javax.crypto.SecretKey {
        override fun getAlgorithm() = alg
        override fun getFormat() = "RAW"
        override fun getEncoded() = ByteArray(0)
    }

    fun cipher(
        encrypt: Boolean,
        cipher: String,
        mode: String,
        padding: String,
        keyHex: String,
        ivHex: String,
        dataHex: String,
    ): String {
        val data = unhex(dataHex)
        var key = unhex(keyHex)
        val alg = when (cipher.uppercase()) {
            "AES" -> {
                require(key.size == 16 || key.size == 24 || key.size == 32) { "Bad AES key size" }
                "AES"
            }
            "DES-EDE", "TRIPLEDES" -> {
                if (key.size == 16) key = key + key.copyOfRange(0, 8)
                require(key.size == 24) { "Bad TripleDES key size" }
                "DESede"
            }
            else -> error("Unsupported cipher $cipher")
        }
        val m = when (mode.uppercase()) { "CBC" -> "CBC"; "ECB" -> "ECB"; else -> error("Unsupported mode $mode") }
        val p = when (padding.uppercase()) { "PKCS7", "PKCS5" -> "PKCS5Padding"; "NOPADDING" -> "NoPadding"; else -> error("Unsupported padding $padding") }
        val c = Cipher.getInstance("$alg/$m/$p")
        val spec = SecretKeySpec(key, alg)
        if (m == "CBC") c.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, spec, IvParameterSpec(unhex(ivHex)))
        else c.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, spec)
        return hex(c.doFinal(data))
    }

    fun evpKdf(passwordHex: String, saltHex: String, keyBytes: Int, ivBytes: Int): String {
        require(keyBytes in 1..128 && ivBytes in 0..64) { "Bad KDF size" }
        val pass = unhex(passwordHex)
        val salt = unhex(saltHex)
        val needed = keyBytes + ivBytes
        val out = ByteArray(needed)
        var written = 0
        var block: ByteArray? = null
        val md = MessageDigest.getInstance("MD5")
        while (written < needed) {
            md.reset()
            if (block != null) md.update(block)
            md.update(pass)
            md.update(salt)
            block = md.digest()
            val take = minOf(block.size, needed - written)
            System.arraycopy(block, 0, out, written, take)
            written += take
        }
        return hex(out)
    }

    internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    internal fun unhex(s: String): ByteArray {
        val clean = s.trim()
        require(clean.length % 2 == 0 && clean.length / 2 <= MAX_BYTES) { "Invalid hex length" }
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}

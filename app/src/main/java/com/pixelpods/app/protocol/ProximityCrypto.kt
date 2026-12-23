package com.pixelpods.app.protocol

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin cryptographic helpers for Apple AirPods BLE Proximity Pairing:
 * - Bluetooth Core Spec Vol 3 Part H Section 2.2.2 `ah(IRK, prand)` Resolvable Private Address
 *   (RPA) verification using AES-128-ECB.
 * - Apple Continuity encrypted-tail decryption (last 16 bytes of a 27-byte `0x07 0x19` payload)
 *   using AES-128-ECB with the AirPods `ENC_KEY` (`MagicAccEncKey`).
 *
 * Byte-order note:
 * - Apple AAP opcode `0x31` (type `0x01`), macOS Keychain `MagicAccIRK`, and Bluetooth SMP
 *   transmit the 16-byte IRK in little-endian order (`irk[0]` = LSB, `irk[15]` = MSB), matching
 *   LibrePods `BluetoothCryptography.verifyRPA` and CAPod `RPAChecker`. FIPS-197 AES-128 expects
 *   key bytes MSB-first, so [verifyRpa] reverses the wire-order IRK by default
 *   (`irkIsLittleEndian = true`). Pass `irkIsLittleEndian = false` when using a big-endian IRK
 *   written in Bluetooth Core Spec MSB-first notation.
 * - Apple AAP opcode `0x31` (type `0x04`, `ENC_KEY` / `MagicAccEncKey`) is used directly without
 *   byte reversal for AES-128-ECB decryption of the trailing 16-byte Continuity block.
 */
object ProximityCrypto {
    const val KEY_LENGTH_BYTES = 16
    private const val MIN_CONTINUITY_LENGTH_BYTES = 27
    private const val ADDRESS_OCTETS = 6
    private const val RPA_TYPE_MASK = 0xC0
    private const val RPA_TYPE_BITS = 0x40
    private const val AES_ALGORITHM = "AES"
    private const val AES_ECB_NO_PADDING = "AES/ECB/NoPadding"

    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()

    /**
     * Verifies whether [macAddress] (colon-separated MSB-first `"B0:B1:B2:B3:B4:B5"`) is a valid
     * Bluetooth Resolvable Private Address (RPA) matching [irk].
     *
     * Per Bluetooth Core Spec Vol 6 Part B Section 1.3.2 & Vol 3 Part H Section 2.2.2:
     * - Top two bits of `b0` MUST equal `0b01` (`(b0 and 0xC0) == 0x40`).
     * - `prand` = `[b0, b1, b2]` (MSB-first 24 bits).
     * - `hash`  = `[b3, b4, b5]` (MSB-first 24 bits).
     * - `ah(k, prand) = e(k, 13 zero bytes || prand) mod 2^24` (trailing 3 bytes of ciphertext).
     *
     * @param irkIsLittleEndian `true` (default) for wire-order IRK from AAP `0x31` / `MagicAccIRK`
     *   / Bluetooth SMP; `false` for MSB-first big-endian IRK (e.g., Bluetooth Core Spec notation).
     */
    fun verifyRpa(
        macAddress: String,
        irk: ByteArray,
        irkIsLittleEndian: Boolean = true,
    ): Boolean {
        if (irk.size != KEY_LENGTH_BYTES) return false
        val octets = parseMacOctets(macAddress) ?: return false
        if ((octets[0].toInt() and RPA_TYPE_MASK) != RPA_TYPE_BITS) return false

        val prand = octets.copyOfRange(0, 3)
        val expectedHash = computeAh(irk, prand, irkIsLittleEndian) ?: return false
        return octets[3] == expectedHash[0] &&
            octets[4] == expectedHash[1] &&
            octets[5] == expectedHash[2]
    }

    /**
     * Computes Bluetooth Core Spec Vol 3 Part H Section 2.2.2 `ah(k, r)` returning the 3-byte
     * big-endian hash (`[h0, h1, h2]`), or `null` if inputs have invalid lengths or crypto fails.
     */
    @Suppress("GetInstance")
    fun computeAh(
        irk: ByteArray,
        prandBe: ByteArray,
        irkIsLittleEndian: Boolean = true,
    ): ByteArray? {
        if (irk.size != KEY_LENGTH_BYTES || prandBe.size != 3) return null
        val aesKey = if (irkIsLittleEndian) irk.reversedArray() else irk
        val plaintext = ByteArray(KEY_LENGTH_BYTES).apply {
            this[13] = prandBe[0]
            this[14] = prandBe[1]
            this[15] = prandBe[2]
        }
        return runCatching {
            val cipher = Cipher.getInstance(AES_ECB_NO_PADDING)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, AES_ALGORITHM))
            val encrypted = cipher.doFinal(plaintext)
            if (encrypted.size != KEY_LENGTH_BYTES) null else encrypted.copyOfRange(13, 16)
        }.getOrNull()
    }

    /**
     * Decrypts the trailing 16-byte AES-128-ECB block of an Apple Continuity Proximity Pairing
     * frame (`data.size >= 27`) using [encKey] (16-byte `ENC_KEY` / `MagicAccEncKey`).
     */
    @Suppress("GetInstance")
    fun decryptContinuityTail(data: ByteArray, encKey: ByteArray): ByteArray? {
        if (data.size < MIN_CONTINUITY_LENGTH_BYTES || encKey.size != KEY_LENGTH_BYTES) return null
        val ciphertext = data.copyOfRange(data.size - KEY_LENGTH_BYTES, data.size)
        return runCatching {
            val cipher = Cipher.getInstance(AES_ECB_NO_PADDING)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, AES_ALGORITHM))
            val decrypted = cipher.doFinal(ciphertext)
            if (decrypted.size == KEY_LENGTH_BYTES) decrypted else null
        }.getOrNull()
    }

    /**
     * Parses a hex string (accepting optional whitespace, `:` or `-` separators) into raw bytes.
     * Returns `null` if the cleaned input is empty, odd-length, or contains non-hex characters.
     */
    fun hexToBytes(hex: String): ByteArray? {
        val cleaned = hex.filterNot { it.isWhitespace() || it == ':' || it == '-' }
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        val out = ByteArray(cleaned.length / 2)
        for (i in out.indices) {
            val hi = cleaned[i * 2].digitToIntOrNull(16) ?: return null
            val lo = cleaned[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    /**
     * Encodes [bytes] as a contiguous uppercase hexadecimal string (e.g. `"0A1BFF"`).
     */
    fun bytesToHex(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(chars)
    }

    private fun parseMacOctets(macAddress: String): ByteArray? {
        val parts = macAddress.trim().split(':')
        if (parts.size != ADDRESS_OCTETS) return null
        val octets = ByteArray(ADDRESS_OCTETS)
        for (i in 0 until ADDRESS_OCTETS) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 2) return null
            val value = part.toIntOrNull(16) ?: return null
            if (value !in 0..0xFF) return null
            octets[i] = value.toByte()
        }
        return octets
    }
}

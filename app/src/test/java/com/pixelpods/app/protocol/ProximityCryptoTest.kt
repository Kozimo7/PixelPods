package com.pixelpods.app.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class ProximityCryptoTest {

    @Test
    fun verifiesBluetoothCoreSpecVol3PartHAppendixD7Vector() {
        // Bluetooth Core Spec v5.3 Vol 3 Part H Section D.7 sample data:
        // IRK (spec MSB-first big-endian) = 0xec0234a357c8ad05341010a60a397d9b
        // IRK (wire LSB-first / AAP 0x31) = 9b7d390aa610103405adc857a33402ec
        // prand (r)                       = 0x708194 (top 2 bits = 0b01 -> RPA)
        // Expected ah(IRK, prand)         = 0x0dfbaa -> RPA MAC = 70:81:94:0D:FB:AA
        val irkBe = ProximityCrypto.hexToBytes("EC0234A357C8AD05341010A60A397D9B")!!
        val irkLe = irkBe.reversedArray()
        val prand = byteArrayOf(0x70, 0x81.toByte(), 0x94.toByte())
        val expectedHash = byteArrayOf(0x0D, 0xFB.toByte(), 0xAA.toByte())

        assertArrayEquals(expectedHash, ProximityCrypto.computeAh(irkLe, prand, irkIsLittleEndian = true))
        assertArrayEquals(expectedHash, ProximityCrypto.computeAh(irkBe, prand, irkIsLittleEndian = false))

        assertTrue(ProximityCrypto.verifyRpa("70:81:94:0D:FB:AA", irkLe))
        assertTrue(ProximityCrypto.verifyRpa("70:81:94:0d:fb:aa", irkLe))
        assertTrue(ProximityCrypto.verifyRpa("70:81:94:0D:FB:AA", irkBe, irkIsLittleEndian = false))

        // Mutated hash or wrong key must fail
        assertFalse(ProximityCrypto.verifyRpa("70:81:94:0D:FB:AB", irkLe))
        assertFalse(ProximityCrypto.verifyRpa("70:81:94:0D:FB:AA", irkBe, irkIsLittleEndian = true))
    }

    @Test
    fun verifiesAppleAirPodsWireOrderIrkVector() {
        // Real Apple AirPods wire-order IRK (AAP 0x31 / MagicAccIRK little-endian order)
        val irkWire = ProximityCrypto.hexToBytes("79-04-65-1E-E2-CC-D9-26-F2-6E-20-EE-3E-CC-DE-79")!!
        val wrongIrk = ProximityCrypto.hexToBytes("79-04-65-1E-E2-CC-D9-26-F2-6E-20-EE-3E-CC-DE-AA")!!

        assertTrue(ProximityCrypto.verifyRpa("5A:16:2B:91:D1:CD", irkWire))
        assertFalse(ProximityCrypto.verifyRpa("5A:16:2B:91:D1:CD", wrongIrk))
        assertFalse(ProximityCrypto.verifyRpa("5B:16:2B:91:D1:CD", irkWire))
    }

    @Test
    fun rejectsNonRpaAddressesAndMalformedInputs() {
        val irkWire = ProximityCrypto.hexToBytes("7904651EE2CCD926F26E20EE3ECCDE79")!!

        // Construct a MAC whose top bits are 0b00 (non-resolvable) even with matching ah() hash
        val nonRpaPrand = byteArrayOf(0x1A, 0x16, 0x2B)
        val matchingHash = ProximityCrypto.computeAh(irkWire, nonRpaPrand)!!
        val nonRpaMac = (nonRpaPrand + matchingHash).joinToString(":") {
            ProximityCrypto.bytesToHex(byteArrayOf(it))
        }
        assertFalse(ProximityCrypto.verifyRpa(nonRpaMac, irkWire))

        // Top bits 0b11 (static random) with matching ah() hash must also be rejected
        val staticPrand = byteArrayOf(0xDA.toByte(), 0x16, 0x2B)
        val staticHash = ProximityCrypto.computeAh(irkWire, staticPrand)!!
        val staticMac = (staticPrand + staticHash).joinToString(":") {
            ProximityCrypto.bytesToHex(byteArrayOf(it))
        }
        assertFalse(ProximityCrypto.verifyRpa(staticMac, irkWire))

        // Malformed addresses and wrong key sizes
        assertFalse(ProximityCrypto.verifyRpa("", irkWire))
        assertFalse(ProximityCrypto.verifyRpa("5A:16:2B:91:D1", irkWire))
        assertFalse(ProximityCrypto.verifyRpa("00:5A:16:2B:91:D1:CD", irkWire))
        assertFalse(ProximityCrypto.verifyRpa("15A:16:2B:91:D1:CD", irkWire))
        assertFalse(ProximityCrypto.verifyRpa("ZZ:16:2B:91:D1:CD", irkWire))
        assertFalse(ProximityCrypto.verifyRpa("5A:16:2B:91:D1:CD", ByteArray(15)))
        assertFalse(ProximityCrypto.verifyRpa("5A:16:2B:91:D1:CD", ByteArray(0)))
        assertNull(ProximityCrypto.computeAh(ByteArray(15), byteArrayOf(0x5A, 0x16, 0x2B)))
        assertNull(ProximityCrypto.computeAh(irkWire, byteArrayOf(0x5A, 0x16)))
    }

    @Test
    fun decryptsContinuityTailWithAes128Ecb() {
        val encKey = ProximityCrypto.hexToBytes("3A-9C-81-57-E6-44-7F-F2-FB-8E-07-63-6C-99-E1-29")!!
        val plaintextTail = byteArrayOf(
            0x01,
            (0x80 or 84).toByte(), // primary 84% charging
            92.toByte(),           // secondary 92% discharging
            67.toByte(),           // case 67% discharging
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
        )
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"))
        val encryptedTail = cipher.doFinal(plaintextTail)

        val frame = ByteArray(27)
        frame[0] = 0x07
        frame[1] = 0x19
        encryptedTail.copyInto(frame, destinationOffset = 11)

        val decrypted = ProximityCrypto.decryptContinuityTail(frame, encKey)
        assertNotNull(decrypted)
        assertArrayEquals(plaintextTail, decrypted)

        // Short frame or wrong key length must return null
        assertNull(ProximityCrypto.decryptContinuityTail(ByteArray(26), encKey))
        assertNull(ProximityCrypto.decryptContinuityTail(frame, ByteArray(15)))
    }

    @Test
    fun hexHelpersRoundTripAndValidate() {
        val raw = byteArrayOf(0x00, 0x0A, 0x7F, 0x80.toByte(), 0xFF.toByte())
        val hex = ProximityCrypto.bytesToHex(raw)
        assertEquals("000A7F80FF", hex)
        assertArrayEquals(raw, ProximityCrypto.hexToBytes(hex))
        assertArrayEquals(raw, ProximityCrypto.hexToBytes("00:0a-7f 80\tff"))
        assertEquals("", ProximityCrypto.bytesToHex(ByteArray(0)))

        assertNull(ProximityCrypto.hexToBytes(""))
        assertNull(ProximityCrypto.hexToBytes("   "))
        assertNull(ProximityCrypto.hexToBytes("ABC"))
        assertNull(ProximityCrypto.hexToBytes("GG"))
    }
}

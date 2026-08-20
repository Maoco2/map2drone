package com.map2drone.m2d.format

/** SHA-256 / SHA-1 in pure Kotlin common code (no platform APIs). */
@OptIn(ExperimentalUnsignedTypes::class)
internal object Hashing {
    private val SHA256_K = uintArrayOf(
        0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
        0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
        0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu, 0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
        0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
        0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu, 0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
        0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
        0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
        0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u, 0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u,
    )

    private val SHA1_H = uintArrayOf(
        0x67452301u, 0xEFCDAB89u, 0x98BADCFEu, 0x10325476u, 0xC3D2E1F0u,
    )

    fun sha256Hex(data: ByteArray): String = sha256(data).toHex()

    fun sha256(message: ByteArray): ByteArray {
        val bitLen = message.size.toLong() * 8L
        var paddedLen = message.size + 1
        while (paddedLen % 64 != 56) paddedLen++
        val padded = ByteArray(paddedLen + 8)
        message.copyInto(padded, 0)
        padded[message.size] = 0x80.toByte()
        var len = bitLen
        var idx = 0
        while (idx < 8) {
            padded[padded.size - 1 - idx] = (len and 0xFFL).toByte()
            len = len ushr 8
            idx++
        }

        var h0 = 0x6a09e667u
        var h1 = 0xbb67ae85u
        var h2 = 0x3c6ef372u
        var h3 = 0xa54ff53au
        var h4 = 0x510e527fu
        var h5 = 0x9b05688cu
        var h6 = 0x1f83d9abu
        var h7 = 0x5be0cd19u

        val w = UIntArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (t in 0 until 16) {
                w[t] = readBeUInt32(padded, offset + t * 4)
            }
            for (t in 16 until 64) {
                val s0 = rotr(w[t - 15], 7u) xor rotr(w[t - 15], 18u) xor (w[t - 15] shr 3)
                val s1 = rotr(w[t - 2], 17u) xor rotr(w[t - 2], 19u) xor (w[t - 2] shr 10)
                w[t] = w[t - 16] + s0 + w[t - 7] + s1
            }
            var a = h0
            var b = h1
            var c = h2
            var d = h3
            var e = h4
            var f = h5
            var g = h6
            var h = h7
            for (t in 0 until 64) {
                val s1 = rotr(e, 6u) xor rotr(e, 11u) xor rotr(e, 25u)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + SHA256_K[t] + w[t]
                val s0 = rotr(a, 2u) xor rotr(a, 13u) xor rotr(a, 22u)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj
                h = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }
            h0 += a
            h1 += b
            h2 += c
            h3 += d
            h4 += e
            h5 += f
            h6 += g
            h7 += h
            offset += 64
        }
        return byteArrayOf(
            (h0 shr 24).toByte(), (h0 shr 16).toByte(), (h0 shr 8).toByte(), h0.toByte(),
            (h1 shr 24).toByte(), (h1 shr 16).toByte(), (h1 shr 8).toByte(), h1.toByte(),
            (h2 shr 24).toByte(), (h2 shr 16).toByte(), (h2 shr 8).toByte(), h2.toByte(),
            (h3 shr 24).toByte(), (h3 shr 16).toByte(), (h3 shr 8).toByte(), h3.toByte(),
            (h4 shr 24).toByte(), (h4 shr 16).toByte(), (h4 shr 8).toByte(), h4.toByte(),
            (h5 shr 24).toByte(), (h5 shr 16).toByte(), (h5 shr 8).toByte(), h5.toByte(),
            (h6 shr 24).toByte(), (h6 shr 16).toByte(), (h6 shr 8).toByte(), h6.toByte(),
            (h7 shr 24).toByte(), (h7 shr 16).toByte(), (h7 shr 8).toByte(), h7.toByte(),
        )
    }

    fun sha1(message: ByteArray): ByteArray {
        val bitLen = message.size.toLong() * 8L
        var paddedLen = message.size + 1
        while (paddedLen % 64 != 56) paddedLen++
        val padded = ByteArray(paddedLen + 8)
        message.copyInto(padded, 0)
        padded[message.size] = 0x80.toByte()
        var len = bitLen
        var idx = 0
        while (idx < 8) {
            padded[padded.size - 1 - idx] = (len and 0xFFL).toByte()
            len = len ushr 8
            idx++
        }

        var h0 = SHA1_H[0]
        var h1 = SHA1_H[1]
        var h2 = SHA1_H[2]
        var h3 = SHA1_H[3]
        var h4 = SHA1_H[4]

        val w = UIntArray(80)
        var offset = 0
        while (offset < padded.size) {
            for (t in 0 until 16) {
                w[t] = readBeUInt32(padded, offset + t * 4)
            }
            for (t in 16 until 80) {
                w[t] = rotr(w[t - 3] xor w[t - 8] xor w[t - 14] xor w[t - 16], 1u)
            }
            var a = h0
            var b = h1
            var c = h2
            var d = h3
            var e = h4
            for (t in 0 until 80) {
                val (f, k) = when {
                    t < 20 -> ((b and c) or (b.inv() and d)) to 0x5A827999u
                    t < 40 -> (b xor c xor d) to 0x6ED9EBA1u
                    t < 60 -> ((b and c) or (b and d) or (c and d)) to 0x8F1BBCDCu
                    else -> (b xor c xor d) to 0xCA62C1D6u
                }
                val temp = rotr(a, 5u) + f + e + k + w[t]
                e = d
                d = c
                c = rotr(b, 30u)
                b = a
                a = temp
            }
            h0 += a
            h1 += b
            h2 += c
            h3 += d
            h4 += e
            offset += 64
        }
        return byteArrayOf(
            (h0 shr 24).toByte(), (h0 shr 16).toByte(), (h0 shr 8).toByte(), h0.toByte(),
            (h1 shr 24).toByte(), (h1 shr 16).toByte(), (h1 shr 8).toByte(), h1.toByte(),
            (h2 shr 24).toByte(), (h2 shr 16).toByte(), (h2 shr 8).toByte(), h2.toByte(),
            (h3 shr 24).toByte(), (h3 shr 16).toByte(), (h3 shr 8).toByte(), h3.toByte(),
            (h4 shr 24).toByte(), (h4 shr 16).toByte(), (h4 shr 8).toByte(), h4.toByte(),
        )
    }

    private fun readBeUInt32(bytes: ByteArray, offset: Int): UInt {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val b3 = bytes[offset + 3].toInt() and 0xFF
        return ((b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3).toUInt()
    }

    private fun rotr(x: UInt, n: UInt): UInt = (x shr n.toInt()) or (x shl (32 - n.toInt()))

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
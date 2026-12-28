package im.savy.app.account

/** SHA-256 (FIPS 180-4), for the proof of a sign-in: neither Kotlin nor Ktor brings one for all platforms. */
internal fun sha256(message: ByteArray): ByteArray {
    val h = intArrayOf(0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6, 0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19)
    val padded = ByteArray((message.size + 72) / 64 * 64)
    message.copyInto(padded); padded[message.size] = 0x80.toByte()
    for (i in 0 until 8) padded[padded.size - 1 - i] = (message.size * 8L ushr (8 * i)).toByte()
    val w = IntArray(64)
    for (block in padded.indices step 64) {
        for (i in 0 until 16) w[i] = (0 until 4).fold(0) { a, j -> a shl 8 or (padded[block + 4 * i + j].toInt() and 0xff) }
        for (i in 16 until 64) {
            val a = w[i - 15]; val b = w[i - 2]
            w[i] = w[i - 16] + (a.rotateRight(7) xor a.rotateRight(18) xor (a ushr 3)) + w[i - 7] + (b.rotateRight(17) xor b.rotateRight(19) xor (b ushr 10))
        }
        val s = h.copyOf()
        for (i in 0 until 64) {
            val one = s[7] + (s[4].rotateRight(6) xor s[4].rotateRight(11) xor s[4].rotateRight(25)) + (s[4] and s[5] xor (s[4].inv() and s[6])) + K[i] + w[i]
            val two = (s[0].rotateRight(2) xor s[0].rotateRight(13) xor s[0].rotateRight(22)) + (s[0] and s[1] xor (s[0] and s[2]) xor (s[1] and s[2]))
            for (j in 7 downTo 1) s[j] = s[j - 1]
            s[4] += one; s[0] = one + two
        }
        for (i in h.indices) h[i] += s[i]
    }
    return ByteArray(32) { (h[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
}

private val K = longArrayOf(
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
).map { it.toInt() }.toIntArray()

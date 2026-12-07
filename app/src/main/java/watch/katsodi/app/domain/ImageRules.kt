package watch.katsodi.app.domain

/** Upload checks the server also makes (spec §11.6): the first bytes decide the type. */
object ImageRules {
    const val CHAT_MAX_BYTES = 2 * 1024 * 1024
    const val PROFILE_MAX_BYTES = 5 * 1024 * 1024
    const val MAX_SIDE = 4096

    /** image/jpeg, image/png or image/webp; null for anything else. */
    fun contentType(bytes: ByteArray): String? = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "image/jpeg"
        bytes.size >= 8 && bytes.copyOfRange(0, 8).contentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
        ) -> "image/png"
        bytes.size >= 12 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
            String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
        else -> null
    }

    /** A centred crop of [aspect] (width / height) as fractions of a w×h picture. */
    fun centreCrop(width: Int, height: Int, aspect: Double): DoubleArray {
        require(width > 0 && height > 0)
        val picture = width.toDouble() / height
        return if (picture > aspect) {
            val w = aspect / picture
            doubleArrayOf((1 - w) / 2, 0.0, w, 1.0)
        } else {
            val h = picture / aspect
            doubleArrayOf(0.0, (1 - h) / 2, 1.0, h)
        }
    }
}

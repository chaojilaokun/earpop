package dev.earpop.protocol

fun hex(value: String): ByteArray {
    val clean = value.filterNot { it.isWhitespace() }
    require(clean.length % 2 == 0) { "odd hex length: ${clean.length}" }
    return ByteArray(clean.length / 2) { index ->
        clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

package com.offlineplayer.core.model

private val naturalChunkRegex = Regex("""(\d+|\D+)""")

fun naturalCompare(a: String, b: String): Int {
    val partsA = naturalChunkRegex.findAll(a).map { it.value }.toList()
    val partsB = naturalChunkRegex.findAll(b).map { it.value }.toList()
    val minLen = minOf(partsA.size, partsB.size)
    for (i in 0 until minLen) {
        val pa = partsA[i]
        val pb = partsB[i]
        val numA = pa.toLongOrNull()
        val numB = pb.toLongOrNull()
        val cmp = if (numA != null && numB != null) {
            numA.compareTo(numB)
        } else {
            pa.compareTo(pb, ignoreCase = true)
        }
        if (cmp != 0) return cmp
    }
    return partsA.size.compareTo(partsB.size)
}

package com.clover.app.domain

import kotlin.random.Random

object SyncMerger {

    private val codeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun <T> mergeByUpdatedAt(
        local: List<T>,
        remote: List<T>,
        idOf: (T) -> String,
        updatedAtOf: (T) -> Long
    ): List<T> {
        val merged = LinkedHashMap<String, T>()
        for (item in local) {
            merged[idOf(item)] = item
        }
        for (item in remote) {
            val id = idOf(item)
            val existing = merged[id]
            if (existing == null || updatedAtOf(item) >= updatedAtOf(existing)) {
                merged[id] = item
            }
        }
        return merged.values.toList()
    }

    fun normalizeCoupleCode(raw: String): String {
        return raw.uppercase().filter { it.isLetterOrDigit() }.take(12)
    }

    fun generateCoupleCode(length: Int = 6, random: Random = Random.Default): String {
        return (1..length).map { codeAlphabet[random.nextInt(codeAlphabet.length)] }.joinToString("")
    }
}

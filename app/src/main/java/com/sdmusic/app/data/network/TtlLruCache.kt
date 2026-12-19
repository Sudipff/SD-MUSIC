package com.sdmusic.app.data.network

import java.util.LinkedHashMap

/**
 * Thread-safe in-memory TTL + LRU cache for search, suggestions, discovery feeds,
 * track metadata, and resolved stream URLs.
 */
class TtlLruCache<K, V>(
    private val maxEntries: Int,
    private val ttlMs: Long
) {
    private data class Entry<V>(val value: V, val expiresAt: Long)

    private val map = object : LinkedHashMap<K, Entry<V>>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(key: K): V? {
        val hit = map[key] ?: return null
        if (hit.expiresAt <= System.currentTimeMillis()) {
            map.remove(key)
            return null
        }
        return hit.value
    }

    @Synchronized
    fun put(key: K, value: V, customTtlMs: Long = ttlMs) {
        map[key] = Entry(value, System.currentTimeMillis() + customTtlMs)
    }

    @Synchronized
    fun remove(key: K): V? {
        return map.remove(key)?.value
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}

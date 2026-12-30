package org.fossify.gallery.helpers

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Files changed while the app is running. An image can change without its path, size or date changing,
// so the revision is added to the cache keys to stop the old version from being shown.
object FileRevisions {
    private val revisions = ConcurrentHashMap<String, Int>()
    private val counter = AtomicInteger()

    val latest get() = counter.get()

    fun bump(path: String) {
        revisions[path] = counter.incrementAndGet()
    }

    fun get(path: String) = revisions[path] ?: 0
}

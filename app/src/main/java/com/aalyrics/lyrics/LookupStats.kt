package com.aalyrics.lyrics

import java.util.concurrent.atomic.AtomicInteger

/** Counts network requests made by the lyrics sources, so a lookup's cost can be logged. */
object LookupStats {
    val requests = AtomicInteger()
}

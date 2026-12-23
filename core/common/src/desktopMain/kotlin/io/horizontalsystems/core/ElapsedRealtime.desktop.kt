package io.horizontalsystems.core

actual fun elapsedRealtimeMillis(): Long = System.nanoTime() / 1_000_000L

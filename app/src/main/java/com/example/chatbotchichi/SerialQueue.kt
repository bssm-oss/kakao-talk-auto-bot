package com.example.kakaotalkautobot

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SerialQueue(name: String, private val onError: (Throwable) -> Unit = {}) {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, name).apply { isDaemon = true }
    }

    fun submit(task: () -> Unit) {
        executor.execute {
            try {
                task()
            } catch (error: Throwable) {
                onError(error)
            }
        }
    }

    fun awaitIdle(timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        submit { latch.countDown() }
        return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }
}

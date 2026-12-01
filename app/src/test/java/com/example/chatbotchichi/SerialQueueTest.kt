package com.example.kakaotalkautobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class SerialQueueTest {
    @Test
    fun runsTasksInOrderOffTheCallingThread() {
        val queue = SerialQueue("test-queue")
        val seen = Collections.synchronizedList(mutableListOf<Int>())
        val threads = Collections.synchronizedSet(mutableSetOf<String>())
        val caller = Thread.currentThread().name
        for (i in 1..200) queue.submit {
            seen += i
            threads += Thread.currentThread().name
        }
        assertTrue(queue.awaitIdle(5_000))
        assertEquals((1..200).toList(), seen.toList())
        assertEquals(setOf("test-queue"), threads.toSet())
        assertNotEquals(caller, threads.single())
    }

    @Test
    fun aFailingTaskDoesNotStopLaterTasks() {
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val queue = SerialQueue("test-queue-2") { errors += it }
        val seen = Collections.synchronizedList(mutableListOf<String>())
        queue.submit { seen += "a" }
        queue.submit { throw IllegalStateException("boom") }
        queue.submit { seen += "c" }
        assertTrue(queue.awaitIdle(5_000))
        assertEquals(listOf("a", "c"), seen.toList())
        assertEquals(1, errors.size)
    }

    @Test
    fun awaitIdleOnEmptyQueueReturnsQuickly() {
        assertTrue(SerialQueue("idle").awaitIdle(1_000))
    }
}

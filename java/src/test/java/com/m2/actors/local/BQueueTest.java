package com.m2.actors.local;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for BQueue blocking queue.
 */
class BQueueTest {

    @Test
    void testPushAndPop() {
        BQueue<String> queue = new BQueue<>();

        queue.push("hello");
        queue.push("world");

        assertEquals(2, queue.size());
        assertEquals("hello", queue.tryPop(100));
        assertEquals("world", queue.tryPop(100));
        assertEquals(0, queue.size());
    }

    @Test
    void testIsEmpty() {
        BQueue<Integer> queue = new BQueue<>();

        assertTrue(queue.isEmpty());

        queue.push(42);
        assertFalse(queue.isEmpty());

        queue.tryPop(100);
        assertTrue(queue.isEmpty());
    }

    @Test
    void testClear() {
        BQueue<String> queue = new BQueue<>();

        queue.push("a");
        queue.push("b");
        queue.push("c");
        assertEquals(3, queue.size());

        queue.clear();
        assertEquals(0, queue.size());
        assertTrue(queue.isEmpty());
    }

    @Test
    void testTryPopTimeout() {
        BQueue<String> queue = new BQueue<>();

        // Should return null after timeout when queue is empty
        long start = System.currentTimeMillis();
        String result = queue.tryPop(100);
        long elapsed = System.currentTimeMillis() - start;

        assertNull(result);
        assertTrue(elapsed >= 90); // Allow some timing variance
    }

    @Test
    void testFIFOOrder() {
        BQueue<Integer> queue = new BQueue<>();

        for (int i = 0; i < 10; i++) {
            queue.push(i);
        }

        for (int i = 0; i < 10; i++) {
            assertEquals(i, queue.tryPop(100));
        }
    }

    @Test
    void testConcurrentProducerConsumer() throws Exception {
        BQueue<Integer> queue = new BQueue<>();
        AtomicInteger produced = new AtomicInteger(0);
        AtomicInteger consumed = new AtomicInteger(0);
        CountDownLatch done = new CountDownLatch(2);

        int count = 1000;

        ExecutorService exec = Executors.newFixedThreadPool(2);

        // Producer
        exec.submit(() -> {
            for (int i = 0; i < count; i++) {
                queue.push(i);
                produced.incrementAndGet();
            }
            done.countDown();
        });

        // Consumer
        exec.submit(() -> {
            while (consumed.get() < count) {
                Integer val = queue.tryPop(10);
                if (val != null) {
                    consumed.incrementAndGet();
                }
            }
            done.countDown();
        });

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(count, produced.get());
        assertEquals(count, consumed.get());
        assertTrue(queue.isEmpty());

        exec.shutdown();
    }

    @Test
    void testMultipleProducers() throws Exception {
        BQueue<Integer> queue = new BQueue<>();
        int numProducers = 4;
        int itemsPerProducer = 250;
        int totalItems = numProducers * itemsPerProducer;
        CountDownLatch done = new CountDownLatch(numProducers);

        ExecutorService exec = Executors.newFixedThreadPool(numProducers);

        for (int p = 0; p < numProducers; p++) {
            final int producerId = p;
            exec.submit(() -> {
                for (int i = 0; i < itemsPerProducer; i++) {
                    queue.push(producerId * 1000 + i);
                }
                done.countDown();
            });
        }

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(totalItems, queue.size());

        exec.shutdown();
    }

    @Test
    void testBlockingPop() throws Exception {
        BQueue<String> queue = new BQueue<>();

        // Start a thread that will push after a delay
        Thread producer = new Thread(() -> {
            try {
                Thread.sleep(100);
                queue.push("delayed");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        producer.start();

        // Pop should block until the item is available
        long start = System.currentTimeMillis();
        String result = queue.tryPop(500);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals("delayed", result);
        assertTrue(elapsed >= 90); // Should have waited at least ~100ms
        assertTrue(elapsed < 400); // But not the full timeout

        producer.join();
    }
}

package com.m2.actors.local;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Blocking queue for actor mailboxes.
 * Matches the C++ BQueue interface.
 *
 * @param <T> The type of elements in the queue
 */
public class BQueue<T> {

    private final LinkedBlockingQueue<T> queue = new LinkedBlockingQueue<>();

    /**
     * Adds an item to the queue.
     *
     * @param item The item to add
     */
    public void push(T item) {
        queue.offer(item);
    }

    /**
     * Removes and returns the head of the queue, blocking if empty.
     *
     * @return The head of the queue, or null if interrupted
     */
    public T pop() {
        try {
            return queue.take();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Tries to remove and return the head of the queue with a timeout.
     *
     * @param timeoutMs Maximum time to wait in milliseconds
     * @return The head of the queue, or null if timeout or interrupted
     */
    public T tryPop(long timeoutMs) {
        try {
            return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Returns the number of elements in the queue.
     */
    public int size() {
        return queue.size();
    }

    /**
     * Returns true if the queue is empty.
     */
    public boolean isEmpty() {
        return queue.isEmpty();
    }

    /**
     * Clears all elements from the queue.
     */
    public void clear() {
        queue.clear();
    }
}

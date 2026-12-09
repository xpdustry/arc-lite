package utils;

import arc.math.Rand;
import arc.util.TaskQueue;
import arc.util.Time;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;

import org.junit.Test;

import static org.junit.Assert.*;


public class TaskQueueTest{

    /** Needed because windows clock resolution is above the millisecond. */
    public static void busyWait(long nanos){
        if(nanos <= 0) return;
        long start = Time.nanos();
        while(Time.timeSinceNanos(start) < nanos);
    }

    @Test
    public void fifoAndCount(){
        TaskQueue q = new TaskQueue();
        int n = 10_000;
        List<Integer> order = new ArrayList<>(n);
        for(int i = 0; i < n; i++){
            int v = i;
            q.post(() -> order.add(v));
        }

        assertEquals(n, q.size());
        q.run();
        assertEquals(0, q.size());
        assertEquals(n, order.size());
        for(int i = 0; i < n; i++) assertEquals(i, order.get(i).intValue()); // FIFO (single producer)
    }

    @Test
    public void deferredDuringRun(){
        TaskQueue q = new TaskQueue();
        AtomicInteger ran = new AtomicInteger();
        q.post(() -> {
            ran.incrementAndGet();
            q.post(ran::incrementAndGet);
        });

        q.run(); // only the batch present at entry
        assertEquals(1, ran.get());
        assertEquals(1, q.size()); // the re-posted task waits for the next run
        q.run();
        assertEquals(2, ran.get());
        assertEquals(0, q.size());
    }

    @Test
    public void throwingTask(){
        TaskQueue q = new TaskQueue();
        AtomicInteger ran = new AtomicInteger();
        q.post(() -> { throw new RuntimeException("boom"); });

        q.post(ran::incrementAndGet);
        try{
            q.run(); // exception aborts the batch
            fail("expected RuntimeException");
        }catch(RuntimeException expected){}

        q.run(); // but the queue is not corrupted
        assertEquals(1, ran.get());
        assertEquals(0, q.size());
    }

    @Test
    public void clear(){
        TaskQueue q = new TaskQueue();
        AtomicInteger ran = new AtomicInteger();
        for(int i = 0; i < 100; i++) q.post(ran::incrementAndGet);

        q.clear();
        assertEquals(0, q.size());
        q.run();
        assertEquals(0, ran.get());
    }

    @Test
    public void clearWhileRunning(){
        TaskQueue q = new TaskQueue();
        AtomicInteger ran = new AtomicInteger();
        q.post(() -> {
            ran.incrementAndGet();
            q.clear();
            q.post(ran::incrementAndGet); // posted after the clear, so kept
        });
        for(int i = 0; i < 10; i++) q.post(ran::incrementAndGet);

        q.run(); // the tasks after the clearing one are dropped
        assertEquals(1, ran.get());
        assertEquals(1, q.size());
        q.run();
        assertEquals(2, ran.get());
        assertEquals(0, q.size());
    }

    @Test(timeout = 10_000)
    public void clearFromAnotherThreadWhileRunning() throws Exception{
        TaskQueue q = new TaskQueue();
        AtomicInteger ran = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1), cleared = new CountDownLatch(1);
        q.post(() -> {
            started.countDown();
            try{
                cleared.await();
            }catch(InterruptedException e){
                throw new RuntimeException(e);
            }
        });
        for(int i = 0; i < 10; i++) q.post(ran::incrementAndGet);

        Thread consumer = new Thread(q::run);
        consumer.start();
        started.await();
        q.clear(); // the consumer drops them instead of running them
        q.post(ran::incrementAndGet);
        cleared.countDown();
        consumer.join();

        q.run();
        assertEquals(1, ran.get());
        assertEquals(0, q.size());
    }

    @Test(timeout = 10_000)
    public void runWaitsForTaskBeingWritten() throws Exception{
        runWhileWriting(false);
    }

    @Test(timeout = 10_000)
    public void relaxedRunStopsAtTaskBeingWritten() throws Exception{
        runWhileWriting(true);
    }

    /** Runs the queue while a producer is writing a task, with another task posted after it. */
    private static void runWhileWriting(boolean relaxed) throws Exception{
        CountDownLatch claimed = new CountDownLatch(1), release = new CountDownLatch(1), polled = new CountDownLatch(2);
        Thread[] threads = new Thread[2]; // the slow producer and the consumer
        TaskQueue q = new TaskQueue(){
            @Override
            protected int offset(long index, AtomicReferenceArray<Object> buffer){
                if(Thread.currentThread() == threads[0]){ // pauses between the claim of the slot and the write
                    claimed.countDown();
                    try{
                        release.await();
                    }catch(InterruptedException e){
                        throw new RuntimeException(e);
                    }
                }else if(Thread.currentThread() == threads[1]) polled.countDown();
                return super.offset(index, buffer);
            }
        };
        q.relaxed = relaxed;
        List<Integer> order = new ArrayList<>();
        threads[0] = new Thread(() -> q.post(() -> order.add(1)));
        threads[1] = new Thread(q::run);

        threads[0].start();
        claimed.await();
        q.post(() -> order.add(2)); // completed while the first one is still being written
        threads[1].start();
        if(relaxed){
            threads[1].join(); // stops at the unwritten slot
            assertEquals(Collections.emptyList(), order);
            release.countDown();
            threads[0].join();
            q.run(); // the next run takes both
        }else{
            polled.await(1, TimeUnit.SECONDS); // the consumer polled the unwritten slot twice
            release.countDown();
            for(Thread t : threads) t.join(); // both run by the same run
        }

        assertEquals(Arrays.asList(1, 2), order);
        assertEquals(0, q.size());
    }

    @Test
    public void growsBeyondInitialCapacity(){
        TaskQueue q = new TaskQueue(4);
        List<Integer> order = new ArrayList<>();
        for(int round = 0; round < 3; round++){
            for(int i = 0; i < 100; i++){
                int v = round * 100 + i;
                q.post(() -> order.add(v));
            }
            q.run();
        }
        assertEquals(300, order.size());
        for(int i = 0; i < 300; i++) assertEquals(i, order.get(i).intValue());
    }

    @Test(timeout = 60_000)
    public void concurrent() throws Exception{
        final int producers = 8, perProducer = 100_000, total = producers * perProducer;
        TaskQueue q = new TaskQueue();

        AtomicInteger executed = new AtomicInteger();
        AtomicIntegerArray seen = new AtomicIntegerArray(total); // exactly-once
        AtomicIntegerArray lastSeq = new AtomicIntegerArray(producers);
        for(int i = 0; i < producers; i++) lastSeq.set(i, -1);

        AtomicBoolean duplicate = new AtomicBoolean(), order = new AtomicBoolean(), negative = new AtomicBoolean();
        CountDownLatch start = new CountDownLatch(1);
        Thread[] prod = new Thread[producers];
        for(int p = 0; p < producers; p++){
            final int pid = p;
            prod[p] = new Thread(() -> {
                try{
                    start.await();
                }catch(InterruptedException e){
                    return;
                }
                Rand rand = new Rand();
                for(int s = 0; s < perProducer; s++){
                    final int seq = s, idx = pid * perProducer + s;
                    q.post(() -> { // runs on the consumer thread
                        // simulate processing
                        busyWait(rand.nextLong(10_000));

                        if(seq <= lastSeq.get(pid)) order.set(true); // per-producer FIFO
                        lastSeq.set(pid, seq);
                        if(!seen.compareAndSet(idx, 0, 1)) duplicate.set(true); // exactly-once
                        executed.incrementAndGet();
                    });
                }
            }, "producer-" + p);
            prod[p].start();
        }

        AtomicBoolean done = new AtomicBoolean();
        Thread consumer = new Thread(() -> {
            try{
                start.await();
            }catch(InterruptedException e){
                return;
            }
            while(!done.get() || q.size() > 0){
                if(q.size() < 0) negative.set(true);
                q.run();
            }
            q.run();
        }, "consumer");
        consumer.start();

        start.countDown();
        for(Thread t : prod) t.join();
        done.set(true);
        consumer.join();

        assertFalse("task executed more than once", duplicate.get());
        assertFalse("per-producer FIFO violated", order.get());
        assertFalse("size went negative", negative.get());
        assertEquals("lost tasks", total, executed.get());
        assertEquals(0, q.size());
    }

    @Test(timeout = 60_000)
    public void concurrentReuse() throws Exception{
        final int producers = 4, perProducer = 50_000;
        TaskQueue q = new TaskQueue(2);
        int[] next = new int[producers]; // only accessed by the consumer
        AtomicBoolean wrong = new AtomicBoolean();

        Thread[] prod = new Thread[producers];
        for(int p = 0; p < producers; p++){
            final int pid = p;
            prod[p] = new Thread(() -> {
                for(int s = 0; s < perProducer; s++){
                    final int seq = s;
                    q.post(() -> { if(seq != next[pid]++) wrong.set(true); }); // lost, duplicated or out of order
                    if((s & 63) == 0) Thread.yield(); // lets the consumer free slots, reused while posting
                }
            }, "producer-" + p);
            prod[p].start();
        }
        for(Thread t : prod) while(t.isAlive()) q.run();
        q.run();

        assertFalse("task lost, executed more than once or out of order", wrong.get());
        for(int n : next) assertEquals("lost tasks", perProducer, n);
        assertEquals(0, q.size());
    }
}

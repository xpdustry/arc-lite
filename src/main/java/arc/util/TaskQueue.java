package arc.util;

import java.util.concurrent.atomic.*;

/**
 * A lock-less thread-safe unbounded MPSC queue. Allocation is only done when growing.
 * <p>
 * Why? ... Because it's funny having an overkill thing XD.
 */
public class TaskQueue{
    private static final long growing = Long.MIN_VALUE;

    private final AtomicLong producerIndex = new AtomicLong(),
                             producerLimit = new AtomicLong(),
                             consumerIndex = new AtomicLong(),
                             clearBefore = new AtomicLong();
    private final AtomicBoolean running = new AtomicBoolean();
    /** Changed only while the producer index is negative, published when it becomes positive again. */
    private AtomicReferenceArray<Object> producerBuffer;
    private AtomicReferenceArray<Object> consumerBuffer;
    /**
     * Whether {@link #run()} stops or waits when a slot is in mid-writing.
     * The remaining tasks are then processed the next call.
     */
    public volatile boolean relaxed;

    public TaskQueue(){
        this(16);
    }

    public TaskQueue(int capacity){
        capacity = capacity <= 2 ? 2 : Integer.highestOneBit(capacity - 1) << 1;
        producerBuffer = consumerBuffer = new AtomicReferenceArray<>(capacity);
        producerLimit.set(capacity - 1);
    }

    public void post(Runnable task){
        if(task == null) throw new IllegalArgumentException("task cannot be null.");
        for(;;){
            long limit = producerLimit.get(), index = producerIndex.get();
            if(index < 0) continue; // Another producer is growing the array
            AtomicReferenceArray<Object> buffer = producerBuffer;

            if(index < limit){
                if(producerIndex.compareAndSet(index, index + 1)){
                    buffer.lazySet(offset(index, buffer), task);
                    return;
                }
                continue;
            }

            long free = consumerIndex.get() + buffer.length() - 1;
            if(free > index){
                // Slots freed by the consumer
                producerLimit.compareAndSet(limit, free);
            }else if(producerIndex.compareAndSet(index, index | growing)){
                grow(buffer, index, task);
                return;
            }
        }
    }

    /** Runs the tasks posted before this call. Does nothing if another thread is running them. */
    public void run(){
        if(!running.compareAndSet(false, true)) return;
        try{
            for(int n = size(); n > 0; n--){
                boolean cleared = consumerIndex.get() < clearBefore.get();
                Runnable task;
                while((task = poll()) == null){ // Slot in mid-writing
                    if(relaxed) return;
                    Thread.yield();
                }
                if(!cleared) task.run();
            }
        }finally{
            running.set(false);
        }
    }

    protected void grow(AtomicReferenceArray<Object> old, long index, Runnable task){
        AtomicReferenceArray<Object> buffer;
        try{
            buffer = new AtomicReferenceArray<>(old.length() << 1);
        }catch(Throwable e){
            producerIndex.set(index); // Lets the other producers continue
            //TODO: throw oom?
            throw e;
        }
        buffer.lazySet(offset(index, buffer), task);
        producerBuffer = buffer;
        producerLimit.set(index + buffer.length() - 1);
        producerIndex.set(index + 1); // Publishes the new array to the other producers
        old.lazySet(offset(index, old), buffer); // Then to the consumer
    }

    protected int offset(long index, AtomicReferenceArray<Object> buffer){
        return (int)index & (buffer.length() - 1);
    }

    public boolean running() {
        return running.get();
    }

    public int size(){
        long consumed = consumerIndex.get();
        return (int)((producerIndex.get() & ~growing) - consumed);
    }

    /** Removes all the tasks posted before this call. */
    public void clear(){
        long before = producerIndex.get() & ~growing;
        clearBefore.accumulateAndGet(before, Math::max);
        if(!running.compareAndSet(false, true)) return;
        try{
            while(consumerIndex.get() < before && poll() != null);
        }finally{
            running.set(false);
        }
    }

    @SuppressWarnings("unchecked")
    private Runnable poll(){
        AtomicReferenceArray<Object> buffer = consumerBuffer;
        long index = consumerIndex.get();
        Object task = buffer.get(offset(index, buffer));
        if(task == null) return null; // Empty, or the next task is not written yet

        if(task.getClass() == AtomicReferenceArray.class){ // The array grew
            consumerBuffer = buffer = (AtomicReferenceArray<Object>)task;
            task = buffer.get(offset(index, buffer)); // Written in middle growing
        }

        buffer.lazySet(offset(index, buffer), null);
        consumerIndex.lazySet(index + 1);
        return (Runnable)task;
    }
}

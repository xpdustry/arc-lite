package arc.util.pooling;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReferenceArray;

import arc.math.Mathf;
import arc.struct.Seq;
import arc.util.Structs;

/**
 * A pool of objects that can be reused to avoid allocation.
 * This is a bounded MPMC queue from the Vyukov algorithm.
 * The implementation is thread-safe, lock-less, and pool array is preallocated.
 * @author Nathan Sweet
 * @see Pools
 */
abstract public class Pool<T>{
    private final AtomicReferenceArray<T> pool;
    private final AtomicLongArray sequences;
    private final AtomicLong head, tail;
    private final int mask;
    /** The maximum number of objects that can be pooled. Always a power of two. */
    public final int capacity;
    /** @deprecated use {@link #capacity} */
    @Deprecated
    public final int max;
    /** The highest number of free objects. Can be reset any time. */
    public volatile int peak;
    /**
     * Whether {@link #poll()} and {@link #offer(Object)} stops or waits when a slot is in mid-writing/reading.
     * So, if this happen, pooling will make a new object and offering will refuse the object.
     */
    public volatile boolean relaxed = true;

    /** Creates a pool with a maximum capacity of {@code 2048} objects. */
    public Pool(){
        this(2048);
    }

    public Pool(int initial, int capacity){
        this(capacity);
        fill(initial);
    }

    /** @param capacity The maximum pool capacity. Rounded up to a power of two. */
    @SuppressWarnings("deprecation")
    public Pool(int capacity){
        this.capacity = capacity <= 1 ? 1 : Integer.highestOneBit(capacity - 1) << 1;
        this.max = this.capacity;
        this.mask = this.capacity - 1;
        this.head = new AtomicLong();
        this.tail = new AtomicLong();
        this.pool = new AtomicReferenceArray<>(this.capacity);
        this.sequences = new AtomicLongArray(this.capacity);
        for(int i = 0; i < this.capacity; i++) this.sequences.set(i, i);
    }

    abstract protected T newObject();

    /**
     * Returns an object from this pool.
     * The object may be new (from {@link #newObject()}) or
     * reused (previously {@link #free(Object) freed}).
     */
    public T obtain(){
        T o = poll();
        return o == null ? newObject() : o;
    }

    /** Same as {@link #obtain()}, but returns {@code null} instead of allocating a new object if the pool is empty. */
    public T poll(){
        for(;;){
            long pos = head.get();
            int i = (int)pos & mask;
            long dif = sequences.get(i) - (pos + 1);
            if(dif < 0){ // Pool empty or slot in mid-writing
                if(relaxed || tail.get() == pos) return null;
                Thread.yield();
            }else if(dif == 0 && head.compareAndSet(pos, pos + 1)){
                T e = pool.get(i);
                pool.lazySet(i, null); // Help GC
                sequences.lazySet(i, pos + capacity); // Free for the next round
                return e;
            }
            // Lost CAS race, re-read
        }
    }

    /**
     * Puts the specified object in the pool, making it eligible to be returned by {@link #obtain()}.
     * If the pool already contains {@link #capacity} free objects, the specified object is reset but not added to the pool.
     * <p>
     * The pool does not check if an object is already freed, so the same object must not be freed multiple times.
     */
    public void free(T object){
        offer(object);
    }

    /**
     * Same as {@link #free(Object)}, but returns {@code true} if the object has been placed to the pool array.
     * Else it means that the pool is full.
     */
    public boolean offer(T object){
        if(object == null) throw new IllegalArgumentException("object cannot be null.");
        reset(object);
        for(;;){
            long pos = tail.get();
            int i = (int)pos & mask;
            long dif = sequences.get(i) - pos;
            if(dif < 0){ // Pool full or slot in mid-reading
                if(relaxed || pos - capacity >= head.get()) return false;
                Thread.yield();
            }else if(dif == 0 && tail.compareAndSet(pos, pos + 1)){
                pool.lazySet(i, object); // Published by the sequence
                sequences.lazySet(i, pos + 1);
                peak = Math.max(peak, (int)(pos + 1 - head.get()));
                return true;
            }
            // Lost CAS race, re-read
        }
    }

    /**
     * Called when an object is freed to clear the state of the object for possible later reuse.
     * The default implementation calls {@link Poolable#reset()} if the object is {@link Poolable}.
     */
    protected void reset(T object){
        if(object instanceof Poolable) ((Poolable)object).reset();
    }

    /**
     * Puts the specified objects in the pool. Null objects within the array are silently ignored.
     * <p>
     * The pool does not check if an object is already freed, so the same object must not be freed multiple times.
     * @see #free(Object)
     */
    public void freeAll(Seq<T> objects){
        if(objects == null) throw new IllegalArgumentException("objects cannot be null.");
        objects.each(Structs::notNull, this::offer);
    }

    /** Fill the pool with new objects. */
    public void fill(){
        fill(capacity);
    }

    /** Fill the pool with {@code size} new objects. */
    public void fill(int size){
        for(int i = 0; i < size; i++){
            if(!offer(newObject())) return;
        }
    }

    /** Removes all free objects from this pool. */
    public void clear(){
        while(poll() != null);
    }

    /**
     * The number of objects available to be obtained.
     * This can be an estimation if pool is highly used.
     */
    public int getFree(){
      long h = head.get();
      return (int)Mathf.clamp(tail.get() - h, 0, capacity);
    }

    /** Objects implementing this interface will have {@link #reset()} called when passed to {@link Pool#free(Object)}. */
    public interface Poolable{
        /** Resets the object for reuse. Object references should be nulled and fields may be set to default values. */
        void reset();
    }

    /** Pool that may return {@code null} if no object is currently available. */
    public static class NullablePool<T> extends Pool<T>{
        public NullablePool(){
        }

        public NullablePool(int capacity){
            super(capacity);
        }

        @Override
        protected T newObject(){
            return null;
        }
    }
}

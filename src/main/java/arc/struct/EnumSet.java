package arc.struct;

import arc.util.*;

import java.util.Arrays;

/** Tiny immutable array wrapper with a mask long for fast contains() checks. Only supports 64 constants. */
public class EnumSet<T extends Enum<T>>{
    protected long mask;

    /** Array, for iterating over. Do not change. */
    public T[] array;
    public int size;

    EnumSet(){
    }

    EnumSet(int size){
        this.size = size;
    }

    /** Duplicates are ignored. */
    @SafeVarargs
    public static <T extends Enum<T>> EnumSet<T> of(T... arr){
        long mask = 0;
        for(T t : arr) mask |= bit(t);

        EnumSet<T> set = new EnumSet<>(Long.bitCount(mask));
        set.mask = mask;
        if(set.size == arr.length){
            set.array = arr;
        }else{
            set.array = Reflect.newArray(arr, set.size);
            long added = 0;
            for(int i = 0, j = 0; j < set.size; i++){
                if((added & bit(arr[i])) != 0) continue; // Duplicate
                added |= bit(arr[i]);
                set.array[j++] = arr[i];
            }
        }
        return set;
    }

    public static <T extends Enum<T>> EnumSet<T> allOf(Class<T> type){
        return of(type.getEnumConstants());
    }

    private static long bit(Enum<?> t){
        if(t.ordinal() >= 64) throw new IllegalArgumentException("EnumSet only supports 64 constants: " + t);
        return 1L << t.ordinal();
    }

    /** @return a new set with the specified enum, or itself if this flag is already present. */
    public EnumSet<T> with(T add){
        if(!contains(add)){
            T[] copy = Reflect.newArray(array, array.length + 1);
            System.arraycopy(array, 0, copy, 0, array.length);
            copy[copy.length - 1] = add;
            return of(copy);
        }
        return this;
    }

    /** @return a new set without the specified enum, or itself if it is not present. */
    public EnumSet<T> without(T remove){
        return contains(remove) ? withoutMask(bit(remove)) : this;
    }

    /** @return a new set with the enums of both sets, or itself if it already contains them. */
    public EnumSet<T> with(EnumSet<T> other){
        if(containsAll(other)) return this;
        T[] copy = Reflect.newArray(array, size + other.size);
        System.arraycopy(array, 0, copy, 0, size);
        System.arraycopy(other.array, 0, copy, size, other.size);
        return of(copy);
    }

    /** @return a new set without the enums of the other set, or itself if it contains none of them. */
    public EnumSet<T> without(EnumSet<T> other){
        return containsAny(other) ? withoutMask(other.mask) : this;
    }

    private EnumSet<T> withoutMask(long removed){
        T[] copy = Reflect.newArray(array, Long.bitCount(mask & ~removed));
        int i = 0;
        for(T t : array){
            if((removed & bit(t)) == 0) copy[i++] = t;
        }
        return of(copy);
    }

    public boolean contains(T t){
        return t.ordinal() < 64 && (mask & (1L << t.ordinal())) != 0;
    }

    public boolean containsAny(EnumSet<T> other){
        return (mask & other.mask) != 0;
    }

    public boolean containsAll(EnumSet<T> other){
        return (mask & other.mask) == other.mask;
    }

    public boolean isEmpty(){
        return size == 0;
    }

    public boolean any(){
        return size > 0;
    }

    @Override
    public boolean equals(Object o){
        if(!(o instanceof EnumSet)) return false;
        EnumSet<?> set = (EnumSet<?>)o;
        return mask == set.mask
            && (size == 0 || array[0].getDeclaringClass() == set.array[0].getDeclaringClass());
    }

    @Override
    public int hashCode(){
        return Long.hashCode(mask);
    }

    @Override
    public String toString(){
        return Arrays.toString(array);
    }
}

package arc;


import arc.func.Cons;
import arc.struct.*;
import arc.util.*;

/** Simple global event listener system. */
@SuppressWarnings("unchecked")
public class Events{
    protected static final ObjectMap<Object, Cons<?>[]> events = new ObjectMap<>();
    protected static final ObjectMap<Object, int[]> ends = new ObjectMap<>();

    /** Handle an event by class. */
    public static <T> Cons<T> on(Class<T> type, Cons<T> listener){
        return on(type, Priority.normal, listener);
    }

    /** Handle an event by class with the specified priority. */
    public static <T> Cons<T> on(Class<T> type, Priority priority, Cons<T> listener){
        return insert(type, priority, -1, listener);
    }

    /** Handle an event by enum trigger. */
    public static Cons<?> run(Object type, Runnable listener){
        return run(type, Priority.normal, listener);
    }

    /** Handle an event by enum trigger with the specified priority. */
    public static Cons<?> run(Object type, Priority priority, Runnable listener){
        return insert(type, priority, -1, e -> listener.run());
    }

    public static <T> Cons<T> insert(Object type, Priority priority, int index, Cons<T> listener){
        int[] end = ends.get(type);
        if(end == null) ends.put(type, end = new int[Priority.all.length]);
        int p = priority.ordinal(), start = p == 0 ? 0 : end[p - 1], size = end[p] - start;
        if(index == -1) index = size;
        else if(index < 0 || index > size) throw new IndexOutOfBoundsException();

        Cons<?>[] listeners = events.get(type);
        events.put(type, Structs.insert(listeners == null ? new Cons<?>[0] : listeners, start + index, listener));
        for(int i = p; i < end.length; i++) end[i]++;
        return listener;
    }

    /** Only use this method if you have the reference to the exact listener object that was used. */
    public static boolean remove(Object type, Cons<?> listener){
        Cons<?>[] listeners = events.get(type);
        int index = listeners == null ? -1 : Structs.indexOf(listeners, listener);
        if(index < 0) return false;
        events.put(type, Structs.remove(listeners, index));
        int[] end = ends.get(type);
        for(int i = 0; i < end.length; i++){
            if(end[i] > index) end[i]--;
        }
        return true;
    }

    /** Fires an enum trigger. */
    public static <T extends Enum<T>> void fire(Enum<T> type){
        dispatch(type, type);
    }

    /** Fires a non-enum event by class. */
    public static <T> void fire(T type){
        fire(type.getClass(), type);
    }

    public static <T> void fire(Class<?> ctype, T type){
        dispatch(ctype, type);
    }

    @SuppressWarnings("rawtypes")
    private static void dispatch(Object key, Object event){
        Cons[] listeners = events.get(key);
        if(listeners == null) return;
        for(Cons listener : listeners) listener.get(event);
    }

    /** Don't do this. */
    public static void clear(){
        events.clear();
        ends.clear();
    }
}

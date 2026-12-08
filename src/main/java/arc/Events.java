package arc;


import arc.func.Cons;
import arc.struct.*;
import arc.util.*;

/** Simple global event listener system. */
@SuppressWarnings("unchecked")
public class Events{
    protected static final ObjectMap<Object, Cons<?>[]> events = new ObjectMap<>();

    /** Handle an event by class. */
    public static <T> void on(Class<T> type, Cons<T> listener){
        add(type, listener);
    }

    /** Handle an event by enum trigger. */
    public static void run(Object type, Runnable listener){
        add(type, e -> listener.run());
    }

    /** Only use this method if you have the reference to the exact listener object that was used. */
    public static <T> boolean remove(Class<T> type, Cons<T> listener){
        Cons<?>[] listeners = events.get(type);
        if(listeners == null) return false;
        Cons<?>[] removed = Structs.remove(listeners, listener);
        if(removed == listeners) return false;
        events.put(type, removed);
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

    private static void add(Object type, Cons<?> listener){
        Cons<?>[] listeners = events.get(type);
        events.put(type, listeners == null ? new Cons<?>[]{listener} : Structs.add(listeners, listener));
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
    }
}

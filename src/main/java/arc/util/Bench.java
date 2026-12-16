package arc.util;

import arc.struct.*;

public class Bench{
    private static final Logger logger = new Logger("PERF");

    private static long totalStart;
    private static String lastName;
    private static ObjectMap<String, Long> times = new ObjectMap<>();
    private static long last;

    public static void begin(String name){
        if(lastName != null){
            endi();
        }else{
            totalStart = Time.millis();
        }
        last = Time.millis();
        lastName = name;
    }

    public static void end(){
        endi();
        long total = Time.sinceMillis(totalStart);

        times.each((name, time) -> {
            logger.info("@: @ms (@%)", name, time, (int)((float)time / total * 100));
        });
        logger.info("TOTAL: @ms", total);
    }

    private static void endi(){
        times.put(lastName, Time.sinceMillis(last));
        lastName = null;
    }
}

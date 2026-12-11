package arc.util;

import arc.struct.*;
import arc.util.io.Streams;

import java.io.Console;
import java.lang.ProcessBuilder.Redirect;
import java.util.regex.*;

public class ColorCodes{
    public static String
    prefix = "&",

    flush = "\033[H\033[2J",
    reset = "\u001B[0m",
    bold = "\u001B[1m",
    italic = "\u001B[3m",
    underline = "\u001B[4m",
    black = "\u001B[30m",
    red = "\u001B[31m",
    green = "\u001B[32m",
    yellow = "\u001B[33m",
    blue = "\u001B[34m",
    purple = "\u001B[35m",
    cyan = "\u001B[36m",
    lightBlack = "\u001b[90m",
    lightRed = "\u001B[91m",
    lightGreen = "\u001B[92m",
    lightYellow = "\u001B[93m",
    lightBlue = "\u001B[94m",
    lightMagenta = "\u001B[95m",
    lightCyan = "\u001B[96m",
    lightWhite = "\u001b[97m",
    white = "\u001B[37m",

    backDefault = "\u001B[49m",
    backRed = "\u001B[41m",
    backGreen = "\u001B[42m",
    backYellow = "\u001B[43m",
    backBlue = "\u001B[44m";

    public static final String[] codes, values;

    static{
        if((OS.isWindows && !OS.hasEnv("WT_SESSION") && !enableVT100()) || OS.isAndroid){
            flush = reset = bold = underline = black = red = green = yellow = blue = purple = cyan = lightWhite
            = lightBlack = lightRed = lightGreen = lightYellow = lightBlue = lightMagenta = lightCyan
            = white = backDefault = backRed = backYellow = backBlue = backGreen = italic = "";
        }

        OrderedMap<String, String> map = OrderedMap.of(
        "bd", backDefault,
        "br", backRed,
        "bg", backGreen,
        "by", backYellow,
        "bb", backBlue,
        "ff", flush,
        "fr", reset,
        "fb", bold,
        "fi", italic,
        "fu", underline,
        "k", black,
        "lk", lightBlack,
        "lw", lightWhite,
        "r", red,
        "g", green,
        "y", yellow,
        "b", blue,
        "p", purple,
        "c", cyan,
        "lr", lightRed,
        "lg", lightGreen,
        "ly", lightYellow,
        "lm", lightMagenta,
        "lb", lightBlue,
        "lc", lightCyan,
        "w", white
        );
        codes = map.orderedKeys().toArray(String.class);
        values = map.values().toSeq().toArray(String.class);
    }

    public static String apply(String text){
        return apply(text, true);
    }

    public static String apply(String text, boolean useColors){
        String prefix = ColorCodes.prefix;
        int index = text.indexOf(prefix);
        if(index == -1) return text;

        StringBuilder builder = new StringBuilder(text.length());
        int last = 0;
        for(; index != -1; index = text.indexOf(prefix, index)){
            int start = index + prefix.length(), code = 0;
            while(code < codes.length && !text.startsWith(codes[code], start)) code++;
            if(code == codes.length){
                index++;
                continue;
            }
            builder.append(text, last, index);
            if(useColors) builder.append(values[code]);
            index = last = start + codes[code].length();
        }
        return builder.append(text, last, text.length()).toString();
    }

    private static boolean enableVT100(){
        if (!OS.isWindows) return false;
        Console console = System.console();
        if(console == null) return false;
        try{
            // Java 22+ returns a console even when the streams are redirected
            if(!(Boolean)Console.class.getMethod("isTerminal").invoke(console)) return false;
        }catch(NoSuchMethodException ignored){ // continue
        }catch(Exception e){
            return false;
        }

        try{
            // CMD enables VT100 by default but disables it for programs he starts, idk why...
            Process process = new ProcessBuilder(System.getenv("SystemRoot") + "\\System32\\cmd.exe", "/d", "/c", "ver 1>&2")
                .redirectInput(Redirect.INHERIT)
                .redirectOutput(Redirect.INHERIT)
                .start();
            String version = Streams.copyString(process.getErrorStream());
            process.waitFor();
            // Exists since build 10586
            Matcher matcher = Pattern.compile("(\\d+)\\.\\d+\\.(\\d+)").matcher(version);
            return matcher.find()
                && Integer.parseInt(matcher.group(1)) >= 10
                && Integer.parseInt(matcher.group(2)) >= 10586;
        }catch(Exception e){
            return false;
        }
    }
}

package com.wywf.core;

import dev.diylib.theme.DiyColorMath;

public final class MenuColors {
    public static final int GOLD = 0xFFE8BE68;

    private MenuColors() {}

    public static int[] palette(String version, int first, int last) {
        if (release(version, "26.1")) return new int[]{0xFFB4DDA4, 0xFFF0B7D0};
        if (release(version, "26.2")) return new int[]{0xFFC78F82, 0xFFE4D99B};
        var palette = themedRelease(version);
        if (palette != null) return new int[]{palette.first(), palette.last()};
        return new int[]{first, last};
    }

    public static ReadyFramePalette readyFramePalette(String version) {
        if (release(version, "26.1")) return new ReadyFramePalette(0xFFF0B7D0, 0xFF91C784);
        if (release(version, "26.2")) return new ReadyFramePalette(0xFFAC4559, 0xFFE7D671);
        if (release(version, "26.3")) return new ReadyFramePalette(0xFFEA9652, 0xFF81B96A);
        var palette = themedRelease(version);
        if (palette != null) return palette;
        return new ReadyFramePalette(0xFFD8BE7F, 0xFFB7E8BF);
    }

    private static ReadyFramePalette themedRelease(String version) {
        int suffix = version.indexOf('-');
        String release = suffix < 0 ? version : version.substring(0, suffix);
        if (release(version, "1.20")) return new ReadyFramePalette(0xFFE9A0BD, 0xFF82618F);
        return switch (release) {
            case "1.21.1", "1.21.2", "1.21.3" -> new ReadyFramePalette(0xFFB87348, 0xFF357F78);
            case "1.21.4" -> new ReadyFramePalette(0xFF737D71, 0xFF30343B);
            case "1.21.5" -> new ReadyFramePalette(0xFF85B94E, 0xFFE8B776);
            case "1.21.6", "1.21.7", "1.21.8" -> new ReadyFramePalette(0xFF559DDF, 0xFFC4E3F4);
            case "1.21.9", "1.21.10" -> new ReadyFramePalette(0xFFD58B52, 0xFFE5C775);
            case "1.21.11" -> new ReadyFramePalette(0xFF252D49, 0xFF76516F);
            default -> null;
        };
    }

    public static float readyFrameCenter(long millis) {
        return .5f + (wave(millis, 0) - .5f) * .32f;
    }

    public record ReadyFramePalette(int first, int last) {
        public int shade(boolean lastColor, long millis, float position) {
            float lightness = (wave(millis, position) - .5f) * .46f;
            return tone(lastColor ? last : first, lightness);
        }
    }

    private static boolean release(String version, String line) {
        return version.equals(line) || version.startsWith(line + ".") || version.startsWith(line + "-");
    }

    public static int legibleTextBase(int color) {
        int red = color >>> 16 & 255;
        int green = color >>> 8 & 255;
        int blue = color & 255;
        int peak = Math.max(red, Math.max(green, blue));
        if (peak == 0) return color;
        // preserve the rgb proportions and allow for the darkest phase of the text wave
        int brightness = peak;
        int shade = color;
        while (luminance(tone(shade, -.24f)) < .18 && brightness < 255) {
            brightness++;
            float gain = (float) brightness / peak;
            shade = color & 0xFF000000 | Math.round(red * gain) << 16
                    | Math.round(green * gain) << 8 | Math.round(blue * gain);
        }
        return shade;
    }

    static double luminance(int color) {
        return .2126 * linear(color >>> 16 & 255)
                + .7152 * linear(color >>> 8 & 255) + .0722 * linear(color & 255);
    }

    private static double linear(int channel) {
        double normalized = channel / 255d;
        return normalized <= .04045 ? normalized / 12.92 : Math.pow((normalized + .055) / 1.055, 2.4);
    }

    public static int tone(int color, float lightness) { return DiyColorMath.tone(color, lightness); }

    public static float borderBlend(long millis, double position) { return DiyColorMath.borderBlend(millis, position); }

    public static float wave(long millis, float position) { return DiyColorMath.wave(millis, position); }
}

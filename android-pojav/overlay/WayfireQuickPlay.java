package net.kdt.pojavlaunch.wayfire;

import java.util.Arrays;

/** Заход на сервер при запуске: Pojav сам не умеет, поэтому добавляем аргументы игры (вызывается из Tools.launchMinecraft). */
public final class WayfireQuickPlay {
    private static volatile String host, mc;
    private static volatile int port;

    private WayfireQuickPlay() {}

    public static void set(String h, int p, String mcVersion) { host = h; port = p; mc = mcVersion; }

    /** Один раз: после использования следующий запуск идёт без захода на сервер. */
    public static String[] extend(String[] args) {
        String h = host; int p = port; String v = mc;
        host = null;
        if (h == null || p < 1024 || p > 65535) return args;
        String[] add;
        if (modern(v)) add = new String[]{"--quickPlayMultiplayer", h + ":" + p}; // Minecraft 1.20 и новее
        else add = new String[]{"--server", h, "--port", String.valueOf(p)};
        String[] out = Arrays.copyOf(args, args.length + add.length);
        System.arraycopy(add, 0, out, args.length, add.length);
        return out;
    }

    private static boolean modern(String v) {
        if (v == null || !v.startsWith("1.")) return true; // новая нумерация (26.x и дальше)
        try { return Integer.parseInt(v.substring(2).split("[.\\-]")[0]) >= 20; } catch (Exception e) { return false; }
    }
}

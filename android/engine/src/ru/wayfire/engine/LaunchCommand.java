package ru.wayfire.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Сборка аргументов запуска из описания версии Mojang. Это порт функций ruleOk, expand и sub из game.js,
 * поэтому результат совпадает с настольным лаунчером. Скачивание файлов и сам запуск Java сюда пока не входят.
 */
public final class LaunchCommand {
    private LaunchCommand() {}

    /** Платформа игры на Android: Linux на ARM64 (так работает и PojavLauncher). */
    public static final String OS = "linux";
    public static final String ARCH = "arm64";

    @SuppressWarnings("unchecked")
    public static boolean ruleOk(Object rules, Set<String> features) {
        if (!(rules instanceof List) || ((List<?>) rules).isEmpty()) return true;
        boolean ok = false;
        for (Object o : (List<?>) rules) {
            Map<String, Object> r = (Map<String, Object>) o;
            boolean match = true;
            Map<String, Object> os = (Map<String, Object>) r.get("os");
            if (os != null) {
                if (os.get("name") != null && !OS.equals(os.get("name"))) match = false;
                if (os.get("arch") != null && !ARCH.equals(os.get("arch"))) match = false;
            }
            Map<String, Object> f = (Map<String, Object>) r.get("features");
            if (f != null) for (Map.Entry<String, Object> e : f.entrySet())
                if (features.contains(e.getKey()) != Boolean.TRUE.equals(e.getValue())) match = false;
            if (match) ok = "allow".equals(r.get("action"));
        }
        return ok;
    }

    /** Подставляет ${имя}; неизвестные имена дают пустую строку, как в game.js. */
    public static String sub(String text, Map<String, String> vars) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (true) {
            int a = text.indexOf("${", i), b = a < 0 ? -1 : text.indexOf('}', a + 2);
            if (a < 0 || b < 0) { out.append(text, i, text.length()); return out.toString(); }
            String key = text.substring(a + 2, b);
            if (!key.matches("\\w+")) { out.append(text, i, a + 2); i = a + 2; continue; }
            out.append(text, i, a).append(vars.getOrDefault(key, ""));
            i = b + 1;
        }
    }

    @SuppressWarnings("unchecked")
    public static List<String> expand(Object list, Map<String, String> vars, Set<String> features) {
        List<String> out = new ArrayList<>();
        if (!(list instanceof List)) return out;
        for (Object a : (List<Object>) list) {
            if (a instanceof String) { out.add(sub((String) a, vars)); continue; }
            Map<String, Object> m = (Map<String, Object>) a;
            if (!ruleOk(m.get("rules"), features)) continue;
            Object v = m.get("value");
            if (v instanceof String) out.add(sub((String) v, vars));
            else if (v instanceof List) for (Object x : (List<Object>) v) out.add(sub((String) x, vars));
        }
        return out;
    }

    /** Полная строка запуска: параметры JVM, главный класс, параметры игры. */
    @SuppressWarnings("unchecked")
    public static List<String> build(Map<String, Object> version, Map<String, String> vars, Set<String> features, int ramGb) {
        Map<String, Object> args = (Map<String, Object>) version.get("arguments");
        List<String> jvm = expand(args == null ? null : args.get("jvm"), vars, features);
        if (!jvm.contains("-cp")) { jvm.add("-cp"); jvm.add(vars.getOrDefault("classpath", "")); }
        if (jvm.stream().noneMatch(a -> a.startsWith("-Djava.library.path"))) jvm.add("-Djava.library.path=" + vars.getOrDefault("natives_directory", ""));
        List<String> out = new ArrayList<>();
        out.add("-Xmx" + Math.max(1, Math.min(32, ramGb)) + "G");
        out.add("-Xms512M");
        out.addAll(jvm);
        out.add((String) version.get("mainClass"));
        out.addAll(expand(args == null ? null : args.get("game"), vars, features));
        return out;
    }
}

package net.kdt.pojavlaunch.wayfire;

import android.widget.Toast;

import net.kdt.pojavlaunch.Tools;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/** Файловая часть каталога модов (поиск и подбор версий делает тот же JS, что на ПК: modrinth.js, curseforge.js). */
final class WayfireMods {
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9_-]{1,40}$");
    private static final String UA = "Wayfire/3.0.0 (Android)";

    private WayfireMods() {}

    private static File buildDir(String id) {
        if (!ID.matcher(id).matches()) throw new IllegalArgumentException("Некорректный номер сборки");
        return new File(Tools.DIR_GAME_HOME, "wayfire/" + id);
    }

    private static File kindDir(String id, String kind) {
        String d;
        switch (kind) {
            case "mod": d = "mods"; break;
            case "texture": d = "resourcepacks"; break;
            case "shader": d = "shaderpacks"; break;
            case "map": d = "saves"; break;
            default: throw new IllegalArgumentException("Неизвестный тип файла");
        }
        return new File(buildDir(id), d);
    }

    private static String safeName(String n) {
        String b = new File(String.valueOf(n)).getName();
        if (b.isEmpty() || b.startsWith(".")) throw new IllegalArgumentException("Некорректное имя файла");
        return b;
    }

    private static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Только https");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json");
        return c;
    }

    /** GET для JS (у браузера нельзя задать User-Agent и бывают проблемы с CORS). */
    static JSONObject httpGet(String url) throws Exception {
        HttpURLConnection c = open(url);
        int code = c.getResponseCode();
        try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (in != null) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n); }
            return new JSONObject().put("status", code).put("body", out.toString("UTF-8"));
        }
    }

    private static String hex(byte[] d) { StringBuilder s = new StringBuilder(); for (byte x : d) s.append(String.format("%02x", x)); return s.toString(); }

    static JSONObject install(JSONObject p) throws Exception {
        String id = p.getString("buildId");
        JSONArray files = p.getJSONArray("files"), saved = new JSONArray();
        for (int i = 0; i < files.length(); i++) {
            JSONObject x = files.getJSONObject(i);
            File dir = kindDir(id, x.getString("kind"));
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Не удалось создать папку " + dir.getName());
            String name = safeName(x.getString("filename"));
            File dest = new File(dir, name), part = new File(dir, name + ".part");
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1"), sha512 = MessageDigest.getInstance("SHA-512");
            HttpURLConnection c = open(x.getString("url"));
            if (c.getResponseCode() >= 400) throw new IOException("Не удалось скачать «" + name + "» (" + c.getResponseCode() + ").");
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] b = new byte[16384]; int n;
                while ((n = in.read(b)) > 0) { out.write(b, 0, n); sha1.update(b, 0, n); sha512.update(b, 0, n); }
            }
            String w1 = x.optString("sha1"), w5 = x.optString("sha512");
            if ((!w1.isEmpty() && !w1.equalsIgnoreCase(hex(sha1.digest()))) || (!w5.isEmpty() && !w5.equalsIgnoreCase(hex(sha512.digest())))) {
                part.delete();
                throw new IOException("Файл «" + name + "» повреждён: контрольная сумма не совпала.");
            }
            dest.delete();
            if (!part.renameTo(dest)) throw new IOException("Не удалось сохранить «" + name + "».");
            saved.put(name);
        }
        return new JSONObject().put("ok", true).put("saved", saved);
    }

    static void toggle(String id, String name, boolean on) {
        File p = new File(kindDir(id, "mod"), safeName(name)), d = new File(p.getPath() + ".disabled");
        if (on && d.exists()) d.renameTo(p);
        if (!on && p.exists()) p.renameTo(d);
    }

    static void remove(String id, String kind, String name) {
        File p = new File(kindDir(id, kind), safeName(name));
        p.delete();
        new File(p.getPath() + ".disabled").delete();
    }

    static void saveLocal(String id, String kind, String name, byte[] data) throws IOException {
        File dir = kindDir(id, kind);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Не удалось создать папку");
        try (FileOutputStream o = new FileOutputStream(new File(dir, safeName(name)))) { o.write(data); }
    }

    static void showFolder(android.app.Activity a, String id) {
        File d = buildDir(id);
        d.mkdirs();
        a.runOnUiThread(() -> Toast.makeText(a, "Папка сборки: " + d.getAbsolutePath(), Toast.LENGTH_LONG).show());
    }
}

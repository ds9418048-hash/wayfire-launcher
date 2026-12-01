package net.kdt.pojavlaunch.wayfire;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.modloaders.ModloaderDownloadListener;
import net.kdt.pojavlaunch.modloaders.modpacks.ModloaderInstallTracker;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModLoader;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.progresskeeper.ProgressListener;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.OutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Команды из launcher.html (см. wayfire-android-shim.js) → движок Pojav.
 * Сейчас: версии, запуск игры (ваниль, Fabric, Quilt, Forge), удаление сборок, перенос данных (.wfpack).
 * Моды: каталог и подбор версий считает тот же JS, что на ПК, файлы пишет WayfireMods.
 * Игра по сети: гость (WayfireNet); заход на сервер при запуске (WayfireQuickPlay). Хозяином на телефоне быть пока нельзя. NeoForge нет.
 */
public class WayfireBridge {
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9_-]{1,40}$");
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    private final AppCompatActivity act;
    private final WebView web;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final ExecutorService netPool = Executors.newSingleThreadExecutor(); // сетевые кадры должны идти строго по порядку
    private final WayfireNet net;
    private ValueCallback<Uri[]> chooser;
    private byte[] pendingSave;
    private final ActivityResultLauncher<Intent> openLauncher, saveLauncher;

    public WayfireBridge(AppCompatActivity act, WebView web) {
        this.act = act;
        this.web = web;
        this.net = new WayfireNet((peer, frame) -> web.post(() -> web.evaluateJavascript(
                "window.__wfToPeer(" + JSONObject.quote(peer) + ",'" + Base64.encodeToString(frame, Base64.NO_WRAP) + "')", null)));
        openLauncher = act.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (chooser == null) return;
            Intent d = r.getData();
            chooser.onReceiveValue(r.getResultCode() == Activity.RESULT_OK && d != null && d.getData() != null ? new Uri[]{d.getData()} : null);
            chooser = null;
        });
        saveLauncher = act.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            byte[] bytes = pendingSave; pendingSave = null;
            Intent d = r.getData();
            if (r.getResultCode() != Activity.RESULT_OK || d == null || d.getData() == null || bytes == null) return;
            try (OutputStream o = act.getContentResolver().openOutputStream(d.getData())) {
                o.write(bytes);
                Toast.makeText(act, "Файл сохранён", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(act, "Не удалось сохранить файл", Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Выбор файла для «Загрузить файл» (input type=file в launcher.html). */
    public WebChromeClient chromeClient() {
        return new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = cb;
                try {
                    openLauncher.launch(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"));
                } catch (Exception e) { chooser = null; return false; }
                return true;
            }
        };
    }

    /** Файл переноса: window.WfAndroid.saveFile(имя, base64), его вызывает launcher.html при «Создать файл». */
    @JavascriptInterface
    public void saveFile(String name, String base64) {
        try { pendingSave = Base64.decode(base64, Base64.DEFAULT); } catch (Exception e) { return; }
        final String n = name == null ? "wayfire.wfpack" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        act.runOnUiThread(() -> saveLauncher.launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, n)));
    }

    /** Единственная точка входа из JS: method, json-аргумент, номер вызова. */
    /** Настройки (адреса серверов) для JS: синхронно. */
    @JavascriptInterface
    public String config() { return cfgJson().toString(); }

    @JavascriptInterface
    public void call(String method, String args, int id) {
        (method.startsWith("net.") ? netPool : pool).execute(() -> {
            try {
                Object r = dispatch(method, args == null || "null".equals(args) ? null : new org.json.JSONTokener(args).nextValue());
                if (id > 0) done(id, true, r == null ? "null" : r.toString());
            } catch (Throwable e) {
                if (id > 0) done(id, false, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        });
    }

    private void done(int id, boolean ok, String payload) {
        String js = "window.__wfDone(" + id + "," + ok + "," + JSONObject.quote(payload) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    private Object dispatch(String m, Object a) throws Exception {
        switch (m) {
            case "cfg": return cfgJson();
            case "http.get": return WayfireMods.httpGet(((JSONObject) a).getString("url"));
            case "mods.install": return WayfireMods.install((JSONObject) a);
            case "mods.toggle": { JSONObject o = (JSONObject) a; WayfireMods.toggle(o.getString("id"), o.getString("n"), o.getBoolean("on")); return JSONObject.TRUE; }
            case "mods.remove": { JSONObject o = (JSONObject) a; WayfireMods.remove(o.getString("id"), o.getString("k"), o.getString("n")); return JSONObject.TRUE; }
            case "mods.saveLocal": { JSONObject o = (JSONObject) a; WayfireMods.saveLocal(o.getString("id"), o.getString("k"), o.getString("n"), Base64.decode(o.getString("data"), Base64.DEFAULT)); return JSONObject.TRUE; }
            case "mods.showFolder": WayfireMods.showFolder(act, String.valueOf(a)); return JSONObject.TRUE;
            case "net.hostStart": return JSONObject.TRUE; // хозяином на телефоне быть нельзя, но лаунчеру это не мешает
            case "net.hostStop": net.closeAll(); return JSONObject.TRUE;
            case "net.serverStart": throw new Exception("Хозяином игры на телефоне быть пока нельзя. Открой игру на ПК, а здесь зайди к другу.");
            case "net.worlds": return new JSONArray();
            case "net.peerOpen": { JSONObject o = (JSONObject) a; return new JSONObject().put("port", net.open(o.getString("peer"), o.optString("role"))); }
            case "net.peerClose": net.close(String.valueOf(a)); return JSONObject.TRUE;
            case "net.fromPeer": { JSONObject o = (JSONObject) a; net.receive(o.getString("peer"), Base64.decode(o.getString("d"), Base64.DEFAULT)); return null; }
            case "versions.mc": return mcVersions();
            case "versions.loader": { JSONObject o = (JSONObject) a; return loaderVersions(o.getString("l"), o.getString("mc")); }
            case "builds.remove": return removeBuild(String.valueOf(a));
            case "game.start": return startGame((JSONObject) a);
            case "quit": act.runOnUiThread(act::finishAffinity); return null;
            case "minimize": act.runOnUiThread(() -> act.moveTaskToBack(true)); return null;
            default: throw new IllegalArgumentException("Не поддерживается на Android: " + m);
        }
    }

    /* ---------- версии ---------- */
    private JSONObject cfgJson() {
        try (InputStream in = act.getAssets().open("wayfire/config.json")) {
            byte[] b = new byte[in.available()]; in.read(b);
            JSONObject c = new JSONObject(new String(b, "UTF-8"));
            return new JSONObject().put("signal", c.optString("signalServer", "")).put("curseforgeProxy", c.optString("curseforgeProxy", ""));
        } catch (Exception e) { return new JSONObject(); }
    }

    private JSONArray mcVersions() throws Exception {
        JSONArray src = new JSONObject(DownloadUtils.downloadString(MANIFEST)).getJSONArray("versions"), out = new JSONArray();
        for (int i = 0; i < src.length(); i++) {
            JSONObject v = src.getJSONObject(i);
            out.put(new JSONObject().put("id", v.getString("id")).put("type", v.optString("type")));
        }
        return out;
    }

    private List<String> loaderList(String loader, String mc) throws Exception {
        List<String> out = new ArrayList<>();
        String e = Uri.encode(mc);
        if ("Fabric".equals(loader) || "Quilt".equals(loader)) {
            String base = "Fabric".equals(loader) ? "https://meta.fabricmc.net/v2" : "https://meta.quiltmc.org/v3";
            JSONArray a = new JSONArray(DownloadUtils.downloadString(base + "/versions/loader/" + e));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i).getJSONObject("loader").getString("version"));
        } else if ("Forge".equals(loader)) {
            JSONObject all = new JSONObject(DownloadUtils.downloadString("https://files.minecraftforge.net/net/minecraftforge/forge/maven-metadata.json"));
            JSONArray a = all.optJSONArray(mc);
            if (a != null) for (int i = a.length() - 1; i >= 0; i--) out.add(a.getString(i).replace(mc + "-", ""));
        }
        return out; // NeoForge в Pojav нет: пустой список
    }

    private JSONArray loaderVersions(String loader, String mc) throws Exception {
        return new JSONArray(loaderList(loader, mc));
    }

    /* ---------- сборки ---------- */
    private Object removeBuild(String id) throws Exception {
        if (!ID.matcher(id).matches()) throw new IllegalArgumentException("Некорректный номер сборки.");
        deleteRec(new File(Tools.DIR_GAME_HOME, "wayfire/" + id));
        return JSONObject.TRUE;
    }

    private static void deleteRec(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File c : k) deleteRec(c);
        f.delete();
    }

    /* ---------- запуск игры ---------- */
    private String resolveVersionId(JSONObject b) throws Exception {
        String type = b.optString("type"), mc = b.getString("version");
        if ("Ваниль".equals(type)) return mc;
        int lt;
        switch (type) {
            case "Forge": lt = ModLoader.MOD_LOADER_FORGE; break;
            case "Fabric": lt = ModLoader.MOD_LOADER_FABRIC; break;
            case "Quilt": lt = ModLoader.MOD_LOADER_QUILT; break;
            default: throw new Exception(type + " на Android пока не поддерживается. Используй Forge, Fabric или Quilt.");
        }
        List<String> all = loaderList(type, mc);
        if (all.isEmpty()) throw new Exception("Для Minecraft " + mc + " нет " + type + ".");
        String want = b.optString("loader");
        ModLoader ml = new ModLoader(lt, all.contains(want) ? want : all.get(0), mc);
        String vid = ml.getVersionId();
        File json = new File(Tools.DIR_HOME_VERSION, vid + "/" + vid + ".json");
        if (json.exists()) return vid;

        final Exception[] err = {null};
        final File[] file = {null};
        ml.getDownloadTask(new ModloaderDownloadListener() {
            @Override public void onDownloadFinished(File f) { file[0] = f; }
            @Override public void onDataNotAvailable() { err[0] = new Exception("Загрузчик " + type + " для этой версии недоступен."); }
            @Override public void onDownloadError(Exception e) { err[0] = e; }
        }).run();
        if (err[0] != null) throw err[0];
        if (ml.requiresGuiInstallation()) { // Forge: установщик запускает сам Pojav
            if (file[0] == null) throw new Exception("Не удалось скачать установщик " + type + ".");
            ModloaderInstallTracker.saveModLoader(act, ml, file[0]);
            throw new Exception(type + " скачан. Сейчас откроется установщик. Когда он закроется, нажми «Играть» ещё раз.");
        }
        if (!json.exists()) throw new Exception("Не удалось установить " + type + ".");
        return vid;
    }

    private Object startGame(JSONObject p) throws Exception {
        JSONObject b = p.getJSONObject("build");
        String id = b.getString("id");
        if (!ID.matcher(id).matches()) throw new IllegalArgumentException("Не выбрана сборка");
        String nick = p.optString("nick", "Steve");
        if (nick.isEmpty() || nick.length() > 16) nick = "Steve";
        final String vid = resolveVersionId(b), name = "wf:" + id, user = nick;
        JSONObject qp = p.optJSONObject("quickPlay");
        if (qp != null) WayfireQuickPlay.set("127.0.0.1", qp.optInt("port"), b.getString("version")); // адрес всегда свой, локальный
        else WayfireQuickPlay.set(null, 0, null); // не оставлять чужой адрес от прошлого запуска
        final String[] key = {null};
        final Exception[] fail = {null};
        final Object lock = new Object();
        act.runOnUiThread(() -> {
            try {
                LauncherProfiles.load();
                Map<String, MinecraftProfile> all = LauncherProfiles.mainProfileJson.profiles;
                for (Map.Entry<String, MinecraftProfile> e : all.entrySet()) if (name.equals(e.getValue().name)) key[0] = e.getKey();
                MinecraftProfile prof = key[0] != null ? all.get(key[0]) : new MinecraftProfile();
                prof.name = name;
                prof.lastVersionId = vid;
                prof.gameDir = "wayfire/" + id; // у каждой сборки своя папка (миры, моды, настройки)
                if (key[0] == null) {
                    LauncherProfiles.insertMinecraftProfile(prof);
                    for (Map.Entry<String, MinecraftProfile> e : all.entrySet()) if (e.getValue() == prof) key[0] = e.getKey();
                }
                LauncherProfiles.write();
                LauncherPreferences.DEFAULT_PREF.edit().putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, key[0]).apply();
                // офлайн-аккаунт с ником игрока (так же, как «Локальная учётная запись» в Pojav)
                ExtraCore.setValue(ExtraConstants.MOJANG_LOGIN_TODO, new String[]{user, ""});
                ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
            } catch (Exception e) { fail[0] = e; }
            synchronized (lock) { lock.notifyAll(); }
        });
        synchronized (lock) { lock.wait(15000); }
        if (fail[0] != null) throw fail[0];
        // ждём, пока Pojav докачает файлы (иначе лаунчер соврёт «запущен» раньше времени)
        boolean seen = false;
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 40 * 60 * 1000L) {
            Thread.sleep(500);
            int tasks = ProgressKeeper.getTaskCount();
            if (tasks > 0) seen = true;
            else if (seen || System.currentTimeMillis() - t0 > 4000) break;
        }
        return new JSONObject().put("ok", true).put("pid", 0).put("version", vid);
    }

    /** Прогресс загрузки Pojav → окно запуска в launcher.html. */
    public void watchProgress() {
        watch(ProgressLayout.DOWNLOAD_MINECRAFT, "assets");
        watch(ProgressLayout.UNPACK_RUNTIME, "java");
        watch(ProgressLayout.INSTALL_MODPACK, "loader");
    }

    private void watch(String record, String stage) {
        ProgressKeeper.addListener(record, new ProgressListener() {
            @Override public void onProgressStarted() { push(stage, 0); }
            @Override public void onProgressUpdated(int progress, int resid, Object... va) { push(stage, progress); }
            @Override public void onProgressEnded() { push(stage, 100); }
        });
    }

    private void push(String stage, int pct) {
        String js = "window.__wfProgress&&window.__wfProgress({stage:'" + stage + "',done:" + pct + ",total:100})";
        web.post(() -> web.evaluateJavascript(js, null));
    }
}

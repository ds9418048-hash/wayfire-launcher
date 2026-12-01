#!/usr/bin/env python3
"""Накладывает Wayfire на копию PojavLauncher (LGPL-3.0).
Использование:  python3 apply.py <папка PojavLauncher> [<папка wayfire-app>]
Папку Pojav лучше скопировать заранее (git clone --depth 1 https://github.com/PojavLauncherTeam/PojavLauncher)."""
import os, re, shutil, sys
pj = os.path.abspath(sys.argv[1]); wf = os.path.abspath(sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(__file__), '..'))
here = os.path.dirname(os.path.abspath(__file__))
app = os.path.join(pj, 'app_pojavlauncher', 'src', 'main')
def fail(m): sys.exit('ОШИБКА: ' + m)
if not os.path.isdir(app): fail('это не папка PojavLauncher: ' + pj)

# 1. наш код
dst = os.path.join(app, 'java', 'net', 'kdt', 'pojavlaunch', 'wayfire'); os.makedirs(dst, exist_ok=True)
for f in ('WayfireHost.java', 'WayfireBridge.java', 'WayfireMods.java', 'WayfireNet.java', 'WayfireQuickPlay.java'): shutil.copy(os.path.join(here, 'overlay', f), dst)

# 2. интерфейс: тот же launcher.html, плюс мост перед остальными скриптами
assets = os.path.join(app, 'assets', 'wayfire'); os.makedirs(assets, exist_ok=True)
html = open(os.path.join(wf, 'launcher.html'), encoding='utf-8').read()
if 'wayfire-android-shim.js' not in html:
    m = re.search(r'<script', html)
    if not m: fail('в launcher.html нет <script>')
    html = html[:m.start()] + '<script src="wayfire-android-shim.js"></script>\n<script src="wayfire-android-mods.js"></script>\n' + html[m.start():]
open(os.path.join(assets, 'launcher.html'), 'w', encoding='utf-8').write(html)
shutil.copy(os.path.join(here, 'overlay', 'wayfire-android-shim.js'), assets)
# моды: берём те же modrinth.js и curseforge.js, что на ПК (файлы ПК не меняются), оборачиваем в мини-require
def wrap(name, var):
    code = open(os.path.join(wf, name), encoding='utf-8').read()
    return ("(function(){var module={exports:{}},exports=module.exports,require=function(n){"
            "if(n==='path')return{basename:function(x){return String(x).split(/[\\\\/]/).pop()},join:function(){return Array.prototype.join.call(arguments,'/')}};"
            "return{}};\n" + code + "\nwindow." + var + "=module.exports})();\n")
mods = wrap('modrinth.js', '__modrinth') + wrap('curseforge.js', '__curseforge') + open(os.path.join(here, 'overlay', 'mods-glue.js'), encoding='utf-8').read()
open(os.path.join(assets, 'wayfire-android-mods.js'), 'w', encoding='utf-8').write(mods)
shutil.copy(os.path.join(wf, 'config.json'), assets)

# 3. одна строка в LauncherActivity: после bindViews() показываем наш интерфейс
la = os.path.join(app, 'java', 'net', 'kdt', 'pojavlaunch', 'LauncherActivity.java')
s = open(la, encoding='utf-8').read()
if 'WayfireHost.attach' not in s:
    if s.count('        bindViews();\n') != 1: fail('в LauncherActivity не нашёл единственный bindViews();')
    s = s.replace('        bindViews();\n', '        bindViews();\n        net.kdt.pojavlaunch.wayfire.WayfireHost.attach(this); // Wayfire\n')
    open(la, 'w', encoding='utf-8').write(s)

# 3б. заход на сервер при запуске: Pojav не знает про quickPlay, добавляем аргументы игры
tl = os.path.join(app, 'java', 'net', 'kdt', 'pojavlaunch', 'Tools.java')
s = open(tl, encoding='utf-8').read()
hook = '        String[] launchArgs = getMinecraftClientArgs(minecraftAccount, versionInfo, gamedir);\n'
if 'WayfireQuickPlay' not in s:
    if s.count(hook) != 1: fail('в Tools.java не нашёл getMinecraftClientArgs(...) для launchArgs')
    s = s.replace(hook, hook + '        launchArgs = net.kdt.pojavlaunch.wayfire.WayfireQuickPlay.extend(launchArgs); // Wayfire\n')
    open(tl, 'w', encoding='utf-8').write(s)

# 4. имя и id приложения, чтобы не конфликтовать с настоящим Pojav
bg = os.path.join(pj, 'app_pojavlauncher', 'build.gradle'); s = open(bg, encoding='utf-8').read()
s2 = s.replace('applicationId "net.kdt.pojavlaunch"', 'applicationId "ru.wayfire.app"')
if s2 == s and 'ru.wayfire.app' not in s: fail('не нашёл applicationId в build.gradle')
open(bg, 'w', encoding='utf-8').write(s2)
sx = os.path.join(app, 'res', 'values', 'strings.xml'); s = open(sx, encoding='utf-8').read()
s = re.sub(r'(<string name="app_name"[^>]*>)[^<]*(</string>)', r'\1Wayfire\2', s)
open(sx, 'w', encoding='utf-8').write(s)
print('Готово. Теперь откройте', pj, 'в Android Studio (нужны SDK 34, NDK и JDK 17) и нажмите Run.')

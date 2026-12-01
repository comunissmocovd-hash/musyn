#!/bin/bash
# Capturas de pantalla y comprobaciones en el emulador.
set -x
APK=app/build/outputs/apk/debug/app-debug.apk
OUT=shots
mkdir -p $OUT
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r $APK > $OUT/install.txt 2>&1
adb logcat -c

A="am start -W -n com.musyn/.ui.MainActivity"
shot() { sleep "$2"; adb exec-out screencap -p > "$OUT/$1.png"; }
stop() { adb shell am force-stop com.musyn; sleep 1; }

adb shell $A; shot 01_lista_vacia 4
stop; adb shell $A --ez musyn.demo true; shot 02_editor_demo 5
for d in settings transpose export chord tuplet marks tools view sections; do
  stop; adb shell $A --ez musyn.demo true --es musyn.dialog $d; shot "03_dialogo_$d" 5
done
stop; adb shell $A --ez musyn.demo true --ez musyn.autoplay true; shot 04_reproduciendo_a 3; shot 04_reproduciendo_b 3
stop; adb shell $A --ez musyn.demo true --ez musyn.piano true; shot 09_piano 5
stop; adb shell $A --ez musyn.demo true --ez musyn.piano true --ez musyn.autoplay true; shot 09_piano_sonando 4
stop; adb shell $A --ez musyn.demo true --ez musyn.piano true --es musyn.dialog chord; shot 09_piano_acorde 5
# toques en el pentagrama y botones: insertar notas en una idea nueva
stop; adb shell $A; sleep 3
W=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); WX=${W%x*}; WY=${W#*x}
# botón «Nueva idea» (abajo a la derecha)
adb shell input tap $((WX*80/100)) $((WY*90/100)); sleep 3
shot 05_idea_nueva 1
# toques en la zona del pentagrama (parte superior)
for i in 1 2 3 4 5 6; do adb shell input tap $((WX*(20+i*10)/100)) $((WY*(17+i%3)/100)); sleep 0.6; done
shot 06_notas_tocadas 1
stop; adb shell $A; shot 07_lista_con_ideas 4
stop; adb shell $A --ez musyn.demo true --ez musyn.piano true --es musyn.dialog selftest; shot 10_autoprueba 6
stop; adb shell $A --ez musyn.renderpng true; sleep 5
adb pull /sdcard/Android/data/com.musyn/files/demo.png $OUT/08_export_png.png
adb pull /sdcard/Android/data/com.musyn/files/demo.musicxml $OUT/08_export.musicxml
adb logcat -d > $OUT/logcat_full.txt
grep -E "Musyn|FATAL|AndroidRuntime" $OUT/logcat_full.txt > $OUT/logcat.txt
exit 0

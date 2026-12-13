#!/bin/bash
# Sanal telefonda Gardaş'ı açıp yazışarak dener.
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant com.gardas.app android.permission.RECORD_AUDIO || true
adb shell pm grant com.gardas.app android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am start -W -n com.gardas.app/.MainActivity
sleep 10
adb exec-out screencap -p > shot1.png || true
adb shell uiautomator dump /sdcard/ui.xml || true
adb shell cat /sdcard/ui.xml > ui.xml || true
XY=$(python3 - <<'PY'
import re
s = open('ui.xml').read()
m = re.search(r'class="android.widget.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]', s)
print((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2) if m else print('300 1800')
PY
)
echo "kutu: $XY"
adb shell input tap $XY || true
sleep 2
for T in "gardas%snot%sal%sinverteri%skontrol%set" "hata%skodu%s04%sne%sdemek" "notlarimi%soku" "gardas%sdevre%sdisi%sol" "gardas%saktif%sol"; do
  adb shell input text "$T" || true
  adb shell input keyevent 66 || true
  sleep 3
done
adb exec-out screencap -p > shot2.png || true
adb shell run-as com.gardas.app cat files/notes.json > notes.txt || true
adb shell run-as com.gardas.app cat files/chat.json > chat.txt || true
adb logcat -d > logcat.txt || true
echo "===== CRASH =====" > test.txt
grep -A 40 "FATAL EXCEPTION" logcat.txt >> test.txt || echo "CRASH YOK" >> test.txt
echo "kutu: $XY" >> test.txt
adb shell dumpsys activity activities | grep -i -E "gardas|mResumedActivity" | head -10 >> test.txt || true
exit 0

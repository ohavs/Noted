#!/usr/bin/env bash
# Runs on an emulator (ocr-probe.yml): shares a picture and a PDF to the release build and checks what was read in them.
set -u
cd "$(dirname "$0")"
python3 -c "import PIL" 2>/dev/null || pip install -q pillow --break-system-packages
OUT=../../probe-out; mkdir -p $OUT
PKG=com.ohav.noted
adb root; sleep 3; adb wait-for-device
adb install -r ../../app/build/outputs/apk/github/release/app-github-release.apk || exit 1
adb logcat -c
# a slow launcher's "isn't responding" would sit on top of everything
adb shell settings put global hide_error_dialogs 1

shot() { # a small jpeg of the screen, as base64 between markers
  adb exec-out screencap -p > $OUT/s.png
  python3 -c "from PIL import Image; i=Image.open('$OUT/s.png').convert('RGB'); i.thumbnail((400,900)); i.save('$OUT/s.jpg',quality=45)" || return 0
  echo "SHOT $1"; base64 -w 4000 $OUT/s.jpg; echo "ENDSHOT"
}

tap() { # taps the first thing on screen whose text is $1
  for _ in $(seq 1 ${TRIES:-12}); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml > $OUT/ui.xml
    # an "isn't responding" dialog (the emulator's launcher) covers everything: close it, look again
    WANT="$1"; grep -q 'text="Close app"' $OUT/ui.xml && WANT="Close app"
    B=$(python3 - "$WANT" $OUT/ui.xml <<'P'
import re,sys
for m in re.finditer(r'<node [^>]*>',open(sys.argv[2],encoding='utf8').read()):
    n=m.group(0)
    if f'text="{sys.argv[1]}' in n or f'content-desc="{sys.argv[1]}' in n:
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
)
    if [ -n "$B" ]; then adb shell input tap $B; [ "$WANT" = "$1" ] && return 0; fi
    sleep 2
  done
  echo "::warning::no \"$1\" on screen"
  # what is there instead (artifacts can't always be fetched: a small picture goes in the log)
  grep -o ' \(text\|content-desc\)="[^"]\+"' $OUT/ui.xml | head -40; wc -c $OUT/ui.xml
  adb shell dumpsys activity activities | grep -m3 'ResumedActivity'
  shot "no-$1"; return 1
}

share() { # file, mime
  adb push "$1" "/sdcard/Download/$1" >/dev/null
  adb shell content insert --uri content://media/external/file --bind _data:s:/storage/emulated/0/Download/$1 --bind mime_type:s:$2 >/dev/null 2>&1
  ID=$(adb shell "content query --uri content://media/external/file --projection _id --where \"_data LIKE '%/Download/$1'\"" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
  echo "$1 -> id $ID"
  adb shell am start -W -a android.intent.action.SEND -t "$2" --grant-read-uri-permission --eu android.intent.extra.STREAM "content://media/external/file/$ID" -n $PKG/.inbox.ShareInActivity
  sleep 4; adb exec-out screencap -p > "$OUT/share-$1.png"
  tap "פתק חדש"; sleep 5
}

# the first launch after install compiles and seeds; give it a moment
adb shell am start -W -n $PKG/.MainActivity; sleep 8
TRIES=3 tap "nothing" >/dev/null 2>&1 || true # only to clear such a dialog
share photo.png image/png
share contract.pdf application/pdf
for _ in $(seq 1 30); do
  N=$(adb logcat -d -s Ocr:I | grep -c ' chars'); [ "$N" -ge 2 ] && break; sleep 3
done
adb logcat -d -s Ocr AndroidRuntime:E DEBUG:F libc:F > $OUT/log.txt; cat $OUT/log.txt
# the search, as a person would do it (for the eye; the check is below)
adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4; shot home
TRIES=3 tap "דלג"; sleep 2; shot after-skip
TRIES=2 tap "מתחילים" || TRIES=2 tap "יאללה"; sleep 3; shot begin
if tap "חיפוש"; then sleep 2; adb shell input text Sunrise2024; sleep 4; shot search; fi
adb shell am force-stop $PKG
for f in noted.db noted.db-wal noted.db-shm; do adb exec-out cat /data/data/$PKG/databases/$f > $OUT/$f; done
python3 - $OUT/noted.db <<'P'
import sqlite3,sys
rows=sqlite3.connect(sys.argv[1]).execute('select name,text,done,tries from ocr').fetchall()
for r in rows: print(r)
said=' '.join(r[1] for r in rows)
want=['שכירות','הרצל','לתשלום','Sunrise2024','ביטול','שישים']
miss=[w for w in want if w not in said]
print('missing:',miss); sys.exit(1 if miss or not all(r[2] for r in rows) else 0)
P

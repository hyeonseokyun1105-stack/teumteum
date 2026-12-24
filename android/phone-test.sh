#!/usr/bin/env bash
# 연결된 휴대폰(가상 휴대폰 포함)에 앱을 깔고, 화면을 껐다 켜며 카드가 뜨는지 확인한다.
set -u
APP=app.teumteum
APK=${APK:-android/app/build/outputs/apk/release/app-release.apk}
mkdir -p shots
FAIL=0
top() { adb shell dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity:' | head -1; }
shot() { adb exec-out screencap -p > "shots/$1.png"; }
check() { # 이름, 있어야 하는지(yes/no)
  sleep 2; local now; now=$(top)
  if { [[ $now == *CardActivity* ]] && [[ $2 == yes ]]; } || { [[ $now != *CardActivity* ]] && [[ $2 == no ]]; }; then echo "통과  $1"
  else echo "실패  $1 : $now"; FAIL=1; fi
  shot "$1"
}
off() { adb shell input keyevent KEYCODE_SLEEP; sleep 2; }
on() { adb shell input keyevent KEYCODE_WAKEUP; }

adb install -r "$APK" || exit 1
adb shell appops set $APP SYSTEM_ALERT_WINDOW allow
adb logcat -c
adb shell am start -W -n $APP/.MainActivity; sleep 2; shot 0-main
sleep 15 # 설치 직후의 뒷정리가 끝나기를 기다린다
adb shell input keyevent KEYCODE_HOME; sleep 1

SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
swipe() { adb shell input swipe $((W/2)) $((H*6/10)) $((W/2)) $((H/10)) 200; }
off; on; check 1-켜면-뜬다 yes
for i in 1 2 3; do
  swipe; check 2-밀면-닫힌다-$i no
  off; on; check 2-다시-켜면-뜬다-$i yes
done
off; on; check 3-다시-켜면-뜬다 yes
adb shell wm dismiss-keyguard; check 4-잠금이-풀려도-남는다 yes
adb shell input keyevent KEYCODE_HOME; check 5-홈으로-가면-사라진다 no

adb shell locksettings set-pin 1234
off; on; check 6-비밀번호-잠금-위에도-뜬다 yes
adb shell input keyevent KEYCODE_BACK; check 7-뒤로-가면-잠금화면 no
adb shell locksettings clear --old 1234

adb shell am start -n $APP/.MainActivity; sleep 1; adb shell input keyevent KEYCODE_HOME
for i in $(seq 1 15); do off >/dev/null; on; sleep 1; done
check 8-여러-번-반복해도-뜬다 yes
adb shell am force-stop com.android.chrome 2>/dev/null
adb shell dumpsys meminfo $APP | grep -E 'TOTAL PSS|TOTAL:' | head -1
adb logcat -d -b crash | grep -A20 "$APP" && FAIL=1
exit $FAIL

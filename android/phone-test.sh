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
  else
    echo "실패  $1 : $now"; FAIL=1
    # 원인을 알 수 있게 직전 10초 남짓의 화면 전환 기록을 남긴다
    adb logcat -d -b events -v time | grep -E 'teumteum|screen_toggled|power_screen_state|wm_set_resumed|wm_task_moved' | tail -25 | cut -c7-190
    adb shell dumpsys activity broadcasts > "shots/$1-broadcasts.txt"
    adb logcat -d -v time > "shots/$1-log.txt"
  fi
  shot "$1"
}
off() { adb shell input keyevent KEYCODE_SLEEP; sleep 2; }
on() { adb shell input keyevent KEYCODE_WAKEUP; }

adb install -r "$APK" || exit 1
adb shell appops set $APP SYSTEM_ALERT_WINDOW allow
adb logcat -c
adb logcat -b events -v time > shots/events.txt &
trap "kill $!" EXIT
adb shell am start -W -n $APP/.MainActivity; sleep 2; shot 0-main
sleep 15 # 설치 직후의 뒷정리가 끝나기를 기다린다
adb shell input keyevent KEYCODE_HOME; sleep 1

SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
swipe() { adb shell input swipe $((W/2)) $((H*90/100)) $((W/2)) $((H*30/100)) 200; }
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
# 화면이 꺼진 사이 다른 화면(알람, 카메라 등)이 위에 뜨면 카드가 끼어들지 않아야 한다
adb shell input keyevent KEYCODE_HOME; off
adb shell am start -n com.android.settings/.Settings >/dev/null; sleep 2
on; check 9-다른-화면이-덮으면-끼어들지-않는다 no
adb shell input keyevent KEYCODE_HOME; sleep 1
off; on; check 9-그-뒤에는-다시-뜬다 yes
# 목록에서 항목을 눌러 펼치고 다시 눌러 접는다
adb shell wm dismiss-keyguard; adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 2
adb shell input tap $((W/2)) $((H*70/100)); sleep 1; shot 10-목록-펼침
adb shell input tap $((W/2)) $((H*70/100)); sleep 1; shot 10-목록-접힘
adb shell input tap $((W*88/100)) $((H*94/1000)); sleep 2; shot 11-설정
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am force-stop com.android.chrome 2>/dev/null
adb shell dumpsys meminfo $APP | grep -E 'TOTAL PSS|TOTAL:' | head -1
python3 android/card-delay.py shots/events.txt
adb logcat -d -b crash | grep -A20 "$APP" && FAIL=1
exit $FAIL

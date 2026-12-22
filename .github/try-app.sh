#!/usr/bin/env bash
# Opens the APK on an emulated Android 14 phone: online, offline, back online, and with the site
# out of reach. Small pictures go to the log between PICTURE lines.
set -u
APK=$1
APP=com.owambefit.app
SDK=$ANDROID_HOME
IMAGE="system-images;android-34;google_apis;x86_64"
SITE=$(sed -n 's/.*"https:\/\/\([^/"]*\)\/".*/\1/p' app/build.gradle | head -1)
PATH="$SDK/platform-tools:$SDK/emulator:$SDK/cmdline-tools/latest/bin:$PATH"
FAILED=0
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
command -v convert >/dev/null || sudo apt-get install -y -qq imagemagick >/dev/null

echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm

(yes 2>/dev/null || true) | sdkmanager --install "$IMAGE" emulator platform-tools 2>&1 | tail -2 | cut -c1-300
echo no | avdmanager create avd -n phone -k "$IMAGE" -d pixel_5 --force 2>&1 | tail -3
emulator -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >/tmp/emulator.log 2>&1 &

timeout 120 adb wait-for-device || { tail -20 /tmp/emulator.log; exit 1; }
for _ in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 4; done
adb shell settings put global window_animation_scale 0
adb logcat -G 16M
# Google Play services restarts itself on a new emulator, and Android then closes apps that used its fonts.
adb shell pm disable-user --user 0 com.google.android.gms >/dev/null
sleep 10

words() { adb exec-out uiautomator dump /dev/tty 2>/dev/null | grep -oE 'text="[^"]+"' | cut -c1-120 | head -40; }
picture() {
  adb exec-out screencap -p > /tmp/shot.png
  convert /tmp/shot.png -resize 300x -quality 60 /tmp/shot.jpg 2>/dev/null || return
  echo "PICTURE-START $1"; base64 -w 180 /tmp/shot.jpg; echo "PICTURE-END $1"
}
# wait_for SECONDS yes|no PATTERN: waits until the pattern is (or isn't) on screen.
wait_for() {
  local end=$((SECONDS + $1))
  while [ $SECONDS -lt $end ]; do
    local now; now=$(words)
    if [ -n "$now" ]; then
      if echo "$now" | grep -qE "$3"; then [ "$2" = yes ] && return 0; else [ "$2" = no ] && return 0; fi
    fi
    sleep 2
  done
  return 1
}
check() { if [ "$1" = 0 ]; then echo "PASS $2"; else echo "FAIL $2"; words; FAILED=1; fi; }
start() { adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity | grep -E "Status|TotalTime"; }

# cut_off REJECT|DROP: refuses, or silently swallows, everything sent to the site's servers.
cut_off() {
  for ip in $(getent ahostsv4 "$SITE" | awk '{print $1}' | sort -u); do
    NET=${ip%.*.*}.0.0/16
    adb shell iptables -I OUTPUT -d "$NET" -p tcp -j "$1"; adb shell iptables -I OUTPUT -d "$NET" -p udp -j "$1"
  done
  adb shell ip6tables -I OUTPUT -p tcp --dport 443 -j "$1"
}
SITE_TEXT="Rent the Look|Explore|Rentals"

adb install -r "$APK" || exit 1

echo "--- 1. Online"
start; wait_for 60 yes "$SITE_TEXT"; check $? "opens the site with internet"; picture online

echo "--- 2. No network"
adb shell svc wifi disable; adb shell svc data disable; sleep 5
start; wait_for 30 yes "You.re offline"; check $? "says offline with no network"; picture offline

echo "--- 3. Network returns"
adb shell svc wifi enable; adb shell svc data enable
wait_for 90 yes "$SITE_TEXT"; check $? "opens by itself when the network returns"; picture back-online

adb root >/dev/null; sleep 5; adb wait-for-device
echo "--- 4. Internet works but the site is out of reach"
cut_off REJECT
start; wait_for 60 yes "Can.t reach OwambeFit"; check $? "says the site can't be reached, not offline"; picture unreachable; words

echo "--- 5. The site is reachable again"
adb shell iptables -F OUTPUT; adb shell ip6tables -F OUTPUT
wait_for 60 yes "$SITE_TEXT"; check $? "opens by itself when the site is back"; picture reachable-again

echo "--- 6. The connection hangs without an answer"
cut_off DROP
start; wait_for 45 yes "taking a while|Can.t reach"; check $? "explains itself when the site never answers"; picture hanging; words
adb shell iptables -F OUTPUT; adb shell ip6tables -F OUTPUT

echo "--- App log"
adb logcat -d -b all > /tmp/logcat.txt
grep -aE "FATAL EXCEPTION|Fatal signal|am_crash|am_kill|am_proc_died|wm_finish_activity|wm_destroy_activity|wm_task_to_front|has died|Force stopping|RenderProcessGone|>>> $APP" /tmp/logcat.txt | grep -aE "owambefit|sandboxed_process|launcher|FATAL|Fatal" | cut -c1-260 | tail -80
grep -aqE "Process: $APP|>>> $APP" /tmp/logcat.txt && { echo "FAIL the app crashed"; FAILED=1; }
adb emu kill >/dev/null 2>&1
exit $FAILED

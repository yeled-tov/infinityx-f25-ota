#!/bin/bash
# An Android emulator the size of the F25 on a GitHub runner, with a system partition that can be written.
#   emulator.sh start      installs, starts and waits until it is up (as root)
#   emulator.sh writable   opens the system partition (restarts)
#   emulator.sh up         waits until it is up after a restart
set -uo pipefail
export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH
IMAGE=${F25_IMAGE:-"system-images;android-36;google_apis;x86_64"}
LOG=${RUNNER_TEMP:-/tmp}/emulator.log

up() {
    for i in $(seq 1 120); do
        [ "$(timeout 5 adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ] && {
            timeout 20 adb root > /dev/null 2>&1; sleep 2; timeout 30 adb wait-for-device; echo "up after $((i * 2)) s"; return 0; }
        pgrep -f qemu-system > /dev/null || [ "$i" -lt 8 ] || { echo "the emulator is gone:"; tail -40 "$LOG"; return 1; }
        sleep 2
    done
    echo "it does not start:"; tail -40 "$LOG"; timeout 10 adb devices; return 1
}

case "$1" in
    start)
        echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules > /dev/null
        sudo udevadm control --reload-rules; sudo udevadm trigger --name-match=kvm; sleep 1; ls -l /dev/kvm; df -h / | tail -1
        (yes || true) 2> /dev/null | sdkmanager "$IMAGE" emulator platform-tools > /dev/null
        export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p "$ANDROID_AVD_HOME"
        echo no | avdmanager create avd -n f25 -k "$IMAGE" --force > /dev/null || exit 1
        C=$ANDROID_AVD_HOME/f25.avd/config.ini
        for kv in hw.lcd.width=640 hw.lcd.height=960 hw.lcd.density=240 hw.keyboard=yes hw.ramSize=4096 hw.cpu.ncore=4 disk.dataPartition.size=6G; do
            sed -i "/^${kv%%=*} *=/d" "$C"; echo "$kv" >> "$C"
        done
        nohup "$ANDROID_HOME/emulator/emulator" -avd f25 -writable-system -no-window -no-audio -no-boot-anim -no-snapshot \
            -no-metrics -gpu swiftshader_indirect > "$LOG" 2>&1 &
        up ;;
    writable)
        timeout 60 adb remount; timeout 20 adb reboot; sleep 6; up && timeout 60 adb remount && adb shell 'touch /system/.w && rm /system/.w && echo the system can be written' ;;
    up) up ;;
esac

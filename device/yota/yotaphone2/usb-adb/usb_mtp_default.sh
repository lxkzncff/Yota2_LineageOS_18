#!/system/bin/sh
# Legacy UsbHandler resets USB to adb on boot. After boot_completed switch to
# MTP; UsbDeviceManager adds ADB back automatically when adb_enabled=1.
i=0
while [ "$i" -lt 15 ]; do
    if service list 2>/dev/null | grep -q 'usb: \['; then
        break
    fi
    sleep 1
    i=$((i+1))
done
sleep 1
n=0
while [ "$n" -lt 5 ]; do
    svc usb setFunctions mtp
    sleep 1
    case "$(getprop sys.usb.state)" in
        *mtp*) exit 0 ;;
    esac
    n=$((n+1))
done

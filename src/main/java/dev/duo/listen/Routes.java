package dev.duo.listen;

import static android.media.AudioDeviceInfo.*;

final class Routes {
    static String label(int type, boolean speaker) {
        switch(type) {
            case TYPE_BUILTIN_SPEAKER: return speaker ? "Встроенный динамик" : null;
            case TYPE_BLUETOOTH_A2DP: return "Bluetooth A2DP";
            case TYPE_BLE_HEADSET: return "Наушники LE Audio";
            case TYPE_BLE_SPEAKER: return "Колонка LE Audio";
            case TYPE_WIRED_HEADSET: return "Проводная гарнитура";
            case TYPE_WIRED_HEADPHONES: return "Проводные наушники";
            case TYPE_USB_HEADSET: return "USB-гарнитура";
            case TYPE_USB_DEVICE: return "USB-аудио";
            case TYPE_USB_ACCESSORY: return "USB-аксессуар";
            case TYPE_LINE_ANALOG: return "Линейный выход";
            case TYPE_LINE_DIGITAL: return "Цифровой выход";
            case TYPE_HDMI: return "HDMI";
            case TYPE_HDMI_ARC: return "HDMI ARC";
            case TYPE_HDMI_EARC: return "HDMI eARC";
            case TYPE_HEARING_AID: return "Слуховой аппарат";
            default: return null;
        }
    }

    static boolean wiredBluetooth(int wired, int radio) {
        return (radio==TYPE_BLUETOOTH_A2DP || radio==TYPE_BLE_HEADSET) &&
            (wired==TYPE_WIRED_HEADPHONES || wired==TYPE_WIRED_HEADSET ||
             wired==TYPE_USB_DEVICE || wired==TYPE_USB_HEADSET ||
             wired==TYPE_USB_ACCESSORY || wired==TYPE_LINE_ANALOG);
    }

    // Blocks of 10 ms. First wired, then Bluetooth, then both.
    static boolean audible(boolean wired, int block) {
        return block>=0 && block<360 && (block>=240 || wired == (block<120));
    }

    static boolean valid(int a, int b, int actualA, int actualB) {
        return a>0 && b>0 && a!=b && a==actualA && b==actualB;
    }
}

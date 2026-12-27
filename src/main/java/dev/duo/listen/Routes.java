package dev.duo.listen;

import static android.media.AudioDeviceInfo.*;
import java.util.*;

final class Routes {
    static List<String> nodes(Map<String,String> peers,String main,String target,Set<String> active){
        List<String> keys=new ArrayList<>(peers.keySet());
        Collections.sort(keys);
        Set<String> order=new LinkedHashSet<>();
        if(peers.containsKey(main))order.add(main);
        for(String k:keys)if(active.contains(k))order.add(k);
        if(peers.containsKey(target))order.add(target);
        order.addAll(keys);
        List<String> out=new ArrayList<>(order);
        while(out.size()<2)out.add("");
        return new ArrayList<>(out.subList(0,2));
    }
    // Heuristics for user-facing OS panels, not a Huawei API or a pairing command.
    static int panelRank(String simple,String label){
        if(simple==null || label==null)return 0;
        switch(simple){
            case "SuperDeviceActivity": case "SuperDeviceMainActivity":
            case "SuperDevicePanelActivity": case "DevicePlusActivity":
            case "DevicePlusMainActivity": return 1;
            case "AudioSharingActivity": case "AudioShareActivity":
            case "AudioProjectionActivity": return 2;
            case "MainActivity": case "PanelActivity": case "ControlCenterActivity":
                switch(label.trim().toLowerCase(Locale.ROOT)){
                    case "суперустройство": case "super device": case "device+": case "超级终端":return 3;
                    case "трансляция аудио": case "audio sharing": case "音频共享":return 4;
                }
        }
        return 0;
    }
    // The public router does not expose a Bluetooth address. Reject ambiguous names.
    static String uniqueId(Map<String,String> names,String name) {
        if(name==null || name.trim().isEmpty())return null;
        String result=null;
        for(Map.Entry<String,String> entry:names.entrySet()){
            if(!entry.getValue().trim().equalsIgnoreCase(name.trim()))continue;
            if(result!=null)return null;
            result=entry.getKey();
        }
        return result;
    }

    static String addable(String key,Map<String,String> devices,Map<String,String> routes,
            Set<String> selected,Set<String> selectable) {
        String name=devices.get(key);
        if(name==null || !key.equals(uniqueId(devices,name)) || selected.size()!=1)return null;
        String id=uniqueId(routes,name);
        return id!=null && !selected.contains(id) && selectable.contains(id)?id:null;
    }

    static boolean grouped(Set<String> selected,String primary,String target) {
        return primary!=null && target!=null && !primary.equals(target)
            && selected.contains(primary) && selected.contains(target);
    }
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

    static boolean secondary(int type) {
        return bluetooth(type) || wiredBluetooth(type,TYPE_BLUETOOTH_A2DP);
    }

    static boolean pairAvailable(String main,String chosen,Set<String> connected) {
        return connected.size()==2 && playingPair(main,chosen,connected);
    }

    static boolean canAddPeer(String main,String chosen,Set<String> peers,Set<String> playing){
        return main!=null && chosen!=null && !main.equals(chosen) && peers.contains(main) &&
            peers.contains(chosen) && playing.size()==1 && playing.contains(main);
    }

    static boolean playingPair(String main,String chosen,Set<String> playing) {
        return main!=null && chosen!=null && !main.equals(chosen) &&
            playing.contains(main) && playing.contains(chosen);
    }

    // A connected profile alone does not identify the active headset.
    static String playingMain(Set<String> streams,String second) {
        if(streams.size()==1)return streams.iterator().next();
        if(streams.size()==2 && streams.contains(second))
            for(String key:streams)if(!key.equals(second))return key;
        return "";
    }

    static short[] testSignal() {
        // Two soft pulses with smooth edges, 2.5 seconds of mono PCM at 48 kHz.
        short[] pcm=new short[120000];
        for(int i=0;i<pcm.length;i++){
            int t=i%60000;
            double ramp=Math.max(0,Math.min(1,Math.min(t,52800-t)/2400.0));
            pcm[i]=(short)(1200*ramp*Math.sin(2*Math.PI*440*i/48000));
        }
        return pcm;
    }

    static String delta(int before,int after) {
        return (before<0?"—":String.valueOf(before))+" → "+(after<0?"—":String.valueOf(after));
    }

    static String observation(int streams,int selected,boolean group,boolean addable,boolean transfer) {
        if(streams>=2)return "Bluetooth сообщает о двух или более потоках A2DP.";
        if(group || selected>1)return "Система показывает группу или несколько маршрутов. Два потока A2DP не подтверждены.";
        if(addable)return "Второе устройство можно запросить на главном экране.";
        if(transfer)return "Для выбранной пары доступно только переключение.";
        if(streams<0)return "Нет данных A2DP. Проверьте Bluetooth и доступ к устройствам.";
        return streams==1?"Виден один поток A2DP.":"Запустите воспроизведение и повторите замер.";
    }

    static String redact(String text) {
        return text.replaceAll("(?i)(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}","[адрес скрыт]");
    }

    static boolean bluetooth(int type) {
        return type==TYPE_BLUETOOTH_A2DP || type==TYPE_BLE_HEADSET ||
            type==TYPE_BLE_SPEAKER || type==TYPE_HEARING_AID;
    }

    static String key(String address,int port) {
        if(address==null || address.isEmpty() || address.equals("02:00:00:00:00:00") ||
           address.equals("00:00:00:00:00:00")) return "port:"+port;
        return address.toUpperCase(java.util.Locale.ROOT);
    }

    static boolean matchesSelection(int main,int target,int active,String selected,String current) {
        return main>0 && main==active && target>0 && main!=target &&
            selected!=null && !selected.isEmpty() && selected.equals(current);
    }

    static boolean valid(int a, int b, int actualA, int actualB) {
        return a>0 && b>0 && a!=b && a==actualA && b==actualB;
    }
}

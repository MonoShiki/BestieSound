package dev.duo.listen;
import static android.media.AudioDeviceInfo.*;
import java.util.*;

public class RoutesTest {
    private static int checks;
    private static void check(boolean ok,String name){
        if(!ok) throw new AssertionError(name);
        checks++;
    }
    public static void main(String[] args) {
        int[] types={TYPE_BLUETOOTH_A2DP, TYPE_BLE_HEADSET, TYPE_BLE_SPEAKER,
            TYPE_WIRED_HEADSET, TYPE_WIRED_HEADPHONES, TYPE_USB_HEADSET, TYPE_USB_DEVICE,
            TYPE_USB_ACCESSORY, TYPE_LINE_ANALOG, TYPE_LINE_DIGITAL, TYPE_HDMI,
            TYPE_HDMI_ARC, TYPE_HDMI_EARC, TYPE_HEARING_AID, TYPE_BUILTIN_SPEAKER};
        Set<String> names=new HashSet<>();
        for(int type:types){
            String name=Routes.label(type,true);
            check(name!=null && names.add(name),"Missing or duplicate label "+type);
            check((Routes.label(type,false)!=null)==(type!=TYPE_BUILTIN_SPEAKER),"Speaker opt-in "+type);
        }
        for(int t:new int[]{TYPE_BUILTIN_EARPIECE,TYPE_TELEPHONY,TYPE_BLUETOOTH_SCO,TYPE_BUILTIN_MIC,
                TYPE_REMOTE_SUBMIX,TYPE_UNKNOWN,TYPE_BLE_BROADCAST,999})
            check(Routes.label(t,true)==null,"Unexpected route "+t);
        check(Routes.valid(21,22,21,22),"Distinct ports");
        check(Routes.valid(22,21,22,21),"Reversed selection");
        check(!Routes.valid(21,22,22,21),"Unexpected swap");
        check(!Routes.valid(21,22,21,21),"Both on default");
        check(!Routes.valid(21,22,22,22),"Both on copy");
        check(!Routes.valid(21,21,21,21),"Duplicate selection");
        check(!Routes.valid(21,22,-1,22),"Default lost");
        check(!Routes.valid(21,22,21,-1),"Copy lost");
        check(!Routes.valid(21,22,21,23),"Device replaced");
        check(!Routes.valid(-1,22,-1,22),"Invalid ID");
        for(int cable:new int[]{TYPE_WIRED_HEADPHONES,TYPE_WIRED_HEADSET,TYPE_USB_DEVICE,
                TYPE_USB_HEADSET,TYPE_USB_ACCESSORY,TYPE_LINE_ANALOG})
            for(int radio:new int[]{TYPE_BLUETOOTH_A2DP,TYPE_BLE_HEADSET}) {
                check(Routes.wiredBluetooth(cable,radio),"Cable and radio");
                check(!Routes.wiredBluetooth(radio,cable),"Reversed roles");
            }
        check(!Routes.wiredBluetooth(TYPE_USB_DEVICE,TYPE_BLUETOOTH_SCO),"No call channel");
        check(!Routes.wiredBluetooth(TYPE_BUILTIN_SPEAKER,TYPE_BLUETOOTH_A2DP),"No speaker");
        check(Routes.other(21,22,21)==22,"Default first");
        check(Routes.other(21,22,22)==21,"Default second");
        check(Routes.other(21,22,23)==-1,"Unexpected default");
        check(Routes.other(21,21,21)==-1,"Single route");
        check(Routes.other(-1,22,22)==-1,"Missing route");
        check(Routes.other(21,22,-1)==-1,"Pending default");
        System.out.println("PASS: "+checks+" checks, "+names.size()+" recognized output types");
    }
}

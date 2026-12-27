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
        check(Routes.panelRank("SuperDeviceActivity","")==1,"Super Device");
        check(Routes.panelRank("AudioSharingActivity","")==2,"Audio Sharing");
        check(Routes.panelRank("MainActivity","Суперустройство")==3,"Russian label");
        check(Routes.panelRank("PanelActivity","超级终端")==3,"Chinese label");
        check(Routes.panelRank("MainActivity","Settings")==0,"Unrelated main screen");
        check(Routes.panelRank("UnpairActivity","Super Device")==0,"Reject unrelated action");
        check(Routes.panelRank("SuperDeviceResetActivity","")==0,"No partial class match");
        Map<String,String> map=Map.of("b","Clip","a","Buds","c","Third");
        check(Routes.nodes(map,"b","a",Set.of()).equals(List.of("b","a")),"Keep primary");
        check(Routes.nodes(map,"","c",Set.of("b")).equals(List.of("b","c")),"Playing first");
        check(Routes.nodes(map,"","c",Set.of("a","b")).equals(List.of("a","b")),"Active pair");
        check(Routes.nodes(Map.of(),"","",Set.of()).equals(List.of("","")),"Empty placeholders");
        check(Routes.nodes(Map.of("a","A"),"a","a",Set.of()).equals(List.of("a","")),"No duplicates");
        Set<String> peers=Set.of("one","two");
        check(Routes.canAddPeer("one","two",peers,Set.of("one")),"Active peer plus connected target");
        check(!Routes.canAddPeer("one","two",peers,Set.of()),"No active headset");
        check(!Routes.canAddPeer("one","two",peers,peers),"Already playing");
        check(!Routes.canAddPeer("one","one",peers,Set.of("one")),"Same headset");
        check(!Routes.canAddPeer("one","two",peers,Set.of("two")),"Unexpected primary");
        check(!Routes.canAddPeer("one","lost",peers,Set.of("one")),"Disconnected target");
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
        check(Routes.matchesSelection(21,22,21,"B","B"),"Chosen second");
        check(!Routes.matchesSelection(21,22,22,"B","B"),"No silent swap");
        check(!Routes.matchesSelection(21,22,23,"B","B"),"Changed default");
        check(!Routes.matchesSelection(21,21,21,"B","B"),"Duplicate");
        check(!Routes.matchesSelection(21,22,21,"B","C"),"Reused port");
        check(!Routes.matchesSelection(21,-1,21,"B","B"),"No output");
        check(!Routes.matchesSelection(-1,22,-1,"B","B"),"No primary");
        check(!Routes.matchesSelection(21,22,21,"",""),"No choice");
        check(Routes.key("ab:cd",2).equals(Routes.key("AB:CD",3)),"Address identity");
        check(!Routes.key("",2).equals(Routes.key("",3)),"Hidden addresses");
        check(!Routes.key("02:00:00:00:00:00",2).equals(Routes.key("",3)),"Redacted address");
        check(Routes.bluetooth(TYPE_BLUETOOTH_A2DP),"A2DP");
        check(Routes.bluetooth(TYPE_BLE_HEADSET),"LE headset");
        check(Routes.bluetooth(TYPE_BLE_SPEAKER),"LE speaker");
        check(!Routes.bluetooth(TYPE_WIRED_HEADSET),"Wired is primary only");
        Map<String,String> devices=Map.of("b","FreeBuds Pro","c","Redmi");
        Map<String,String> routes=Map.of("a1","FreeClip 2","b1","FreeBuds Pro","c1","Redmi");
        Set<String> selected=Set.of("a1"), add=Set.of("b1");
        check("b1".equals(Routes.addable("b",devices,routes,selected,add)),"Add chosen route");
        check(Routes.addable("c",devices,routes,selected,add)==null,"Transfer only");
        check(Routes.addable("b",devices,routes,selected,Set.of())==null,"No selectable route");
        check(Routes.addable("b",devices,routes,Set.of("b1"),add)==null,"Already active");
        check(Routes.addable("b",devices,routes,Set.of(),add)==null,"No active route");
        check(Routes.addable("b",devices,routes,Set.of("a1","c1"),add)==null,"Existing group");
        check(Routes.addable("b",Map.of("b","Redmi","c","redmi"),routes,selected,Set.of("c1"))==null,"Ambiguous accessory");
        check(Routes.addable("b",devices,Map.of("b1","FreeBuds Pro","b2","freebuds pro "),selected,add)==null,"Ambiguous system route");
        check(Routes.addable("gone",devices,routes,selected,add)==null,"Disconnected device");
        check(Routes.grouped(Set.of("a1","b1"),"a1","b1"),"Confirmed both");
        check(!Routes.grouped(Set.of("b1"),"a1","b1"),"Switch is not a group");
        check(!Routes.grouped(Set.of("a1"),"a1","b1"),"No confirmation");
        check(!Routes.grouped(Set.of("a1","c1"),"a1","b1"),"Wrong group");
        check(!Routes.grouped(Set.of("a1"),"a1","a1"),"Repeated route");
        check(Routes.secondary(TYPE_WIRED_HEADPHONES),"Jack secondary");
        check(Routes.secondary(TYPE_USB_HEADSET),"USB secondary");
        check(Routes.secondary(TYPE_BLUETOOTH_A2DP),"A2DP secondary");
        check(!Routes.secondary(TYPE_BUILTIN_SPEAKER),"No speaker leak");
        check(!Routes.secondary(TYPE_BLUETOOTH_SCO),"No SCO");
        check(Routes.playingPair("a","b",Set.of("a","b")),"Both A2DP streams");
        check(!Routes.playingPair("a","b",Set.of("b")),"Switched");
        check(!Routes.playingPair("a","b",Set.of("a","c")),"Wrong pair");
        check(!Routes.playingPair("a","a",Set.of("a")),"Same sink");
        String left="03:00:00:00:00:00",right="04:00:00:00:00:00";
        check(Routes.pairAvailable(left,right,Set.of(left,right)),"Same suffix");
        check(!Routes.pairAvailable(left,right,Set.of(left,"05:00:00:00:00:00")),"Wrong address");
        check(!Routes.pairAvailable(left,right,Set.of(left,right,"other")),"Third device");
        check(!Routes.pairAvailable(left,left,Set.of(left,right)),"Same device");
        check(Routes.delta(-1,2).equals("— → 2"),"Unknown before");
        check(Routes.delta(1,0).equals("1 → 0"),"Stopped playback");
        check(Routes.observation(2,1,false,false,true).contains("двух или более"),"Two streams on one port");
        check(Routes.observation(1,2,false,false,false).contains("не подтверждены"),"Group alone");
        check(Routes.observation(-1,1,true,false,false).contains("не подтверждены"),"Virtual group");
        check(Routes.observation(1,1,false,true,true).contains("запросить"),"Selectable preferred");
        check(Routes.observation(1,1,false,false,true).contains("переключение"),"Transfer only");
        check(Routes.observation(-1,-1,false,false,false).contains("Нет данных"),"Unavailable");
        check(Routes.observation(0,1,false,false,false).contains("Запустите"),"Idle");
        check(Routes.redact("A ab:CD:ef:12:34:56 F0-00-00-00-00-01").equals("A [адрес скрыт] [адрес скрыт]"),"Redact addresses");
        check(Routes.playingMain(Set.of(),right).isEmpty(),"Idle profiles are not active");
        check(Routes.playingMain(Set.of(left),right).equals(left),"Profile without port");
        check(Routes.playingMain(Set.of(right),right).equals(right),"Chosen device now primary");
        check(Routes.playingMain(Set.of(left,right),right).equals(left),"Both playing");
        check(Routes.playingMain(Set.of(left,right),"").isEmpty(),"No guessed order");
        check(Routes.playingMain(Set.of(left,right,"other"),right).isEmpty(),"Three streams");
        short[] signal=Routes.testSignal();
        int peak=0;
        for(short value:signal)peak=Math.max(peak,Math.abs((int)value));
        check(signal.length==120000 && peak>1000 && peak<=1200,"Quiet test signal");
        check(signal[0]==0 && signal[59999]==0 && signal[119999]==0,"Silent pulse boundaries");
        System.out.println("PASS: "+checks+" checks, "+names.size()+" recognized output types");
    }
}

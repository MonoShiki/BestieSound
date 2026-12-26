package dev.duo.listen;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.util.*;

/** Public MediaRouter2 API only. Never transfer playback or silently replace a target. */
final class SystemGroup {
    private final Map<String,String> names=new LinkedHashMap<>();
    private final Map<String,String> kinds=new HashMap<>();
    private final Set<String> selected=new LinkedHashSet<>(), add=new LinkedHashSet<>(),
        transfer=new LinkedHashSet<>(), remove=new LinkedHashSet<>();
    private Bridge bridge;
    private final Map<String,String> volumes=new LinkedHashMap<>();
    private boolean hasGroup;
    boolean available(){return bridge!=null && problem.isEmpty();}
    int count(){return available()?selected.size():-1;}
    boolean groupedRoute(){return available() && hasGroup;}
    String levels(){return volumes.isEmpty()?"нет данных":android.text.TextUtils.join(", ",volumes.values());}
    boolean showOutputs(){
        if(!available() || Build.VERSION.SDK_INT<34)return false;
        try{return bridge.router.showSystemOutputSwitcher();}
        catch(RuntimeException e){return false;}
    }
    private String original,target;
    private String error="",problem="";
    private boolean stopping;
    private long deadline;

    void open(Context context){
        if(Build.VERSION.SDK_INT<30){problem="Требуется Android 11 или новее";return;}
        if(bridge!=null)return;
        try{bridge=new Bridge(context);read();}
        catch(RuntimeException e){problem="Системный контроллер недоступен";}
    }
    void close(){
        if(bridge!=null)try{bridge.close();}catch(RuntimeException ignored){}
        bridge=null;
    }
    void read(){
        if(bridge==null)return;
        volumes.clear();hasGroup=false;names.clear();kinds.clear();selected.clear();add.clear();transfer.clear();remove.clear();
        try{
            bridge.read(this);problem="";
        }catch(RuntimeException e){problem="Не удалось прочитать маршруты";add.clear();return;}
        if(target==null)return;
        if(stopping && !selected.contains(target)){clear();return;}
        if(!stopping && active()){if(deadline>0)error="";deadline=0;return;}
        if(deadline==0){clear();return;}
        if(SystemClock.elapsedRealtime()>=deadline){
            boolean stopFailed=stopping;
            deadline=0;stopping=false;
            error=stopFailed?"Отключите общий звук в панели Android.":"Android не подтвердил два выхода. Проверьте выбор устройств.";
            if(!stopFailed && selected.contains(target) && !selected.contains(original))
                error="Android переключил звук вместо добавления устройства.";
            if(!stopFailed){target=null;original=null;}
        }
    }
    private void clear(){target=null;original=null;deadline=0;stopping=false;error="";}
    void reset(){if(!active()&&!waiting())clear();}
    boolean waiting(){return deadline>0;}
    boolean active(){return Routes.grouped(selected,original,target);}
    String mainName(){return names.get(original);}
    String error(){return error;}
    String candidate(String key,Map<String,String> devices){
        return bridge==null || !problem.isEmpty()?null:Routes.addable(key,devices,names,selected,add);
    }
    boolean switchOnly(String key,Map<String,String> devices){
        String id=Routes.uniqueId(names,devices.get(key));
        return id!=null && transfer.contains(id) && !add.contains(id);
    }
    void start(String key,Map<String,String> devices){
        read();
        String id=candidate(key,devices);
        if(id==null){error="Устройство больше нельзя добавить.";return;}
        original=selected.iterator().next();target=id;stopping=false;error="";
        deadline=SystemClock.elapsedRealtime()+12000;
        try{bridge.change(id,true);}
        catch(RuntimeException e){clear();error="Android отклонил добавление устройства.";}
    }
    void stop(){
        read();
        if(!active())return;
        if(!remove.contains(target)){error="Отключите общий звук в панели Android.";return;}
        stopping=true;deadline=SystemClock.elapsedRealtime()+10000;
        try{bridge.change(target,false);}
        catch(RuntimeException e){deadline=0;stopping=false;error="Отключите общий звук в панели Android.";}
    }
    void save(Bundle b){
        b.putString("groupPrimary",original);b.putString("groupTarget",target);
        b.putBoolean("stopping",stopping);b.putLong("deadline",deadline);
    }
    void restore(Bundle b){
        original=b.getString("groupPrimary");target=b.getString("groupTarget");
        stopping=b.getBoolean("stopping");deadline=b.getLong("deadline");
    }
    private String describe(Set<String> ids){
        List<String> list=new ArrayList<>();
        for(String id:ids)list.add(names.get(id)+kinds.getOrDefault(id,""));
        return list.isEmpty()?"нет":android.text.TextUtils.join(", ",list);
    }
    String report(){
        if(!available())return problem.isEmpty()?"MediaRouter2 недоступен":problem;
        return "Активны: "+describe(selected)+
            "\nМожно добавить: "+describe(add)+"\nМожно переключить: "+(Build.VERSION.SDK_INT>=35?describe(transfer):"нет данных")+
            "\nМожно отключить: "+describe(remove)+(error.isEmpty()?"":"\n"+error);
    }

    // Isolate API 30 types from class loading on Android 10.
    private static final class Bridge {
        final MediaRouter2 router;
        final MediaRouter2.RouteCallback callback=new MediaRouter2.RouteCallback(){};
        Bridge(Context c){
            router=MediaRouter2.getInstance(c);
            RouteDiscoveryPreference pref=new RouteDiscoveryPreference.Builder(
                Collections.singletonList(MediaRoute2Info.FEATURE_LIVE_AUDIO),false).build();
            router.registerRouteCallback(c.getMainExecutor(),callback,pref);
        }
        void close(){router.unregisterRouteCallback(callback);}
        void read(SystemGroup group){
            MediaRouter2.RoutingController c=router.getSystemController();
            collect(group,c.getSelectedRoutes(),group.selected);
            collect(group,c.getSelectableRoutes(),group.add);
            if(Build.VERSION.SDK_INT>=35)collect(group,c.getTransferableRoutes(),group.transfer);
            collect(group,c.getDeselectableRoutes(),group.remove);
        }
        void collect(SystemGroup group,List<MediaRoute2Info> routes,Set<String> ids){
            for(MediaRoute2Info r:routes){
                if(!r.isSystemRoute())continue;
                // getType() is public only from API 34. Older routers still provide
                // route IDs, names and the controller's explicit selectable list.
                int type=Build.VERSION.SDK_INT>=34?r.getType():-1;
                if(ids==group.selected){
                    if(type==MediaRoute2Info.TYPE_GROUP){
                        group.hasGroup=true;
                        group.kinds.put(r.getId()," (группа)");
                    }
                    String level=r.getVolumeHandling()==MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE?
                        r.getVolume()+"/"+r.getVolumeMax():"фиксированная";
                    group.volumes.put(r.getId(),r.getName()+" · "+level);
                }
                if(type!=-1 && ids!=group.selected && ids!=group.remove &&
                    type!=MediaRoute2Info.TYPE_BLE_HEADSET &&
                    type!=MediaRoute2Info.TYPE_BLUETOOTH_A2DP &&
                    type!=MediaRoute2Info.TYPE_HEARING_AID)continue;
                ids.add(r.getId());
                group.names.put(r.getId(),r.getName().toString());
                if(type==MediaRoute2Info.TYPE_BLE_HEADSET)group.kinds.put(r.getId()," (LE Audio)");
                if(type==MediaRoute2Info.TYPE_BLUETOOTH_A2DP)group.kinds.put(r.getId()," (A2DP)");
            }
        }
        void change(String id,boolean adding){
            MediaRouter2.RoutingController c=router.getSystemController();
            for(MediaRoute2Info r:adding?c.getSelectableRoutes():c.getDeselectableRoutes()){
                if(!r.getId().equals(id))continue;
                if(adding)c.selectRoute(r);else c.deselectRoute(r);
                return;
            }
            throw new IllegalStateException("Route lost");
        }
    }
}

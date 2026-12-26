package com.android.bluetooth.dualaudio;

import android.bluetooth.BluetoothDevice;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import com.android.bluetooth.a2dp.A2dpService;
import java.util.List;

// Replacement for the coordinator in the pinned HamelinPorts Bluetooth tree.
// One owner, one primary and one secondary. Never restore a session at boot.
public final class DualAudioCoordinator {
    private static final String ACTION="dev.duo.listen.DUAL_V1";
    private static final String CERT="ea763e34fb02c220b009a1c5906f208486ac3d1e5a7861249f8802f8bd7d8b02";
    private static final DualAudioCoordinator INSTANCE=new DualAudioCoordinator();
    public static DualAudioCoordinator getInstance(){return INSTANCE;}
    private final Handler main=new Handler(Looper.getMainLooper());
    private final DualAudioNativeInterface bridge=DualAudioNativeInterface.getInstance();
    private A2dpService service;
    private Session live;
    private final class Session implements IBinder.DeathRecipient,Runnable {
        final IBinder owner;
        final BluetoothDevice primary,secondary;
        final ResultReceiver result;
        Session(IBinder token,BluetoothDevice a,BluetoothDevice b,ResultReceiver reply){
            owner=token; primary=a; secondary=b; result=reply;
        }
        public void binderDied(){main.post(()->{if(live==this)stop();});}
        public void run(){
            if(live!=this)return;
            if(!owner.isBinderAlive() || !valid(primary,secondary)){stop();return;}
            main.postDelayed(this,1000);
        }
    }

    private boolean valid(BluetoothDevice a,BluetoothDevice b){
        List<BluetoothDevice> peers=service.getConnectedDevices();
        return a!=null && b!=null && !a.equals(b) && a.equals(service.getActiveDevice())
            && peers.size()==2 && peers.contains(a) && peers.contains(b);
    }

    private void stop(){
        Session s=live;
        if(s==null)return;
        live=null;
        main.removeCallbacks(s);
        s.owner.unlinkToDeath(s,0);
        boolean stopped=bridge.forceStopSecondaryPeer(s.secondary);
        s.result.send(stopped?2:5,null);
    }

    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context ctx,Intent i){
            String pkg=getSentFromPackage();
            if(!ACTION.equals(i.getAction()) || !("dev.duo.listen".equals(pkg)
                    || "dev.duo.listen.root".equals(pkg)))return;
            PackageManager pm=ctx.getPackageManager();
            try{
                if(pm.getPackageUid(pkg,0)!=getSentFromUid())return;
            }catch(PackageManager.NameNotFoundException e){return;}
            byte[] digest=new byte[32];
            for(int j=0;j<digest.length;j++)digest[j]=(byte)Integer.parseInt(CERT.substring(j*2,j*2+2),16);
            if(!pm.hasSigningCertificate(pkg,digest,PackageManager.CERT_INPUT_SHA256))return;
            Bundle data=i.getExtras();
            if(data==null)return;
            IBinder token=data.getBinder("owner");
            if(token==null)return;
            if(i.getBooleanExtra("stop",false)){
                if(live!=null && token.equals(live.owner))stop();
                return;
            }
            ResultReceiver reply=data.getParcelable("reply",ResultReceiver.class);
            if(reply==null)return;
            BluetoothDevice a=service.getActiveDevice(),b=null;
            for(BluetoothDevice d:service.getConnectedDevices()){
                if(d.getAddress().equals(i.getStringExtra("second")))b=d;
            }
            if(live!=null || !valid(a,b) || !a.getAddress().equals(i.getStringExtra("first"))
                    || SystemClock.elapsedRealtime()>i.getLongExtra("until",0)){
                reply.send(3,null);return;
            }
            if(!bridge.isEnabled() || !bridge.isPeerInOpenState(b)){reply.send(4,null);return;}
            Session s=new Session(token,a,b,reply);
            try{token.linkToDeath(s,0);}catch(RemoteException e){return;}
            if(!bridge.forceStartSecondaryPeer(b)){
                token.unlinkToDeath(s,0);reply.send(4,null);return;
            }
            live=s;
            reply.send(1,null);
            s.run();
        }
    };

    public void attachContext(Context context){
        if(service!=null)detach();
        service=(A2dpService)context;
        service.registerReceiver(receiver,new IntentFilter(ACTION),
            android.Manifest.permission.BLUETOOTH_CONNECT,main,Context.RECEIVER_EXPORTED);
    }

    public void detach(){
        if(service!=null)service.unregisterReceiver(receiver);
        stop();
        service=null;
    }

    public void onActiveDeviceChanged(BluetoothDevice from,BluetoothDevice to){
        main.post(()->{if(live!=null && !live.primary.equals(to))stop();});
    }
    // Preserve ABI for existing AVRCP callbacks. Volume remains system-managed.
    public void recordPeerVolume(BluetoothDevice d,int volume){}
    public void onAvrcpPeerVolume(byte[] address,int volume){}
}


package dev.duo.listen;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import java.util.*;

public class Relay extends Service {
    static volatile String status = "Готов к проверке";
    static volatile boolean running;
    static volatile float gain = .55f;
    private volatile boolean closing;
    private MediaProjection projection;
    private Thread worker;

    static List<AudioDeviceInfo> outputs(Context c, boolean speaker) {
        List<AudioDeviceInfo> result = new ArrayList<>();
        for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (Routes.label(d.getType(),speaker)!=null) result.add(d);
        }
        return result;
    }

    static AudioTrack track(AudioDeviceInfo target) {
        AudioTrack t = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(Math.max(19200, AudioTrack.getMinBufferSize(48000,
                AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT))).build();
        if (target!=null && !t.setPreferredDevice(target)) {
            t.release();
            throw new IllegalStateException("Android отклонил выбор выхода");
        }
        return t;
    }

    static int route(AudioTrack t) {
        AudioDeviceInfo d = t.getRoutedDevice();
        return d==null ? -1 : d.getId();
    }

    static void send(AudioTrack t,short[] data,int size) {
        int n=0;
        while(n<size) {
            int k=t.write(data,n,size-n);
            if(k<=0) throw new IllegalStateException("Вывод прерван");
            n+=k;
        }
    }

    public IBinder onBind(Intent i) {return null;}
    public int onStartCommand(Intent i,int flags,int startId) {
        if(i==null || "stop".equals(i.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if(running) return START_NOT_STICKY;
        running=true;
        status="Проверяем выходы…";
        try {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("relay","Передача аудио",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Relay.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
            startForeground(11,new Notification.Builder(this,"relay")
                .setContentTitle("DualSound • передача звука").setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true).addAction(new Notification.Action.Builder(null,"Остановить",stop).build()).build());
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,
                (Intent)i.getParcelableExtra("token"));
            projection.registerCallback(new MediaProjection.Callback(){
                public void onStop(){stopSelf();}
            },new Handler(getMainLooper()));
            worker=new Thread(()->pump(i.getIntExtra("first",-1),i.getIntExtra("second",-1)));
            worker.start();
        } catch(RuntimeException e) {
            status="Не удалось начать захват. Проверьте разрешения.";
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void pump(int first,int second) {
        AudioRecord input=null;
        AudioTrack monitor=null,copy=null;
        try {
            AudioDeviceInfo dest=null;
            for(AudioDeviceInfo d:outputs(this,true)) if(d.getId()==second) dest=d;
            if(dest==null || first==second) throw new IllegalStateException("Второй выход недоступен");
            AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).excludeUid(android.os.Process.myUid()).build();
            input=new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(38400,AudioRecord.getMinBufferSize(48000,AudioFormat.CHANNEL_IN_STEREO,2))).build();
            // The source app already plays on the default route. Probe it with silence.
            monitor=track(null);
            copy=track(dest);
            monitor.play();
            copy.play();
            short[] silence=new short[960], pcm=new short[960];
            for(int n=0;n<35 && !closing;n++){
                send(monitor,silence,960);
                send(copy,silence,960);
            }
            if(!Routes.valid(first,second,route(monitor),route(copy)))
                throw new IllegalStateException("Нет раздельной маршрутизации. Проверьте порядок выходов.");
            input.startRecording();
            long last=0;
            while(!closing) {
                int count=input.read(pcm,0,pcm.length);
                if(count<=0) throw new IllegalStateException("Чтение аудио прервано");
                if(!Routes.valid(first,second,route(monitor),route(copy)))
                    throw new IllegalStateException("Маршрут изменился. Передача остановлена.");
                for(int n=0;n<count;n++) if(Math.abs(pcm[n])>8){last=SystemClock.elapsedRealtime();break;}
                status=last!=0 && SystemClock.elapsedRealtime()-last<1500 ? "Передаём звук на второй выход" : "Нет сигнала. Включите видео с разрешённым захватом.";
                copy.setVolume(gain);
                send(monitor,silence,count);
                send(copy,pcm,count);
            }
        } catch(RuntimeException e) {
            if(!closing) status=e instanceof IllegalStateException && e.getMessage()!=null ?
                e.getMessage() : "Система отклонила передачу звука";
        } finally {
            if(input!=null) input.release();
            if(copy!=null) copy.release();
            if(monitor!=null) monitor.release();
            stopSelf();
        }
    }

    public void onDestroy(){
        closing=true;
        if(projection!=null) projection.stop();
        if(status.startsWith("Передаём")||status.startsWith("Нет сигнала")||status.startsWith("Проверяем"))
            status="Передача остановлена";
        running=false;
        super.onDestroy();
    }
}

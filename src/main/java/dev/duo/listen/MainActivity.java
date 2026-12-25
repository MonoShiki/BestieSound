package dev.duo.listen;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.projection.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private final Handler h=new Handler(Looper.getMainLooper());
    private TextView line,devices;
    private Button start,test,swap;
    private CheckBox speaker;
    private int first=-1,second=-1;
    private volatile boolean testing;
    private volatile boolean cancel;
    private String ids="";
    private static final int MINT=0xff87f5cf, INK=0xff10151c, TEXT=0xfff4f6ff, MUTED=0xffb7c1d0;
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(18));return g;
    }
    private void add(LinearLayout p,View v,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);p.addView(v,lp);
    }
    private TextView label(LinearLayout p,String text,int size,int color,int gap){
        TextView t=new TextView(this);t.setText(text);t.setTextColor(color);t.setTextSize(size);
        t.setLineSpacing(0,1.08f);add(p,t,gap);return t;
    }
    private Button button(LinearLayout p,String title,boolean primary,View.OnClickListener action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextSize(16);
        b.setBackground(bg(primary?MINT:0xff293443));b.setTextColor(primary?INK:TEXT);
        b.setMinHeight(dp(50));b.setOnClickListener(action);add(p,b,10);return b;
    }
    public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(INK);getWindow().setNavigationBarColor(INK);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(INK);
        LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(22);p.setPadding(pad,pad,pad,pad);scroll.addView(p);
        label(p,"DUALSOUND    /    AUDIO",12,MINT,0).setLetterSpacing(.14f);
        label(p,"Слушаем вдвоём",30,TEXT,8).setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label(p,"Подключите наушники или колонки. Основной выход поставьте первым.",15,MUTED,6);
        devices=label(p,"",16,TEXT,18);devices.setBackground(bg(0xff1d2834));
        devices.setPadding(pad,pad,pad,pad);
        button(p,"Настройки Bluetooth",false,v->{
            try{startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));}
            catch(ActivityNotFoundException e){startActivity(new Intent(Settings.ACTION_SETTINGS));}
        });
        speaker=new CheckBox(this);
        speaker.setText("Включить в список встроенный динамик");
        speaker.setTextColor(TEXT);speaker.setMinHeight(dp(44));add(p,speaker,6);
        speaker.setOnCheckedChangeListener((v,checked)->refresh());
        swap=button(p,"Поменять выходы местами",false,v->{
            int id=first;first=second;second=id;ids="";refresh();
        });
        label(p,"Громкость копии",14,MUTED,18);
        SeekBar volume=new SeekBar(this);volume.setMax(100);volume.setProgress(Math.round(Relay.gain*100));
        volume.setMinimumHeight(dp(40));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int n,boolean user){Relay.gain=n/100f;}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });add(p,volume,0);
        line=label(p,"",15,MINT,6);line.setMinLines(2);
        start=button(p,"Начать передачу",true,v->{
            if(Relay.running){stopService(new Intent(this,Relay.class));return;}
            if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0)
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},10);
            else consent();
        });
        test=button(p,"",false,v->tone());
        label(p,"Передача работает в фоне. Android запросит доступ к аудио и трансляции экрана. Приложение использует только звук разрешённых приложений и ничего не сохраняет.",13,MUTED,16);
        label(p,"Экспериментальный режим • Возможна задержка копии. Тест без двух выходов прозвучит на текущем устройстве.",13,MUTED,10);
        setContentView(scroll);
    }
    private void consent(){
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),11);
    }
    public void onRequestPermissionsResult(int code,String[] p,int[] grant){
        super.onRequestPermissionsResult(code,p,grant);
        if(code==10 && grant.length>0 && grant[0]==0) consent();
        else Relay.status="Доступ к аудио не предоставлен";
    }
    protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=11)return;
        if(result!=RESULT_OK || data==null){Relay.status="Передача отменена";return;}
        startForegroundService(new Intent(this,Relay.class).putExtra("token",data)
            .putExtra("first",first).putExtra("second",second));
    }
    private final Runnable tick=new Runnable(){public void run(){refresh();h.postDelayed(this,450);}};
    protected void onResume(){super.onResume();tick.run();}
    protected void onPause(){h.removeCallbacks(tick);cancel=true;super.onPause();}
    private void refresh(){
        List<AudioDeviceInfo> list=Relay.outputs(this,speaker.isChecked());
        String key="out";
        for(AudioDeviceInfo d:list)key+=":"+d.getId();
        if(!key.equals(ids)){
            ids=key;
            if(list.size()==2 && (list.get(1).getId()==first ||
                (list.get(0).getId()!=first && Routes.wiredBluetooth(list.get(1).getType(),list.get(0).getType()))))
                Collections.reverse(list);
            first=list.size()>0?list.get(0).getId():-1;
            second=list.size()==2?list.get(1).getId():-1;
            String text=list.size()>2?"Оставьте два выхода из списка.": "Аудиовыходы   "+list.size()+" / 2";
            for(int i=0;i<list.size();i++){
                AudioDeviceInfo d=list.get(i);
                text+="\n"+(i+1)+"   "+Routes.label(d.getType(),true)+"  ·  #"+d.getId();
                if(d.getType()!=AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)text+="\n"+d.getProductName();
            }
            if(list.isEmpty())text+="\nНет внешних аудиоустройств.";
            else if(list.size()==1)text+="\nНужен второй независимый выход.";
            if(list.size()==2 && (Routes.wiredBluetooth(list.get(0).getType(),list.get(1).getType()) ||
                Routes.wiredBluetooth(list.get(1).getType(),list.get(0).getType())))
                text+="\nТест: кабель → Bluetooth → вместе";
            devices.setText(text);
        }
        boolean active=Relay.running;
        start.setEnabled(active||second!=-1&&!testing);start.setAlpha(start.isEnabled()?1f:.45f);
        start.setText(active?"Остановить передачу":"Начать передачу");
        swap.setVisibility(second!=-1&&!active&&!testing?View.VISIBLE:View.GONE);
        speaker.setEnabled(!active&&!testing);
        test.setEnabled(!active&&!testing);
        test.setText(testing?"Проверяем…":second==-1?"Проверить текущий выход":"Проверить оба выхода");
        line.setText(Relay.status);
    }
    private void tone(){
        List<AudioDeviceInfo> list=Relay.outputs(this,speaker.isChecked());
        final int a=first,b=second;
        if(b!=-1 && (list.size()!=2 || !(list.get(0).getId()==a && list.get(1).getId()==b ||
            list.get(0).getId()==b && list.get(1).getId()==a))){refresh();return;}
        if(b!=-1 && list.get(0).getId()!=a) Collections.reverse(list);
        final boolean mixed=b!=-1 && (Routes.wiredBluetooth(list.get(0).getType(),list.get(1).getType()) ||
            Routes.wiredBluetooth(list.get(1).getType(),list.get(0).getType()));
        testing=true;cancel=false;Relay.status="Проверяем основной выход…";refresh();
        new Thread(()->{
            AudioTrack x=null,y=null;
            try{
                x=Relay.track(null);x.play();
                short[] pcm=new short[960],silence=new short[960];
                int main=a,copy=b;
                if(mixed){
                    for(int i=0;i<55&&!cancel;i++)Relay.send(x,silence,960);
                    if(cancel)return;
                    int detected=Relay.route(x);
                    if(detected==b){
                        main=b;copy=a;Collections.reverse(list);
                        h.post(()->{first=b;second=a;ids="";});
                    }else if(detected!=a){
                        throw new IllegalStateException("Основной выход #"+detected+" вне выбранной пары. Выберите наушники в системе.");
                    }
                }
                if(b!=-1){y=Relay.track(list.get(1));y.play();}
                boolean wiredMain=mixed && Routes.wiredBluetooth(list.get(0).getType(),list.get(1).getType());
                for(int block=-60;block<(mixed?360:170)&&!cancel;block++){
                    if(block>=0 && y!=null){
                        int left=Relay.route(x),right=Relay.route(y);
                        if(!Routes.valid(main,copy,left,right))
                            throw new IllegalStateException("Ожидались #"+main+" и #"+copy+" • Android выбрал #"+left+" и #"+right+". Тест остановлен.");
                    }
                    if(mixed && block>=0)Relay.status=block<120?"1 / 3   Только кабель":block<240?"2 / 3   Только Bluetooth":"3 / 3   Оба выхода";
                    for(int i=0;i<480;i++){
                        int n=(block%50)*480+i;
                        double envelope=block<0||n>=14400?0:Math.min(1,Math.min(n,14400-n)/480.0);
                        pcm[2*i]=pcm[2*i+1]=(short)(2400*envelope*Math.sin(2*Math.PI*440*n/48000));
                    }
                    Relay.send(x,mixed&&!Routes.audible(wiredMain,block)?silence:pcm,960);
                    if(y!=null){
                        y.setVolume(Relay.gain);
                        Relay.send(y,mixed&&!Routes.audible(!wiredMain,block)?silence:pcm,960);
                    }
                }
                Relay.status=cancel?"Тест прерван":y==null?"Сигнал отправлен на текущий выход":"Основной #"+main+" • Копия #"+copy+". В конце слышно в обоих?";
            }catch(RuntimeException e){Relay.status=e.getMessage()==null?"Ошибка вывода":e.getMessage();}
            finally{if(x!=null)x.release();if(y!=null)y.release();testing=false;}
        }).start();
    }
}

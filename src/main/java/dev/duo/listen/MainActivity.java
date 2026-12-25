package dev.duo.listen;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int BG=0xff17181e,PANEL=0xff252630,WHITE=0xfffafaff,
        GREY=0xffb3b5c6,PURPLE=0xff6266ed,LILAC=0xffb0b3ff,MINT=0xff75e4c4;
    private static final String AUDIO=android.Manifest.permission.RECORD_AUDIO;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final TextView[] names=new TextView[2],types=new TextView[2],dots=new TextView[2];
    private Button action;
    private TextView message;
    private PairArt art;
    private int first,second;
    private String previous=null;
    private boolean requested,denied,busy;
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private void add(LinearLayout p,View v,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);p.addView(v,lp);
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private void row(LinearLayout parent,int i){
        LinearLayout row=box(true);
        row.setPadding(dp(16),dp(15),dp(16),dp(15));
        TextView number=text("0"+(i+1),14,LILAC,true);
        number.setBackground(shape(0xff393b5e,14));number.setGravity(Gravity.CENTER);
        row.addView(number,dp(42),dp(42));
        LinearLayout content=box(false);
        content.setPadding(dp(14),0,dp(8),0);
        names[i]=text("",16,WHITE,true);
        names[i].setMaxLines(2);names[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
        types[i]=text("",13,GREY,false);
        add(content,names[i],0);add(content,types[i],3);
        row.addView(content,new LinearLayout.LayoutParams(0,-2,1));
        dots[i]=text("",1,WHITE,false);row.addView(dots[i],dp(9),dp(9));
        add(parent,row,0);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){first=state.getInt("a");second=state.getInt("b");requested=state.getBoolean("requested");}
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);scroll.setFillViewport(true);
        LinearLayout p=box(false);p.setGravity(Gravity.CENTER_HORIZONTAL);
        int side=Math.max(dp(20),(getResources().getDisplayMetrics().widthPixels-dp(510))/2);
        p.setPadding(side,dp(24),side,dp(24));scroll.addView(p);
        LinearLayout top=box(true);
        ImageView logo=new ImageView(this);logo.setImageResource(getApplicationInfo().icon);
        top.addView(logo,dp(36),dp(36));
        TextView brand=text("BestieSound",21,WHITE,true);brand.setPadding(dp(11),0,0,0);top.addView(brand);
        add(p,top,0);
        art=new PairArt();p.addView(art,-1,dp(164));
        TextView title=text("Слушаем вдвоём",27,WHITE,true);title.setGravity(Gravity.CENTER);add(p,title,0);
        message=text("",15,GREY,false);message.setGravity(Gravity.CENTER);message.setMinLines(2);
        message.setPadding(dp(6),0,dp(6),0);add(p,message,8);
        LinearLayout panel=box(false);panel.setBackground(shape(PANEL,22));add(p,panel,22);
        row(panel,0);
        View divider=new View(this);divider.setBackgroundColor(0xff383a46);
        LinearLayout.LayoutParams cut=new LinearLayout.LayoutParams(-1,dp(1));cut.setMargins(dp(72),0,dp(18),0);
        panel.addView(divider,cut);row(panel,1);
        action=new Button(this);action.setAllCaps(false);action.setTextSize(16);action.setTextColor(WHITE);
        action.setTypeface(Typeface.DEFAULT_BOLD);action.setMinHeight(dp(56));action.setElevation(0);
        action.setOnClickListener(v->sync());add(p,action,24);
        setContentView(scroll);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putInt("a",first);out.putInt("b",second);out.putBoolean("requested",requested);
    }

    private List<AudioDeviceInfo> devices(){
        List<AudioDeviceInfo> ds=Relay.outputs(this,false);
        if(ds.size()==2 && Routes.wiredBluetooth(ds.get(1).getType(),ds.get(0).getType()))Collections.reverse(ds);
        return ds;
    }
    private void sync(){
        if(Relay.running){stopService(new Intent(this,Relay.class));return;}
        List<AudioDeviceInfo> ds=devices();
        if(ds.size()!=2){
            try{startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));}
            catch(ActivityNotFoundException e){startActivity(new Intent(Settings.ACTION_SETTINGS));}
            return;
        }
        first=ds.get(0).getId();second=ds.get(1).getId();
        Relay.status="";
        if(checkSelfPermission(AUDIO)==0){consent();return;}
        if(getPreferences(0).getBoolean("asked",false)&&!shouldShowRequestPermissionRationale(AUDIO)){
            denied=true;
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+getPackageName())));
            return;
        }
        requested=true;
        requestPermissions(new String[]{AUDIO},10);
    }
    private void consent(){
        requested=false;denied=false;
        try{startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),11);}
        catch(ActivityNotFoundException e){Relay.status="Захват аудио недоступен на этом устройстве.";}
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] grant){
        super.onRequestPermissionsResult(code,p,grant);
        if(code!=10||!requested)return;
        requested=false;
        if(grant.length==0)return;
        getPreferences(0).edit().putBoolean("asked",true).apply();
        if(grant[0]==0)consent();else denied=true;
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=11)return;
        if(result!=RESULT_OK||data==null){Relay.status="Чтобы делиться звуком, подтвердите системный запрос.";return;}
        List<AudioDeviceInfo> ds=devices();
        if(ds.size()!=2 || Routes.other(first,second,ds.get(0).getId())!=ds.get(1).getId()){
            Relay.status="Устройства изменились. Повторите подключение.";return;
        }
        busy=true;
        try{startForegroundService(new Intent(this,Relay.class).putExtra("token",data)
            .putExtra("first",first).putExtra("second",second));}
        catch(RuntimeException e){busy=false;Relay.status="Не удалось начать передачу. Повторите попытку.";}
        h.postDelayed(()->busy=false,1500);
    }
    private final Runnable tick=new Runnable(){public void run(){refresh();h.postDelayed(this,500);}};
    @Override protected void onResume(){super.onResume();tick.run();}
    @Override protected void onPause(){h.removeCallbacks(tick);super.onPause();}
    private void refresh(){
        List<AudioDeviceInfo> ds=devices();
        boolean running=Relay.running;
        if(running)busy=false;
        if(checkSelfPermission(AUDIO)==0)denied=false;
        String key="";
        for(AudioDeviceInfo d:ds)key+="/"+d.getId()+d.getProductName();
        boolean changed=!key.equals(previous);
        if(changed && previous!=null && !running && !busy) Relay.status="";
        previous=key;
        if(changed)for(int i=0;i<2;i++){
            boolean present=i<ds.size();
            AudioDeviceInfo d=present?ds.get(i):null;
            String name=present?d.getProductName().toString():(i==0?"Первое устройство":"Второе устройство");
            String type=present?Routes.label(d.getType(),false):"Ожидание подключения";
            if(present&&(name.isEmpty()||name.equals(Build.MODEL))){name=type;type="Доступно";}
            names[i].setText(name);names[i].setTextColor(present?WHITE:GREY);types[i].setText(type);
            dots[i].setBackground(shape(present?MINT:0xff666978,6));
        }
        int count=ds.size();
        String hint=Relay.status;
        if(!running){
            if(count==0)hint="Подключите две пары наушников или колонки.";
            else if(count==1)hint="Android даёт один выход. Для второй пары попробуйте кабель или USB-C.";
            else if(count>2)hint="Оставьте подключёнными только два аудиоустройства.";
            else if(denied)hint="Разрешите доступ к микрофону в настройках. Приложение берёт только звук плеера.";
            else if(hint.isEmpty())hint="Оба устройства доступны. Подтвердите запросы Android для передачи звука.";
        }
        if(!hint.contentEquals(message.getText()))message.setText(hint);
        if(message.getCurrentTextColor()!=(running?MINT:GREY))message.setTextColor(running?MINT:GREY);
        art.update(count,running);
        String label=running?"Остановить":busy?"Подключаем…":count==2?"Синхронизировать звук":"Подключить устройства";
        if(!action.getText().toString().equals(label)){
            action.setText(label);
            action.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),
                shape(running?0xff434558:PURPLE,18),null));
        }
        action.setEnabled(!busy);
    }

    private class PairArt extends View {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        int connected=-1; boolean live;
        PairArt(){super(MainActivity.this);}
        void update(int n,boolean on){if(n!=connected||on!=live){connected=n;live=on;invalidate();}}
        protected void onDraw(Canvas c){
            float scale=Math.min(getWidth()/315f,getHeight()/155f);
            c.translate(getWidth()/2f,getHeight()/2f+dp(4));c.scale(scale,scale);
            pen.setStrokeCap(Paint.Cap.ROUND);
            for(int i=0;i<2;i++){
                float x=i==0?-92:92;
                pen.setStyle(Paint.Style.FILL);pen.setColor(i<connected?0xff303253:0xff262831);c.drawCircle(x,0,43,pen);
                pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(4);pen.setColor(i<connected?(live?MINT:LILAC):0xff898ba2);
                c.drawArc(x-19,-20,x+19,18,180,180,false,pen);
                for(int s:new int[]{-1,1})c.drawRoundRect(x+s*15-4,-2,x+s*15+4,15,4,4,pen);
            }
            pen.setStrokeWidth(4);
            int[] heights={3,7,13,6,20,11,5,15,8,4,2};
            for(int i=0;i<heights.length;i++){
                pen.setColor(live?MINT:(i<connected*6?0xff8385ff:0xff494b62));
                c.drawLine((i-5)*7,-heights[i],(i-5)*7,heights[i],pen);
            }
        }
    }
}

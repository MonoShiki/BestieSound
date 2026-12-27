package dev.duo.listen;

import android.app.*;
import android.bluetooth.*;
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
    private final SystemGroup group=new SystemGroup();
    private static final String SCAN=android.Manifest.permission.BLUETOOTH_SCAN;
    private boolean routeAccess(){return Build.VERSION.SDK_INT<31 || (allowed() && checkSelfPermission(SCAN)==0);}
    private AudioTrack testTrack;
    private Bundle baseline;
    private String testedPeer="",testHint="";
    private Button huawei;
    private static final boolean HUAWEI="huawei".equalsIgnoreCase(Build.MANUFACTURER)
        || "huawei".equalsIgnoreCase(Build.BRAND);
    private String panelReport="";
    private boolean returningFromPanel;
    private void openSuperDevice(){
        if(testTrack!=null || busy || owner!=null || group.waiting() || group.active() || Relay.running)return;
        if(!routeAccess() && !btDenied){requestPermissions(new String[]{CONNECT,SCAN},15);return;}
        if(routeAccess())group.open(this);
        group.read();scan();
        if(Routes.playingPair(primaryAddress,chosen,playing)){report();return;}
        if(group.candidate(chosen,connected)!=null){
            panelReport="Запрошено добавление через MediaRouter2.";
            group.start(chosen,connected);refresh();return;
        }
        // Only consider enabled, exported screens from the preinstalled OS.
        // Match locally declared names rather than assuming a vendor component exists.
        android.content.pm.PackageManager pm=getPackageManager();
        StringBuilder log=new StringBuilder("Суперустройство · Android не предложил добавление пары.");
        TreeMap<Integer,List<ComponentName>> screens=new TreeMap<>();
        for(String pkg:new String[]{"com.huawei.controlcenter","com.android.systemui","com.android.settings"}){
            try{
                android.content.pm.PackageInfo info=pm.getPackageInfo(pkg,android.content.pm.PackageManager.GET_ACTIVITIES);
                if(info.applicationInfo==null || !info.applicationInfo.enabled ||
                    (info.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM)==0)continue;
                int count=0;
                StringBuilder related=new StringBuilder();
                if(info.activities!=null)for(android.content.pm.ActivityInfo a:info.activities){
                    if(!a.exported || !a.enabled || !pkg.equals(a.packageName) ||
                        (a.permission!=null && checkSelfPermission(a.permission)!=0))continue;
                    count++;
                    String simple=a.name.substring(a.name.lastIndexOf('.')+1);
                    String label="";
                    if(a.labelRes!=0 || a.nonLocalizedLabel!=null)label=String.valueOf(a.loadLabel(pm));
                    int rank=Routes.panelRank(simple,label);
                    if(rank>0)screens.computeIfAbsent(rank,k->new ArrayList<>()).add(new ComponentName(pkg,a.name));
                    String lower=simple.toLowerCase(Locale.ROOT);
                    if(related.length()<600 && (pkg.equals("com.huawei.controlcenter") || rank>0 ||
                        lower.contains("superdevice") || lower.contains("deviceplus") || lower.contains("audioshar")))
                        related.append(" ").append(simple);
                }
                log.append("\n").append(pkg).append(" · доступно экранов ").append(count).append(related);
            }catch(android.content.pm.PackageManager.NameNotFoundException e){
                log.append("\n").append(pkg).append(" · не виден");
            }catch(RuntimeException e){log.append("\n").append(pkg).append(" · проверка недоступна");}
        }
        for(List<ComponentName> matches:screens.values()){
            if(matches.size()!=1){log.append("\nНесколько совпадений, автозапуск пропущен.");continue;}
            ComponentName screen=matches.get(0);
            try{
                startActivity(new Intent(Intent.ACTION_MAIN).setComponent(screen));
                panelReport=log+"\nОтправлен запрос открыть "+screen.flattenToShortString();
                returningFromPanel=true;
                return;
            }catch(RuntimeException e){
                log.append("\n").append(screen.getShortClassName()).append(" · ").append(e.getClass().getSimpleName());
            }
        }
        panelReport=log+"\nПодходящий экран не открылся.";
        Dialog d=new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);
        LinearLayout p=box(false);p.setPadding(dp(20),dp(20),dp(20),dp(20));scroll.addView(p);
        add(p,text("Суперустройство",21,WHITE,true),0);
        add(p,text("Открыть панель из приложения не удалось. Потяните вниз справа сверху и добавьте обе пары в «Суперустройстве».",15,GREY,false),12);
        reportAction(p,"Показать отчёт",true,()->{d.dismiss();showReport(capture(),false);});
        reportAction(p,"Закрыть",false,d::dismiss);
        d.setContentView(scroll);d.getWindow().setBackgroundDrawable(shape(PANEL,22));
        d.show();d.getWindow().setLayout(Math.min(dp(490),getResources().getDisplayMetrics().widthPixels-dp(28)),-2);
    }
    private android.media.session.MediaSession session;
    private AudioFocusRequest focus;
    private long started;
    private String lastRoute;
    private boolean triedAdd;
    private final StringBuilder history=new StringBuilder();
    private final Runnable monitor=this::sampleSharing;

    private void sharingPrompt(){
        if(testTrack!=null || busy || owner!=null || Relay.running || group.waiting() || group.active())return;
        if(!routeAccess()){requestPermissions(new String[]{CONNECT,SCAN},14);return;}
        connectProfiles();
        scan();
        Dialog d=new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);
        LinearLayout p=box(false);p.setPadding(dp(20),dp(20),dp(20),dp(20));scroll.addView(p);
        add(p,text("Huawei Audio Sharing",21,WHITE,true),0);
        add(p,text("1. Подключите FreeBuds Pro. Для второй пары выберите FreeClip 2 или другие наушники.",15,GREY,false),12);
        add(p,text("2. Запустите сигнал и потяните вниз от правого верхнего угла. В карточке медиа выберите обе пары или откройте «Суперустройство».",15,WHITE,false),12);
        add(p,text("Если подключена только первая пара, ищите «Доступ к аудио» под её именем. Поднесите открытый кейс FreeClip 2.",14,GREY,false),10);
        add(p,text("BestieSound запросит добавление выбранной пары, если система разрешит. Сигнал до 45 секунд, возможен звук из динамика.",14,LILAC,false),14);
        reportAction(p,"Запустить сигнал",true,()->{d.dismiss();startSharing();});
        reportAction(p,"Выбрать вторую пару",false,()->{d.dismiss();choose();});
        reportAction(p,"Закрыть",false,d::dismiss);
        d.setContentView(scroll);d.getWindow().setBackgroundDrawable(shape(PANEL,22));
        d.show();d.getWindow().setLayout(Math.min(dp(490),getResources().getDisplayMetrics().widthPixels-dp(28)),-2);
    }
    private void startSharing(){
        if(testTrack!=null || busy || owner!=null || Relay.running || group.waiting() || group.active())return;
        AudioManager audio=getSystemService(AudioManager.class);
        try{
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(MEDIA).setOnAudioFocusChangeListener(change->{
                    if(change<0 && session!=null)stopSharing(true);
                },h).build();
            if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                throw new IllegalStateException();
            session=new android.media.session.MediaSession(this,"BestieSound");
            session.setCallback(new android.media.session.MediaSession.Callback(){
                @Override public void onPause(){stopSharing(true);}
                @Override public void onStop(){stopSharing(true);}
            },h);
            session.setPlaybackToLocal(MEDIA);
            session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE,"Huawei Audio Sharing")
                .putString(MediaMetadata.METADATA_KEY_ARTIST,"BestieSound").build());
            history.setLength(0);lastRoute="";triedAdd=false;
            started=SystemClock.elapsedRealtime();
            startTest();
            if(testTrack==null){endTest();return;}
            session.setPlaybackState(new android.media.session.PlaybackState.Builder()
                .setActions(android.media.session.PlaybackState.ACTION_PAUSE|android.media.session.PlaybackState.ACTION_STOP)
                .setState(android.media.session.PlaybackState.STATE_PLAYING,0,1f).build());
            session.setActive(true);
            h.postDelayed(monitor,500);
        }catch(RuntimeException e){
            endTest();Toast.makeText(this,"Не удалось запустить медиасеанс. Остановите другой плеер и повторите.",Toast.LENGTH_LONG).show();
        }
    }
    private void sampleSharing(){
        if(session==null || testTrack==null)return;
        try{
            refresh();
            long elapsed=SystemClock.elapsedRealtime()-started;
            AudioDeviceInfo d=testTrack.getRoutedDevice();
            List<String> active=new ArrayList<>();
            for(String key:playing)active.add(peerNames.get(key));
            Collections.sort(active);
            String route=(d==null?"выход неизвестен":titleOf(d))+" · A2DP "+
                (profileRead?playing.size()+"/"+a2dp.size():"—")+
                (active.isEmpty()?"":" · "+android.text.TextUtils.join(", ",active));
            if(!route.equals(lastRoute)){
                history.append("\n").append(elapsed/1000).append(" с · ").append(route);
                lastRoute=route;
            }
            if(!triedAdd && d!=null && d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP &&
                    Routes.canAddPeer(primaryAddress,chosen,a2dp,playing) &&
                    group.candidate(chosen,connected)!=null && !group.active() && !group.waiting()){
                triedAdd=true;
                group.start(chosen,connected);
                history.append("\nЗапрошено добавление второй пары");
            }
            if(elapsed>=45000){stopSharing(true);return;}
            h.postDelayed(monitor,500);
        }catch(RuntimeException e){
            endTest();Toast.makeText(this,"Проверка прервана. Проверьте подключение.",Toast.LENGTH_SHORT).show();
        }
    }
    private void stopSharing(boolean report){
        if(session==null)return;
        if(report && !isFinishing() && !isDestroyed() && testTrack!=null)finishTest();
        else endTest();
    }
    @Override protected void onStop(){
        stopSharing(false);
        super.onStop();
    }
    private void endTest(){
        h.removeCallbacks(monitor);
        if(session!=null){session.release();session=null;}
        if(focus!=null){
            try{getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);}catch(RuntimeException ignored){}
            focus=null;
        }
        h.removeCallbacks(measureTest);
        AudioTrack track=testTrack;
        testTrack=null;
        if(track!=null)track.release();
    }
    private void startTest(){
        if(testTrack!=null || group.active() || busy || owner!=null || Relay.running || group.waiting())return;
        AudioManager audio=getSystemService(AudioManager.class);
        if(audio.getStreamVolume(AudioManager.STREAM_MUSIC)==0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)){
            Toast.makeText(this,"Громкость медиа выключена. Прибавьте звук и повторите.",Toast.LENGTH_LONG).show();
            return;
        }
        testHint="";testedPeer="";
        try{
            short[] pcm=Routes.testSignal();
            testTrack=new AudioTrack.Builder().setAudioAttributes(MEDIA)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length*2).build();
            if(testTrack.write(pcm,0,pcm.length)!=pcm.length)throw new IllegalStateException();
            if(session!=null && testTrack.setLoopPoints(0,pcm.length,18)!=AudioTrack.SUCCESS)throw new IllegalStateException();
            testTrack.play();
            if(session==null)h.postDelayed(measureTest,2350);
        }catch(RuntimeException e){
            endTest();
            testHint="Не удалось воспроизвести сигнал. Проверьте вывод медиа.";
        }
        refresh();
    }
    private final Runnable measureTest=this::finishTest;
    private void finishTest(){
        if(testTrack==null)return;
        Bundle sample=null;
        try{
            AudioDeviceInfo route=testTrack.getRoutedDevice();
            boolean played=testTrack.getPlaybackHeadPosition()>0;
            sample=capture();
            String path=route==null?"выход не определён":titleOf(route)+" ("+route.getType()+")";
            if(played && route!=null && route.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP){
                String key=Routes.key(route.getAddress(),route.getId());
                if(a2dp.contains(key))testedPeer=key;
                else{
                    String match=Routes.uniqueId(peerNames,titleOf(route));
                    if(match!=null)testedPeer=match;
                }
            }
            if(played && testedPeer.isEmpty() && (route==null || route.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
                testedPeer=Routes.playingMain(playing,chosen);
            if(!testedPeer.isEmpty() && testedPeer.equals(chosen) && playing.size()<=1){
                chosen="";chosenName="";group.reset();
            }
            if(!played)testHint="Android не подтвердил воспроизведение сигнала.";
            else if(route!=null && route.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                testHint="Сигнал направлен на динамик. В панели медиа выберите одну пару наушников.";
            else if(route==null)testHint="Система не показала выход тестового сигнала.";
            else testHint="Выход сигнала — "+titleOf(route)+".";
            sample.putString("details",Routes.redact("Тестовый сигнал · "+path+"\n"+sample.getString("details")));
            String verdict=sample.getInt("streams")>=2?"Bluetooth сообщает о двух или более потоках A2DP.":
                sample.getInt("streams")==1?"Виден один поток A2DP.":"Два потока A2DP не подтверждены.";
            if(session!=null){
                sample.putString("details",Routes.redact("Huawei Audio Sharing · изменения выхода"+history+
                    "\n"+(triedAdd?"Запрос добавления · "+(group.active()?"группа подтверждена":group.waiting()?"ожидание":group.error()):"Автоматического добавления не было")+"\n"+sample.getString("details")));
                if(route!=null && route.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                    testHint="Итоговый выход — динамик планшета.";
            }
            sample.putString("verdict",Routes.redact(testHint+"\n"+verdict));
        }catch(RuntimeException e){
            sample=null;testHint="Не удалось проверить выход сигнала.";
        }finally{endTest();}
        refresh();
        if(sample!=null)showReport(sample,true);
    }
    private Button compare;
    private boolean profileRead;
    private String instructions(){
        String make=Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        if(make.contains("huawei"))return "На Huawei откройте «Панель управления» → медиаплеер → выбор аудиовыхода и отметьте обе пары.";
        if(make.contains("samsung"))return "На Samsung откройте «Вывод медиаданных» в шторке и отметьте обе пары.";
        return "В панели вывода звука выберите обе пары, если система это позволяет.";
    }
    private Bundle capture(){
        group.read();
        scan();
        Bundle snap=new Bundle();
        int streams=profileRead?playing.size():-1;
        snap.putInt("streams",streams);
        snap.putInt("ports",Relay.outputs(this,false).size());
        snap.putInt("routes",group.count());
        List<String> peers=new ArrayList<>();
        for(String key:a2dp)peers.add(peerNames.get(key)+(playing.contains(key)?" · играет":" · подключено"));
        Collections.sort(peers);
        List<String> outputs=new ArrayList<>();
        for(AudioDeviceInfo d:Relay.outputs(this,false))outputs.add(titleOf(d)+" · "+Routes.label(d.getType(),false));
        String media="нет данных";
        if(Build.VERSION.SDK_INT>=33)try{
            List<String> active=new ArrayList<>();
            for(AudioDeviceInfo d:getSystemService(AudioManager.class).getAudioDevicesForAttributes(MEDIA))
                active.add(titleOf(d)+" ("+d.getType()+")");
            media=active.isEmpty()?"нет":android.text.TextUtils.join(", ",active);
        }catch(RuntimeException ignored){}
        String details="A2DP · "+(profileRead?a2dp.size()+" подключено, "+playing.size()+" играет":"нет данных")+
            (peers.isEmpty()?"":"\n"+android.text.TextUtils.join("\n",peers))+
            "\nВнешние выходы · "+(outputs.isEmpty()?"нет":android.text.TextUtils.join(", ",outputs))+
            "\nВывод медиа · "+media+"\nВыбрано вторым · "+(chosenName.isEmpty()?"—":chosenName)+
            "\n\n"+group.report()+"\nГромкость маршрутов · "+(group.available()?group.levels():"нет данных");
        if(!panelReport.isEmpty())details+="\n\n"+panelReport;
        snap.putString("details",Routes.redact(details));
        snap.putString("verdict",Routes.observation(streams,group.count(),group.groupedRoute(),
            group.candidate(chosen,connected)!=null,group.available() && group.switchOnly(chosen,connected)));
        return snap;
    }
    private void setBaseline(Bundle value){
        baseline=value;
        compare.setText(value==null?"Сравнить":"После →");
    }
    private void report(){
        if(!routeAccess() && !btDenied){requestPermissions(new String[]{CONNECT,SCAN},13);return;}
        if(routeAccess())group.open(this);
        showReport(capture(),false);
    }
    private void showReport(Bundle now,boolean measured){
        boolean after=baseline!=null;
        String header=("unknown".equalsIgnoreCase(Build.MANUFACTURER)?"":Build.MANUFACTURER+" ")+Build.MODEL+" · API "+Build.VERSION.SDK_INT+" · BestieSound 0.13";
        String summary=now.getString("verdict");
        if(after)summary+="\n\nПотоки A2DP    "+Routes.delta(baseline.getInt("streams"),now.getInt("streams"))+
            "\nВнешние выходы    "+Routes.delta(baseline.getInt("ports"),now.getInt("ports"))+
            "\nАктивные маршруты    "+Routes.delta(baseline.getInt("routes"),now.getInt("routes"));
        String details=(after?"ПОСЛЕ\n":"")+now.getString("details")+
            (after?"\n\nДО\n"+baseline.getString("details"):"");
        String copy=Routes.redact(header+"\n"+summary+"\n\n"+details);
        Dialog dialog=new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=box(false);panel.setPadding(dp(20),dp(20),dp(20),dp(20));scroll.addView(panel);
        add(panel,text(after?"До и после":"Проверка звука",22,WHITE,true),0);
        add(panel,text(summary,15,LILAC,true),12);
        if(!after&&!measured)add(panel,text("Включите звук на одной паре и сохраните замер. "+instructions()+
            " Затем вернитесь и нажмите «После →».",14,GREY,false),10);
        if(after){
            reportAction(panel,measured?"Повторить сигнал":"Обновить замер",true,()->{dialog.dismiss();if(measured)startTest();else report();});
            reportAction(panel,"Начать заново",false,()->{setBaseline(null);dialog.dismiss();report();});
        }else{
            reportAction(panel,"Сохранить «До»",true,()->{
                setBaseline(measured?now:capture());dialog.dismiss();
                Toast.makeText(this,"Замер сохранён. После включения общего звука нажмите «После →».",Toast.LENGTH_LONG).show();
            });
        }
        if(!measured && !busy && owner==null && !Relay.running && !group.active() && !group.waiting())
            reportAction(panel,"Проверить звуком · возможен динамик",false,()->{dialog.dismiss();startTest();});
        if(!measured && !busy && owner==null && !Relay.running && !group.active() && !group.waiting())
            reportAction(panel,"Проверить сигнал Huawei",false,()->{dialog.dismiss();sharingPrompt();});
        if(!measured && !busy && owner==null && !Relay.running && !group.active() && !group.waiting())
            reportAction(panel,"Суперустройство",false,()->{dialog.dismiss();openSuperDevice();});
        reportAction(panel,"Скопировать отчёт",false,()->{
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("BestieSound",copy));
            if(Build.VERSION.SDK_INT<33)Toast.makeText(this,"Отчёт скопирован",Toast.LENGTH_SHORT).show();
        });
        add(panel,text(header,12,GREY,false),18);
        TextView data=text(details,14,WHITE,false);data.setTextIsSelectable(true);add(panel,data,12);
        if(enginePair() && owner==null && !Relay.running && !busy && !group.active() && !group.waiting()
                && !Routes.playingPair(primaryAddress,chosen,playing)){
            reportAction(panel,"Для прошивки с модулем BestieSound",false,()->{
                dialog.dismiss();group.read();scan();
                if(!Relay.running&&!busy&&!group.active()&&!group.waiting()&&enginePair())engineCommand(false);
            });
        }
        reportAction(panel,"Закрыть",false,dialog::dismiss);
        dialog.setContentView(scroll);
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(shape(PANEL,22));
        dialog.show();
        window.setLayout(Math.min(dp(490),getResources().getDisplayMetrics().widthPixels-dp(28)),-2);
    }
    private void reportAction(LinearLayout panel,String label,boolean primary,Runnable task){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);
        b.setTextColor(primary?WHITE:LILAC);b.setMinHeight(dp(48));b.setBackground(shape(primary?PURPLE:BG,15));
        b.setOnClickListener(v->task.run());add(panel,b,10);
    }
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
        levels[i]=new SeekBar(this);
        levels[i].setVisibility(View.GONE);
        levels[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
            public void onProgressChanged(SeekBar s,int value,boolean user){
                if(user && bound[i]!=null)try{bound[i].requestSetVolume(value);}
                catch(RuntimeException e){Toast.makeText(MainActivity.this,"Громкость недоступна",Toast.LENGTH_SHORT).show();}
            }
        });
        content.addView(levels[i],-1,dp(42));
        row.addView(content,new LinearLayout.LayoutParams(0,-2,1));
        dots[i]=text("",1,WHITE,false);row.addView(dots[i],dp(9),dp(9));
        if(i==1){
            choiceRow=row;
            TextView arrow=text("›",26,LILAC,true);
            arrow.setPadding(dp(10),0,0,0);row.addView(arrow);
            row.setOnClickListener(v->choose());
        }
        add(parent,row,0);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){first=state.getInt("a");second=state.getInt("b");requested=state.getBoolean("requested");}
        if(state!=null){
            group.restore(state);
            chosen=state.getString("chosen","");chosenName=state.getString("chosenName","");
            requestedList=state.getBoolean("requestedList");
        }
        if(Relay.running && Relay.selected!=null)chosen=Relay.selected;
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);scroll.setFillViewport(true);
        LinearLayout p=box(false);p.setGravity(Gravity.CENTER_HORIZONTAL);
        int side=Math.max(dp(20),(getResources().getDisplayMetrics().widthPixels-dp(510))/2);
        p.setPadding(side,dp(24),side,dp(24));scroll.addView(p);
        LinearLayout top=box(true);
        ImageView logo=new ImageView(this);logo.setImageResource(getApplicationInfo().icon);
        top.addView(logo,dp(36),dp(36));
        TextView brand=text(getStringLabel(),21,WHITE,true);brand.setPadding(dp(11),0,0,0);top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        compare=new Button(this);compare.setAllCaps(false);compare.setTextSize(14);compare.setTextColor(LILAC);
        compare.setBackground(shape(PANEL,16));compare.setMinHeight(dp(48));compare.setPadding(dp(12),0,dp(12),0);
        compare.setOnClickListener(v->report());top.addView(compare);
        setBaseline(state==null?null:state.getBundle("baseline"));
        top.setOnLongClickListener(v->{if(testTrack==null)report();return true;});
        add(p,top,0);
        art=new PairArt();p.addView(art,-1,dp(215));
        TextView title=text("Совместное аудио",27,WHITE,true);title.setGravity(Gravity.CENTER);add(p,title,0);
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
        huawei=new Button(this);huawei.setAllCaps(false);huawei.setTextColor(LILAC);
        huawei.setText("Суперустройство");huawei.setBackground(shape(PANEL,16));
        huawei.setMinHeight(dp(50));huawei.setOnClickListener(v->openSuperDevice());
        add(p,huawei,10);
        if(!"huawei".equalsIgnoreCase(Build.MANUFACTURER) && !"huawei".equalsIgnoreCase(Build.BRAND))
            huawei.setVisibility(View.GONE);
        player(p);extraControls(p);
        setContentView(scroll);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        group.save(out);out.putBundle("baseline",baseline);
        out.putString("chosen",chosen);out.putString("chosenName",chosenName);out.putBoolean("requestedList",requestedList);
        super.onSaveInstanceState(out);out.putInt("a",first);out.putInt("b",second);out.putBoolean("requested",requested);
    }

    String getStringLabel(){return "BestieSound";}
    void extraControls(LinearLayout panel){}
    private final Set<String> a2dp=new HashSet<>(),playing=new HashSet<>();
    private final Map<String,String> peerNames=new HashMap<>();
    private String primaryAddress="";
    private Binder owner;
    private boolean accepted,stopping;
    private String engineStatus="";
    private boolean enginePair(){
        return Build.VERSION.SDK_INT>=34 && Routes.pairAvailable(primaryAddress,chosen,a2dp);
    }
    private void engineCommand(boolean stop){
        if(Build.VERSION.SDK_INT<34)return;
        if(!stop){
            if(!enginePair() || owner!=null)return;
            owner=new Binder();
            accepted=false;
            engineStatus="";
        }
        final Binder token=owner;
        if(token==null)return;
        stopping=stop;
        Bundle data=new Bundle();
        data.putBinder("owner",token);
        data.putBoolean("stop",stop);
        if(!stop){
            data.putString("first",primaryAddress);
            data.putString("second",chosen);
            data.putLong("until",SystemClock.elapsedRealtime()+4500);
            data.putParcelable("reply",new ResultReceiver(h){
                @Override protected void onReceiveResult(int code,Bundle unused){
                    if(owner!=token)return;
                    if(code==1){accepted=true;return;}
                    String reason=code==2?"":code==3?"Проверьте выбранную пару.":
                        code==4?"Модуль не запустил второй поток. Проверьте кодеки и подключение.":
                        "Остановка не подтверждена. Проверьте Bluetooth.";
                    finishSession(reason);
                }
            });
        }
        Intent request=new Intent("dev.duo.listen.DUAL_V1").setPackage("com.android.bluetooth")
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY|Intent.FLAG_RECEIVER_FOREGROUND).putExtras(data);
        try{
            sendBroadcast(request,"android.permission.BLUETOOTH_PRIVILEGED",
                BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
        }catch(RuntimeException e){finishSession(stop?"Остановка не подтверждена.":"Android отклонил запрос.");return;}
        h.postDelayed(()->{
            if(owner!=token)return;
            if(stop)finishSession("Остановка не подтверждена. Проверьте Bluetooth.");
            else if(!accepted && !stopping){
                engineCommand(true);
                finishSession("Модуль BestieSound в прошивке не ответил.");
            }
        },stop?3500:5500);
        refresh();
    }
    private void finishSession(String note){
        owner=null;accepted=false;stopping=false;engineStatus=note;
        if(!isDestroyed()&&!isFinishing())refresh();
    }
    private static final String CONNECT=android.Manifest.permission.BLUETOOTH_CONNECT;
    private static final AudioAttributes MEDIA=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
    private final Map<Integer,BluetoothProfile> profiles=new HashMap<>();
    private final Set<Integer> pending=new HashSet<>();
    private final Map<String,String> connected=new LinkedHashMap<>();
    private final Map<String,AudioDeviceInfo> ports=new LinkedHashMap<>();
    private BluetoothAdapter adapter;
    private Dialog picker;
    private LinearLayout items,choiceRow;
    private String chosen="",chosenName="",dialogKey=null,legacyKey="";
    private boolean btDenied,requestedList;
    private int legacyMain=-1,probeNumber;
    private final BluetoothProfile.ServiceListener listener=new BluetoothProfile.ServiceListener(){
        public void onServiceConnected(int id,BluetoothProfile proxy){
            pending.remove(id);
            if(isDestroyed()){adapter.closeProfileProxy(id,proxy);return;}
            profiles.put(id,proxy);
            refresh();
        }
        public void onServiceDisconnected(int id){profiles.remove(id);pending.remove(id);}
    };
    private boolean allowed(){return Build.VERSION.SDK_INT<31 || checkSelfPermission(CONNECT)==0;}
    private void connectProfiles(){
        if(!allowed())return;
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        adapter=manager==null?null:manager.getAdapter();
        if(adapter==null)return;
        try{
            if(!adapter.isEnabled())return;
            int[] ids=Build.VERSION.SDK_INT>=33?new int[]{BluetoothProfile.A2DP,BluetoothProfile.LE_AUDIO,BluetoothProfile.HEARING_AID}:
                new int[]{BluetoothProfile.A2DP,BluetoothProfile.HEARING_AID};
            for(int id:ids)if(!profiles.containsKey(id)&&pending.add(id)){
                if(!adapter.getProfileProxy(this,listener,id))pending.remove(id);
            }
        }catch(SecurityException ignored){pending.clear();}
    }
    @Override protected void onDestroy(){
        if(owner!=null && !stopping)engineCommand(true);
        group.close();
        if(picker!=null)picker.dismiss();
        if(adapter!=null)for(Map.Entry<Integer,BluetoothProfile> e:new HashMap<>(profiles).entrySet())
            adapter.closeProfileProxy(e.getKey(),e.getValue());
        super.onDestroy();
    }
    private void choose(){
        if(owner!=null||Relay.running||busy||group.active()||group.waiting())return;
        if(!routeAccess()&&!btDenied){
            requestedList=true;
            requestPermissions(new String[]{CONNECT,SCAN},12);
            return;
        }
        connectProfiles();
        picker=new Dialog(this);
        picker.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);
        LinearLayout sheet=box(false);
        sheet.setPadding(dp(20),dp(20),dp(20),dp(14));
        add(sheet,text("Второе устройство",20,WHITE,true),0);
        items=box(false);add(sheet,items,12);
        TextView close=text("Закрыть",16,LILAC,true);
        close.setMinHeight(dp(48));close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v->picker.dismiss());add(sheet,close,8);
        scroll.addView(sheet);
        picker.setContentView(scroll);
        picker.getWindow().setBackgroundDrawable(shape(PANEL,24));
        picker.setOnDismissListener(d->{picker=null;items=null;});
        picker.show();
        picker.getWindow().setLayout(Math.min(dp(460),getResources().getDisplayMetrics().widthPixels-dp(32)),-2);
        dialogKey=null;refresh();
    }
    private void renderPicker(){
        if(items==null)return;
        String next=connected.toString()+ports.keySet()+chosen+routeAccess()+group.report();
        if(next.equals(dialogKey))return;
        dialogKey=next;items.removeAllViews();
        if(!routeAccess())add(items,text("Для проверки совместного звука разрешите доступ к устройствам поблизости.",14,GREY,false),8);
        if(connected.isEmpty())add(items,text("Подключите вторые наушники или колонку.",15,GREY,false),10);
        for(Map.Entry<String,String> entry:connected.entrySet()){
            String id=entry.getKey(),name=entry.getValue();
            LinearLayout option=box(false);option.setPadding(dp(14),dp(12),dp(14),dp(12));
            option.setBackground(shape(id.equals(chosen)?0xff393b5e:BG,16));
            add(option,text(name,16,WHITE,true),0);
            boolean share=group.candidate(id,connected)!=null;
            boolean usable=share||ports.containsKey(id);
            String note=share?"Можно добавить к воспроизведению":usable?"Отдельный аудиовыход":
                group.switchOnly(id,connected)?"Только переключение":"Подключено • проверить совместимость";
            add(option,text(note,13,usable?MINT:GREY,false),4);
            option.setOnClickListener(v->{
                engineStatus="";chosen=id;chosenName=name;Relay.status="";group.reset();picker.dismiss();refresh();
            });
            add(items,option,7);
        }
    }

    private int primary(List<AudioDeviceInfo> ds){
        if(Build.VERSION.SDK_INT>=33){
            try{
                for(AudioDeviceInfo media:getSystemService(AudioManager.class).getAudioDevicesForAttributes(MEDIA))
                    for(AudioDeviceInfo d:ds)if(d.getId()==media.getId())return d.getId();
            }catch(RuntimeException ignored){}
        }
        if(ds.isEmpty()){legacyKey="";legacyMain=-1;probeNumber++;return -1;}
        String key="";
        for(AudioDeviceInfo d:ds)key+="/"+d.getId();
        if(!key.equals(legacyKey)){
            legacyKey=key;legacyMain=-1;
            int serial=++probeNumber;
            new Thread(()->{
                AudioTrack probe=null;
                try{
                    probe=Relay.track(null);probe.play();
                    short[] silence=new short[960];
                    for(int i=0;i<35;i++)Relay.send(probe,silence,960);
                    int id=Relay.route(probe);
                    h.post(()->{if(probeNumber==serial)legacyMain=id;});
                }catch(RuntimeException ignored){}
                finally{if(probe!=null)probe.release();}
            }).start();
        }
        return legacyMain;
    }
    private String titleOf(AudioDeviceInfo d){
        CharSequence product=d.getProductName();
        String name=product==null?"":product.toString().trim();
        if(!name.isEmpty()&&!name.equals(Build.MODEL)&&!"null".equalsIgnoreCase(name))return name;
        String label=Routes.label(d.getType(),true);
        return label==null?"Аудиовыход":label;
    }
    private AudioDeviceInfo scan(){
        List<AudioDeviceInfo> ds=Relay.outputs(this,false);
        int id=primary(ds);
        AudioDeviceInfo main=null;
        connected.clear();ports.clear();a2dp.clear();playing.clear();peerNames.clear();
        profileRead=allowed() && profiles.get(BluetoothProfile.A2DP) instanceof BluetoothA2dp;
        for(AudioDeviceInfo d:ds){
            if(d.getId()==id){main=d;continue;}
            if(!Routes.secondary(d.getType()))continue;
            String k=Routes.key(d.getAddress(),d.getId());
            ports.put(k,d);connected.put(k,titleOf(d));
        }
        String mainKey=main==null?"":Routes.key(main.getAddress(),id);
        primaryAddress=main!=null && main.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP?mainKey:"";
        if(allowed())try{
            for(BluetoothProfile profile:profiles.values())for(BluetoothDevice d:profile.getConnectedDevices()){
                String k=Routes.key(d.getAddress(),-1);
                if(profile instanceof BluetoothA2dp && k.startsWith("port:"))profileRead=false;
                if(profile instanceof BluetoothA2dp && !k.startsWith("port:")){
                    a2dp.add(k);peerNames.put(k,d.getName()==null?"Bluetooth":d.getName());
                    if(((BluetoothA2dp)profile).isA2dpPlaying(d))playing.add(k);
                }
                String name=d.getName();
                if(k.equals(mainKey)||k.equals("port:-1"))continue;
                if(name==null||name.isEmpty())name="Bluetooth";
                if(mainKey.startsWith("port:")&&main!=null&&Routes.bluetooth(main.getType())&&name.equals(titleOf(main)))continue;
                connected.putIfAbsent(k,name);
            }
        }catch(RuntimeException ignored){profileRead=false;a2dp.clear();playing.clear();}
        if(!a2dp.contains(testedPeer))testedPeer="";
        if(main==null){
            primaryAddress=Routes.playingMain(playing,chosen);
            if(primaryAddress.isEmpty() && playing.isEmpty())primaryAddress=testedPeer;
            mainKey=primaryAddress;
        }
        if(!mainKey.isEmpty()){connected.remove(mainKey);ports.remove(mainKey);}
        return main;
    }

    private boolean needsTest(AudioDeviceInfo main){
        return main==null && primaryAddress.isEmpty() && playing.isEmpty() && !a2dp.isEmpty()
            && group.candidate(chosen,connected)==null;
    }
    private void sync(){
        if(session!=null){stopSharing(true);return;}
        if(testTrack!=null)return;
        if(owner!=null){if(!stopping)engineCommand(true);return;}
        if(Relay.running){stopService(new Intent(this,Relay.class));return;}
        if(group.waiting())return;
        if(group.active()){group.stop();refresh();return;}
        group.read();
        AudioDeviceInfo main=scan(),dest=ports.get(chosen);
        if(HUAWEI && !routeAccess() && !btDenied){choose();return;}
        if(usePanel()){openSuperDevice();return;}
        if(needsTest(main) && routeAccess()){startTest();return;}
        if(Routes.playingPair(primaryAddress,chosen,playing)){report();return;}
        if(group.candidate(chosen,connected)!=null){
            group.start(chosen,connected);refresh();return;
        }
        if(dest==null && connected.containsKey(chosen)){
            if(!routeAccess() && !btDenied){choose();return;}
            if(Build.VERSION.SDK_INT>=34 && routeAccess() && group.showOutputs())return;
            report();return;
        }
        if(dest==null||main==null){choose();return;}
        first=main.getId();second=dest.getId();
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
        if(code==15){
            btDenied=!routeAccess();
            if(!btDenied)connectProfiles();
            openSuperDevice();return;
        }
        if(code==14){
            btDenied=!routeAccess();
            if(btDenied)Toast.makeText(this,"Нужен доступ к устройствам поблизости.",Toast.LENGTH_LONG).show();
            else{group.open(this);connectProfiles();sharingPrompt();}
            return;
        }
        if(code==13){
            btDenied=!routeAccess();
            if(!btDenied){group.open(this);connectProfiles();}
            h.postDelayed(()->{if(!isFinishing()&&!isDestroyed())report();},500);
            return;
        }
        if(code==12&&requestedList){
            requestedList=false;btDenied=!routeAccess();
            if(routeAccess())group.open(this);
            choose();return;
        }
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
        AudioDeviceInfo dest=ports.get(chosen);
        if(dest==null || dest.getId()!=second){
            Relay.status="Устройства изменились. Повторите подключение.";return;
        }
        busy=true;
        try{startForegroundService(new Intent(this,Relay.class).putExtra("token",data)
            .putExtra("first",first).putExtra("second",second).putExtra("selected",chosen));}
        catch(RuntimeException e){busy=false;Relay.status="Не удалось начать передачу. Повторите попытку.";}
        h.postDelayed(()->busy=false,1500);
    }
    private final Runnable tick=new Runnable(){public void run(){refresh();h.postDelayed(this,500);}};
    @Override protected void onResume(){
        super.onResume();legacyKey="";
        if(routeAccess()){btDenied=false;group.open(this);}
        if(allowed())connectProfiles();
        tick.run();
        if(returningFromPanel){
            returningFromPanel=false;
            Toast.makeText(this,"Проверьте звук в обеих парах. Результат доступен в отчёте.",Toast.LENGTH_SHORT).show();
        }
    }
    @Override protected void onPause(){
        if(session==null)endTest();
        testHint="";testedPeer="";
        h.removeCallbacks(tick);super.onPause();
    }
    private void refresh(){
        group.read();
        AudioDeviceInfo main=scan(),dest=ports.get(chosen);
        boolean grouped=group.active(),waiting=group.waiting(),running=Relay.running||grouped;
        if(running)busy=false;
        if(checkSelfPermission(AUDIO)==0)denied=false;
        if(!running && !busy && !waiting && playing.size()==2 && !playing.contains(chosen) && (primaryAddress.isEmpty() || playing.contains(primaryAddress))){
            List<String> pair=Routes.nodes(peerNames,primaryAddress,chosen,playing);
            chosen=pair.get(1);chosenName=peerNames.getOrDefault(chosen,"");
            if(primaryAddress.isEmpty())primaryAddress=pair.get(0);
            dest=ports.get(chosen);
        }
        boolean picked=!chosen.isEmpty(),online=connected.containsKey(chosen);
        if(online)chosenName=connected.get(chosen);
        boolean share=group.candidate(chosen,connected)!=null;
        boolean dual=Routes.playingPair(primaryAddress,chosen,playing) && !running && !waiting;
        boolean ready=dual||share||grouped||(main!=null && dest!=null);
        boolean probe=routeAccess()&&needsTest(main)&&!running&&!waiting&&!busy;
        boolean testing=testTrack!=null;
        boolean known=main!=null||grouped||!primaryAddress.isEmpty();
        boolean historical=main==null && !primaryAddress.isEmpty() && playing.isEmpty();
        compare.setEnabled(!testing);
        huawei.setEnabled(!testing && !busy && !running && owner==null && !waiting);
        String key=primaryAddress+"/"+historical+"/"+(main==null?"":main.getId()+titleOf(main))+"/"+chosen+"/"+chosenName+"/"+online+"/"+dual+"/"+ready+"/"+share+"/"+grouped;
        if(!key.equals(previous)){
            if(previous!=null && !running && !busy)Relay.status="";
            previous=key;
            names[0].setText(grouped?group.mainName():main==null?peerNames.getOrDefault(primaryAddress,"Основное устройство"):titleOf(main));
            types[0].setText(historical?"Выход при проверке":known?"Основное устройство":"Выход не определён");
            names[1].setText(picked&&!chosenName.isEmpty()?chosenName:"Выбрать устройство");
            types[1].setText(dual?"Идёт воспроизведение":grouped?"Совместный звук":share?"Доступен совместный звук":
                !picked?"Второе устройство":!online?"Недоступно · выбрать другое":
                dest==null?"Подключено по Bluetooth":Routes.label(dest.getType(),false));
            names[1].setTextColor(picked?WHITE:LILAC);
            dots[0].setBackground(shape(known&&!historical?MINT:0xff666978,6));
            dots[1].setBackground(shape(ready?MINT:online?0xffffc977:0xff666978,6));
        }
        renderPicker();
        choiceRow.setEnabled(!testing&&owner==null&&!running&&!busy&&!waiting);
        String hint=Relay.status;
        boolean attempt=Build.VERSION.SDK_INT>=34 && group.available() && !ready && online && routeAccess();
        if(session!=null)hint="Откройте панель управления справа сверху и выберите обе пары.\n"+lastRoute;
        else if(testing)hint="Проверяем, куда идёт сигнал…";
        else if(owner!=null && !dual)hint=stopping?"Останавливаем…":accepted?"Модуль принял запрос. Ждём два потока A2DP.":"Проверяем поддержку прошивки…";
        else if(dual)hint="Оба устройства воспроизводят звук по Bluetooth.";
        else if(waiting)hint="Ждём подтверждения Android…";
        else if(!group.error().isEmpty()&&!Relay.running)hint=group.error();
        else if(grouped)hint="Android подтвердил оба аудиовыхода.";
        else if(share&&!running)hint="Можно добавить устройство без переключения звука.";
        else if(!running){
            if(!testHint.isEmpty()&&main==null&&playing.isEmpty())hint=testHint;
            else if(HUAWEI && !ready && a2dp.size()>=2)hint="Для совместного звука нажмите «Суперустройство»."+
                (probe?" Проверка может прозвучать из динамика.":"");
            else if(probe)hint="Прозвучат два тихих сигнала. Звук может пойти через динамик.";
            else if(!known)hint="Подключите наушники и выберите устройство.";
            else if(chosen.equals(primaryAddress))hint="Эта пара уже основная. Выберите другую.";
            else if(!picked)hint="Выберите, куда ещё передавать звук.";
            else if(!online)hint="Второе устройство недоступно. Выберите другое.";
            else if(dest==null && !engineStatus.isEmpty())hint=engineStatus;
            else if(dest==null && baseline!=null)hint=instructions()+" Затем нажмите «После →».";
            else if(attempt)hint="Проверьте, можно ли выбрать обе пары в панели вывода звука.";
            else if(dest==null)hint=group.switchOnly(chosen,connected)?
                "Android разрешает только переключить звук на это устройство.":
                "Android не предложил добавить этот выход. Откройте отчёт.";
            else if(denied)hint="Разрешите доступ к аудио, чтобы передавать звук.";
            else if(hint.isEmpty())hint="Оба устройства готовы к подключению.";
        }
        if(!running && !waiting && !testing && !busy && !dual && owner==null && a2dp.size()>=2 && group.error().isEmpty())
            hint="Коснитесь второй пары или перетащите её к планшету. Зелёный цвет означает воспроизведение.";
        if(!hint.contentEquals(message.getText()))message.setText(hint);
        if(message.getCurrentTextColor()!=((running||dual)?MINT:GREY))message.setTextColor((running||dual)?MINT:GREY);
        art.update();updatePlayer();updateLevels();
        String label=testing?"Проверяем…":probe?"Проверить звук":owner!=null?(stopping?"Останавливаем…":"Остановить"):attempt?"Выбрать аудиовыходы":dual?"Показать отчёт":waiting?"Проверяем…":running?"Остановить":busy?"Подключаем…":ready?"Синхронизировать звук":
            online&&(!btDenied&&!routeAccess())?"Разрешить доступ":online?"Показать отчёт":"Выбрать второе устройство";
        boolean panelAction=usePanel() && !testing && !running && owner==null && !busy && !waiting;
        if(panelAction)label="Суперустройство";
        else if(HUAWEI && !testing && !running && !waiting && !busy && owner==null && !routeAccess() && !btDenied)label="Разрешить доступ к наушникам";
        huawei.setVisibility(HUAWEI && routeAccess() && !panelAction && !running && !testing && !dual && !share ? View.VISIBLE:View.GONE);
        if(session!=null)label="Завершить и показать отчёт";
        if(!action.getText().toString().equals(label)){
            action.setText(label);
            action.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),
                shape(running?0xff434558:PURPLE,18),null));
        }
        action.setEnabled(session!=null || (!testing&&!busy&&!waiting&&!stopping));
    }

    private final SeekBar[] levels=new SeekBar[2];
    private final MediaRouter.RouteInfo[] bound=new MediaRouter.RouteInfo[2];
    private void updateLevels(){
        MediaRouter.RouteInfo[] found=new MediaRouter.RouteInfo[2];
        try{
            MediaRouter router=(MediaRouter)getSystemService(Context.MEDIA_ROUTER_SERVICE);
            MediaRouter.RouteInfo selected=router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
            if(selected instanceof MediaRouter.RouteGroup){
                MediaRouter.RouteGroup g=(MediaRouter.RouteGroup)selected;
                if(g.getRouteCount()==2 && !names[0].getText().toString().equalsIgnoreCase(names[1].getText().toString())){
                    for(int i=0;i<2;i++){
                        MediaRouter.RouteInfo child=g.getRouteAt(i);
                        if(child.getVolumeHandling()!=MediaRouter.RouteInfo.PLAYBACK_VOLUME_VARIABLE || child.getVolumeMax()<1)continue;
                        for(int j=0;j<2;j++)if(child.getName().toString().equalsIgnoreCase(names[j].getText().toString()))found[j]=child;
                    }
                }
            }
        }catch(RuntimeException ignored){Arrays.fill(found,null);}
        for(int i=0;i<2;i++){
            boolean both=found[0]!=null && found[1]!=null && found[0]!=found[1];
            bound[i]=both?found[i]:null;
            SeekBar slider=levels[i];
            slider.setVisibility(both?View.VISIBLE:View.GONE);
            if(both && !slider.isPressed()){
                slider.setContentDescription("Громкость "+names[i].getText());
                slider.setMax(found[i].getVolumeMax());slider.setProgress(found[i].getVolume());
            }
        }
    }

    private SeekBar volume;
    private Button play;
    private TextView level;
    private void player(LinearLayout parent){
        LinearLayout bar=box(true);
        bar.setPadding(dp(10),dp(6),dp(10),dp(6));
        bar.setBackground(shape(PANEL,22));
        AudioManager audio=getSystemService(AudioManager.class);
        int[] commands={KeyEvent.KEYCODE_MEDIA_PREVIOUS,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,KeyEvent.KEYCODE_MEDIA_NEXT};
        String[] glyph={"|◀","▶","▶|"},titles={"Предыдущий трек","Воспроизведение или пауза","Следующий трек"};
        for(int i=0;i<3;i++){
            int cmd=commands[i];
            Button key=new Button(this);
            key.setText(glyph[i]);key.setTextSize(15);key.setTextColor(i==1?WHITE:LILAC);
            key.setBackground(shape(i==1?PURPLE:PANEL,22));key.setPadding(0,0,0,0);
            key.setContentDescription(titles[i]);
            key.setOnClickListener(v->{
                try{
                    audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,cmd));
                    audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,cmd));
                }catch(RuntimeException e){Toast.makeText(this,"Плеер недоступен",Toast.LENGTH_SHORT).show();}
            });
            if(i==1)play=key;
            bar.addView(key,dp(46),dp(46));
        }
        volume=new SeekBar(this);
        volume.setContentDescription("Общая громкость медиа");
        volume.setProgressTintList(android.content.res.ColorStateList.valueOf(LILAC));
        volume.setThumbTintList(android.content.res.ColorStateList.valueOf(WHITE));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
            public void onProgressChanged(SeekBar s,int value,boolean user){
                if(user)try{audio.setStreamVolume(AudioManager.STREAM_MUSIC,value,0);}
                catch(RuntimeException e){Toast.makeText(MainActivity.this,"Громкость регулируется на устройстве",Toast.LENGTH_SHORT).show();}
            }
        });
        bar.addView(volume,new LinearLayout.LayoutParams(0,dp(48),1));
        level=text("",13,GREY,false);level.setGravity(Gravity.CENTER);
        bar.addView(level,dp(45),-2);
        add(parent,bar,12);
    }
    private void updatePlayer(){
        AudioManager a=getSystemService(AudioManager.class);
        int max=a.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int val=a.getStreamVolume(AudioManager.STREAM_MUSIC);
        if(!volume.isPressed()){volume.setMax(max);volume.setProgress(val);}
        volume.setEnabled(!a.isVolumeFixed() && max>0);
        String percent=max>0?Math.round(val*100f/max)+"%":"—";
        if(!percent.contentEquals(level.getText()))level.setText(percent);
        String glyph=a.isMusicActive()?"Ⅱ":"▶";
        if(!glyph.contentEquals(play.getText()))play.setText(glyph);
    }
    private boolean usePanel(){
        return HUAWEI && routeAccess() && a2dp.contains(chosen) && !chosen.equals(primaryAddress)
            && !ports.containsKey(chosen) && group.candidate(chosen,connected)==null
            && !Routes.playingPair(primaryAddress,chosen,playing);
    }
    private void selectNode(String id){
        if(testTrack!=null || owner!=null || busy || group.waiting())return;
        if(group.active() || Relay.running){
            if(id.equals(chosen))sync();
            return;
        }
        if(id.isEmpty()){choose();return;}
        if(playing.contains(id) || id.equals(primaryAddress)){
            Toast.makeText(this,playing.contains(id)?"Звук уже идёт на эту пару":"Это основной выход",Toast.LENGTH_SHORT).show();
            return;
        }
        if(!connected.containsKey(id)){refresh();return;}
        chosen=id;chosenName=connected.get(id);group.reset();refresh();
        if(group.candidate(chosen,connected)!=null || ports.containsKey(chosen) && scan()!=null)sync();
        else if(HUAWEI)openSuperDevice();
        else if(group.available() && Build.VERSION.SDK_INT>=34)group.showOutputs();
    }

    private class PairArt extends View {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        List<String> ids=Collections.emptyList();
        String drag=null;
        float px,py,downX,downY;
        boolean moved;
        PairArt(){super(MainActivity.this);setClickable(true);setContentDescription("Выбрать вторую пару");}
        void update(){
            ids=Routes.nodes(peerNames,primaryAddress,chosen,playing);
            if(drag!=null && !ids.contains(drag))drag=null;
            invalidate();
        }
        float x(int i){return getWidth()*(i==0?.185f:.815f);}
        float y(){return getHeight()*.32f;}
        float cy(){return getHeight()*.64f;}
        @Override public boolean performClick(){super.performClick();selectNode("");return true;}
        @Override public boolean onTouchEvent(MotionEvent e){
            px=e.getX();py=e.getY();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    drag=null;moved=false;downX=px;downY=py;
                    for(int i=0;i<2;i++)if(Math.hypot(px-x(i),py-y())<dp(38))drag=ids.get(i);
                    if(drag==null)return false;
                    getParent().requestDisallowInterceptTouchEvent(true);break;
                case MotionEvent.ACTION_MOVE:
                    moved|=Math.hypot(px-downX,py-downY)>dp(9);break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    String target=drag;drag=null;
                    if(target!=null && e.getActionMasked()==MotionEvent.ACTION_UP &&
                        (Math.hypot(px-downX,py-downY)<=dp(9) && !moved || Math.hypot(px-getWidth()/2f,py-cy())<dp(55))){
                        if(target.isEmpty())performClick();else selectNode(target);
                    }
                    break;
            }
            invalidate();return true;
        }
        void disk(Canvas c,float x,float y,float r,int color){
            pen.setStyle(Paint.Style.FILL);pen.setColor(color);c.drawCircle(x,y,r,pen);
        }
        void line(int color,int width){
            pen.setColor(color);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(width));pen.setStrokeCap(Paint.Cap.ROUND);
        }
        protected void onDraw(Canvas c){
            if(ids.size()!=2)return;
            float mid=getWidth()/2f,center=cy();
            line(0xff292e43,1);
            for(float r:new float[]{.21f,.31f,.41f})c.drawCircle(mid,center,getWidth()*r,pen);
            for(int i=0;i<2;i++){
                String id=ids.get(i);
                boolean linked=!id.isEmpty() && (playing.contains(id) || group.active() && (id.equals(chosen)||id.equals(primaryAddress)));
                float a=x(i),b=y();
                if(!id.isEmpty() && id.equals(drag) && moved){a=px;b=py;}
                line(linked?MINT:0xff414761,2);
                if(!linked)pen.setPathEffect(new DashPathEffect(new float[]{dp(3),dp(6)},0));
                c.drawLine(mid,center,a,b,pen);pen.setPathEffect(null);
            }
            disk(c,mid,center,dp(47),drag==null?0xff2b3050:0xff444a90);
            disk(c,mid,center,dp(38),PURPLE);
            line(WHITE,2);c.drawRoundRect(mid-dp(19),center-dp(14),mid+dp(19),center+dp(14),dp(4),dp(4),pen);
            c.drawLine(mid-dp(5),center+dp(10),mid+dp(5),center+dp(10),pen);
            for(int i=0;i<2;i++){
                String id=ids.get(i);
                float a=x(i),b=y();
                if(!id.isEmpty() && id.equals(drag) && moved){a=px;b=py;}
                boolean linked=!id.isEmpty() && playing.contains(id);
                boolean selected=!id.isEmpty() && (id.equals(chosen)||id.equals(primaryAddress));
                disk(c,a,b,dp(32),linked?MINT:selected?LILAC:0xff44485b);
                disk(c,a,b,dp(30),linked?0xff183c3c:selected?0xff323657:PANEL);
                line(linked?MINT:LILAC,3);
                if(id.isEmpty()){
                    c.drawLine(a-dp(9),b,a+dp(9),b,pen);c.drawLine(a,b-dp(9),a,b+dp(9),pen);
                }else{
                    c.drawArc(a-dp(13),b-dp(14),a+dp(13),b+dp(12),180,180,false,pen);
                    for(int sign:new int[]{-1,1}){
                        float t=a+sign*dp(10);
                        c.drawRoundRect(t-dp(3),b-dp(1),t+dp(3),b+dp(11),dp(3),dp(3),pen);
                    }
                }
                if(moved && drag!=null)continue;
                String name=peerNames.getOrDefault(id,"Добавить").replaceFirst("(?i)^HUAWEI +","");
                pen.setStyle(Paint.Style.FILL);pen.setTextAlign(Paint.Align.CENTER);pen.setTextSize(dp(13));
                pen.setColor(id.isEmpty()?GREY:WHITE);
                int max=pen.breakText(name,true,getWidth()*.30f,null);
                c.drawText(max<name.length()?name.substring(0,max)+"…":name,a,b+dp(52),pen);
            }
        }
    }
}

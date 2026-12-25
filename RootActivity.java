package dev.duo.listen;

import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

// Compiled only by the experimental PowerShell build. No privileged receiver or service.
public final class RootActivity extends MainActivity {
    private static final String PROVIDER="org.lineageos.dualaudio.provider";
    private Button control;

    @Override String getStringLabel(){return "BestieSound Root";}

    @Override void extraControls(LinearLayout panel){
        control=new Button(this);
        control.setAllCaps(false);
        control.setText("Управление Dual A2DP");
        control.setBackgroundColor(0);
        control.setTextColor(0xffb0b3ff);
        control.setOnClickListener(v->openControl());
        panel.addView(control,-1,-2);
    }

    private AlertDialog.Builder dialog(String message){
        return new AlertDialog.Builder(this).setTitle("Dual A2DP · Root")
            .setMessage(message).setNegativeButton("Закрыть",null);
    }

    private boolean hasController(){
        PackageManager pm=getPackageManager();
        ProviderInfo p=pm.resolveContentProvider(PROVIDER,0);
        return p!=null && p.enabled && p.exported && "org.lineageos.dualaudio".equals(p.packageName)
            && (p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM)!=0
            && pm.checkSignatures("android",p.packageName)==PackageManager.SIGNATURE_MATCH;
    }

    private void openControl(){
        if(!hasController()){
            dialog("В прошивке нет совместимого системного контроллера BluetoothDualAudio. "
                +"Для двух пар нужен модуль Dual A2DP в самой прошивке. Root не запрашивался.").show();
            return;
        }
        String target=rootTarget();
        AlertDialog.Builder d=dialog("Переключатель действует на всю систему и сохраняется после закрытия приложения. "
            +"Для изменения понадобится доступ superuser.\n\n"+(target.isEmpty()?
            "Для запуска подключите ровно две пары A2DP и выберите вторую.":
            "В системном BluetoothDualAudio отметьте только выбранную вторую пару. Перед запуском проверим список."));
        if(!target.isEmpty())d.setPositiveButton("Включить",(box,which)->apply(target));
        d.setNeutralButton("Выключить",(box,which)->apply(""));
        d.show();
    }

    // Only fixed commands, plus a strictly validated Bluetooth address for comparison.
    private void apply(String target){
        boolean enable=!target.isEmpty();
        if(enable && (!target.equals(rootTarget()) || !target.matches("([0-9A-F]{2}:){5}[0-9A-F]{2}"))){
            dialog("Выбор изменился. Проверьте подключения.").show();return;
        }
        control.setEnabled(false);
        control.setText("Проверяем модуль…");
        new Thread(()->{
            String result=execute(target);
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                control.setEnabled(true);
                control.setText("Управление Dual A2DP");
                dialog(result).show();
            });
        },"dual-a2dp-control").start();
    }

    private static String execute(String target){
        String error="Не удалось проверить результат. Проверьте доступ root и системный переключатель Dual A2DP.";
        boolean enable=!target.isEmpty();
        String value=enable?"1":"0";
        String command="PATH=/system/bin; [ \"$(id -u)\" = 0 ] || exit 1; "
            +(enable?
            "case $(getprop persist.bluetooth.a2dp.dup_active) in true|1) ;; *) echo native_off; exit 0;; esac; "
            +"members=$(content call --user 0 --uri content://org.lineageos.dualaudio.provider --method getMembers) || exit 1; "
            +"[ \"$members\" = 'Result: Bundle[{macs=["+target+"]}]' ] || { echo filter; exit 0; }; ":"")
            +"settings put global a2dp_dup_active "+value+" && "
            +"[ \"$(settings get global a2dp_dup_active)\" = "+value+" ] && echo confirmed";
        Process p=null;
        try{
            p=new ProcessBuilder("su","-c",command).redirectErrorStream(true).start();
            p.getOutputStream().close();
            if(!p.waitFor(25,TimeUnit.SECONDS)||p.exitValue()!=0)return error;
            try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){
                String line;
                while((line=r.readLine())!=null){
                    if(line.equals("native_off"))return "Не подтверждена поддержка Dual A2DP в Bluetooth-модуле. Настройки не изменены.";
                    if(line.equals("filter"))return "Не удалось подтвердить выбранную пару. В BluetoothDualAudio оставьте только вторую пару в списке получателей.";
                    if(line.equals("confirmed"))return enable?
                        "Системный переключатель включён. Запустите музыку. Статус двух потоков появится после подтверждения Android.":
                        "Системный переключатель выключен. Проверьте статус воспроизведения.";
                }
            }
        }catch(Exception ignored){
            return error;
        }finally{if(p!=null && p.isAlive())p.destroyForcibly();}
        return error;
    }
}

package app.lockon.rustlab;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Device-local updates. No update URLs or installer state are taken from deck backups or sync. */
final class AppUpdates {
    private static final long DAY=86400000L;
    private static AppUpdates instance;
    static AppUpdates get(Context context){
        if(instance==null)instance=new AppUpdates(context.getApplicationContext());
        return instance;
    }

    final String version;
    private final Context app;
    private final PackageInfo installed;
    private final SharedPreferences prefs;
    private final boolean production;
    private final File apk;
    // Downloads continue across rotations and never occupy the JNI or artwork queues.
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private MainActivity active;
    private Panel panel;
    private UpdateRelease latest;
    private String operation,problem;
    private int progress;
    private final Runnable daily=this::schedule;

    private AppUpdates(Context context){
        app=context;
        production="app.lockon.rustlab".equals(app.getPackageName());
        try{installed=app.getPackageManager().getPackageInfo(app.getPackageName(),PackageManager.GET_SIGNATURES);}
        catch(PackageManager.NameNotFoundException impossible){throw new AssertionError(impossible);}
        version=installed.versionName;
        prefs=app.getSharedPreferences("app-updates",Context.MODE_PRIVATE);
        apk=new File(app.getNoBackupFilesDir(),"lock-on-update.apk");
        try{
            String saved=prefs.getString("version","");
            if(!saved.isEmpty()&&UpdateRelease.newer(saved,version))
                latest=new UpdateRelease(saved,prefs.getLong("size",0),prefs.getString("sha256",""));
        }catch(IOException ignored){}
        if(latest==null&&apk.exists())apk.delete();
    }

    void resume(MainActivity a){
        active=a;
        render();
        a.tools.refreshPanel();
        schedule();
    }
    void pause(MainActivity a){
        if(active==a){active=null;ui.removeCallbacks(daily);}
    }
    void detach(MainActivity a){
        if(panel!=null&&panel.a==a)panel.dialog.dismiss();
    }

    private boolean automatic(){return production&&prefs.getBoolean("daily",true);}
    private boolean mayDownload(){
        ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
        return automatic()&&prefs.getBoolean("download",false)&&cm!=null&&!cm.isActiveNetworkMetered();
    }
    private void schedule(){
        ui.removeCallbacks(daily);
        if(active==null||!automatic())return;
        long ago=System.currentTimeMillis()-prefs.getLong("attempt",0);
        if(operation==null){
            if(ago<0||ago>=DAY)check();
            else if(latest!=null&&!ready()&&mayDownload()&&problem==null)download(true);
        }
        ui.postDelayed(daily,DAY/24);
    }

    private boolean ready(){
        return latest!=null&&latest.sha256.equals(prefs.getString("verified",""))&&apk.length()==latest.size;
    }
    String summary(){
        if(operation!=null)return operation;
        if(latest!=null)return ready()?"Ready to install":latest.version+" available";
        return version;
    }

    private void render(){if(panel!=null)panel.render();}
    private void state(String work,String error){
        operation=work;problem=error;progress=0;
        render();
        if(active!=null)active.tools.refreshPanel();
    }
    private void check(){
        if(operation!=null)return;
        state("Checking…",null);
        prefs.edit().putLong("attempt",System.currentTimeMillis()).apply();
        worker.execute(()->{
            try{
                UpdateRelease next=UpdateRelease.check(version);
                ui.post(()->{
                    latest=next;
                    SharedPreferences.Editor edit=prefs.edit().putLong("checked",System.currentTimeMillis());
                    if(next==null){
                        edit.remove("version").remove("size").remove("sha256").remove("verified");
                        if(apk.exists())apk.delete();
                    }else{
                        edit.putString("version",next.version).putLong("size",next.size).putString("sha256",next.sha256);
                    }
                    edit.apply();
                    state(null,null);
                    if(next!=null&&!ready()&&mayDownload())download(true);
                });
            }catch(Exception ex){
                String detail=ex instanceof UpdateRelease.Problem?ex.getMessage():"Check your internet connection and try again.";
                ui.post(()->state(null,"Couldn’t check for updates. "+detail));
            }
        });
    }

    private void validate(File file,UpdateRelease release)throws IOException {
        PackageInfo info=app.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),PackageManager.GET_SIGNATURES);
        // GET_SIGNATURES exposes the original certificate for a rotated key on Android 9+.
        // Android's installer independently enforces the complete signing lineage.
        if(!production||info==null||!installed.packageName.equals(info.packageName)
            ||!release.version.equals(info.versionName)||info.versionCode<=installed.versionCode
            ||info.signatures==null||info.signatures.length==0||!Arrays.equals(installed.signatures,info.signatures))
            throw new UpdateRelease.InvalidPackage("Android can’t use this package to update this copy of Lock On.");
    }

    private void download(boolean unattended){
        if(!production||latest==null||operation!=null)return;
        final UpdateRelease release=latest;
        state("Downloading…",null);
        worker.execute(()->{
            File part=new File(app.getNoBackupFilesDir(),"lock-on-update.pending.apk");
            try{
                release.download(part,p->{
                    if(unattended&&!mayDownload())throw new CancellationException();
                    ui.post(()->{progress=p;render();});
                });
                validate(part,release);
                if(!part.renameTo(apk))throw new UpdateRelease.Problem("Couldn’t save the update. Check the available storage.");
                ui.post(()->{
                    prefs.edit().putString("verified",release.sha256).apply();
                    state(null,null);
                });
            }catch(CancellationException paused){
                ui.post(()->state(null,null));
            }catch(Exception e){
                String error=e instanceof UpdateRelease.Problem?e.getMessage():"Check your connection and free storage, then try again.";
                ui.post(()->state(null,"Download failed. "+error));
            }finally{if(part.exists())part.delete();}
        });
    }

    // Only the Install button may enter this path. No automatic or silent installs.
    private void install(){
        if(!production||active==null||!ready()||operation!=null)return;
        if(!app.getPackageManager().canRequestPackageInstalls()){
            try{
                active.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.fromParts("package",app.getPackageName(),null)));
                state(null,"Allow installs from Lock On in Android settings, then tap Install update again.");
            }catch(RuntimeException blocked){
                state(null,"Android has blocked installs from Lock On. You can also install from GitHub Releases.");
            }
            return;
        }
        final UpdateRelease release=latest;
        state("Preparing installer…",null);
        worker.execute(()->{
            PackageInstaller installer=app.getPackageManager().getPackageInstaller();
            int id=-1;
            try{
                validate(apk,release);
                PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(app.getPackageName());
                params.setSize(release.size);
                if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
                id=installer.createSession(params);
                try(PackageInstaller.Session session=installer.openSession(id)){
                    try(InputStream in=new FileInputStream(apk);
                        OutputStream out=session.openWrite("base.apk",0,release.size)){
                        release.copyVerified(in,out,p->{});
                        session.fsync(out);
                    }
                    PendingIntent result=PendingIntent.getBroadcast(app,id,new Intent(app,InstallResult.class),
                        PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
                    prefs.edit().putInt("session",id).apply();
                    session.commit(result.getIntentSender());
                }
            }catch(Exception error){
                if(id>=0)try{installer.abandonSession(id);}catch(RuntimeException ignored){}
                if(error instanceof UpdateRelease.InvalidPackage)prefs.edit().remove("verified").apply();
                String reason=error instanceof UpdateRelease.Problem?error.getMessage()
                    :"Couldn’t start the installer. Check free space and try again.";
                ui.post(()->state(null,reason));
            }
        });
    }

    /** A private, explicit receiver for the mutable callback that PackageInstaller fills in. */
    public static final class InstallResult extends BroadcastReceiver {
        @Override public void onReceive(Context context,Intent result){
            get(context).finishInstall(result);
        }
    }
    private void finishInstall(Intent result){
        int id=result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1);
        if(id<0||id!=prefs.getInt("session",-1))return;
        int status=result.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
            Intent confirm=result.getParcelableExtra(Intent.EXTRA_INTENT);
            if(active!=null&&confirm!=null){
                try{active.startActivity(confirm);return;}catch(RuntimeException ignored){}
            }
            try{app.getPackageManager().getPackageInstaller().abandonSession(id);}catch(RuntimeException ignored){}
        }
        prefs.edit().remove("session").apply();
        String error="The update wasn’t installed. Tap Install update to try again.";
        if(status==PackageInstaller.STATUS_SUCCESS)error=null;
        if(status==PackageInstaller.STATUS_FAILURE_STORAGE)error="Free up some space, then try installing again.";
        if(status==PackageInstaller.STATUS_FAILURE_INCOMPATIBLE||status==PackageInstaller.STATUS_FAILURE_CONFLICT)
            error="Android couldn’t install this package over your current version.";
        state(null,error);
    }

    void show(MainActivity a){
        if(panel!=null)panel.dialog.dismiss();
        panel=new Panel(a);
        panel.render();
        panel.dialog.show();
    }
    private final class Panel {
        final MainActivity a;
        final AlertDialog dialog;
        final TextView status,action,check;
        final ProgressBar bar;
        final CheckBox daily,download;
        Panel(MainActivity owner){
            a=owner;
            ScrollView scroll=new MobileScroll.Panel(a);
            LinearLayout box=a.box(true);
            box.setPadding(a.dp(24),0,a.dp(24),a.dp(10));
            scroll.addView(box);
            status=a.text("",15,a.INK,false);
            status.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            status.setPadding(0,0,0,a.dp(12));
            box.addView(status,a.F,a.W);
            bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(a.MINT));
            box.addView(bar,a.F,a.dp(16));
            action=a.button("",v->{if(ready())install();else download(false);});
            action.setBackground(a.pill(a.MINT,14));action.setTextColor(a.BG);
            box.addView(action,a.F,a.W);
            check=a.button("Check for updates",v->check());
            check.setBackground(a.pill(a.BLUE,16));
            LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(a.F,a.W);
            gap.setMargins(0,a.dp(6),0,a.dp(8));box.addView(check,gap);
            daily=option(box,"Check daily",automatic());
            download=option(box,"Download on unmetered networks",prefs.getBoolean("download",false));
            daily.setOnCheckedChangeListener((v,on)->{
                prefs.edit().putBoolean("daily",on).apply();render();schedule();
            });
            download.setOnCheckedChangeListener((v,on)->{
                prefs.edit().putBoolean("download",on).apply();schedule();
            });
            dialog=a.alert("App updates").setView(scroll).setNegativeButton("Close",null).create();
            dialog.setOnDismissListener(d->{if(panel==this)panel=null;});
        }

        CheckBox option(LinearLayout group,String name,boolean checked){
            CheckBox toggle=new CheckBox(a);
            toggle.setText(name);toggle.setTextColor(a.INK);toggle.setTextSize(15*a.fontScale);
            toggle.setButtonTintList(android.content.res.ColorStateList.valueOf(a.MINT));
            toggle.setChecked(checked);toggle.setMinHeight(a.dp(48));
            group.addView(toggle,a.F,a.W);
            return toggle;
        }

        void render(){
            boolean idle=operation==null;
            boolean downloading="Downloading…".equals(operation);
            long checked=prefs.getLong("checked",0);
            String detail="Installed version "+version;
            if(!idle)detail+="\n"+operation+(downloading?" "+progress+"%":"");
            else if(latest!=null){
                detail+="\n"+latest.version+(ready()?" is ready to install":" is available");
                if(!production)detail+="\nInstall updates from the official app.";
            }else if(problem==null&&checked!=0)detail+="\nYou’re up to date.";
            if(problem!=null)detail+="\n\n"+problem;
            if(checked!=0)detail+="\n\nLast checked "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(checked));
            status.setText(detail);
            bar.setVisibility(downloading?View.VISIBLE:View.GONE);
            bar.setProgress(progress,downloading&&bar.isShown()&&a.motion());
            check.setEnabled(idle);
            check.setAlpha(idle?1:.45f);
            action.setVisibility(production&&idle&&latest!=null?View.VISIBLE:View.GONE);
            if(latest!=null)action.setText(ready()?"Install update":"Download update · "+(latest.size+1048575)/1048576+" MB");
            daily.setVisibility(production?View.VISIBLE:View.GONE);
            download.setVisibility(automatic()?View.VISIBLE:View.GONE);
        }
    }
}

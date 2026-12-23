package cn.microsense.lab;

import android.accessibilityservice.*;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.accessibility.AccessibilityEvent;
import org.json.*;

public final class InteractionService extends AccessibilityService {
    static InteractionService connected;
    static final int ID=26;
    static final String CHANNEL="interactions";
    static final int TYPES=AccessibilityEvent.TYPE_VIEW_CLICKED|AccessibilityEvent.TYPE_VIEW_SCROLLED;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final BroadcastReceiver lock=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){finish();}
    };
    private NotificationManager notices;
    private History db;
    InteractionSession session;
    private long saved;
    private final Runnable pulse=new Runnable(){
        @Override public void run(){
            if(session==null)return;
            if(!valid()||!visible()){finish();return;}
            if(SystemClock.uptimeMillis()-saved>=15000)flush();
            handler.postDelayed(this,3000);
        }
    };
    @Override public void onCreate(){
        super.onCreate();
        db=new History(getApplicationContext());
        notices=getSystemService(NotificationManager.class);
        IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(lock,f,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(lock,f);
    }
    @Override protected void onServiceConnected(){
        finish();connected=null;
        notices.cancel(ID);
        try{configure(null);connected=this;}
        catch(RuntimeException ignored){/* disconnected during bind, stay inactive */}
    }
    private void configure(String[] target){
        AccessibilityServiceInfo info=getServiceInfo();
        if(info==null)throw new IllegalStateException();
        info.eventTypes=target==null?0:TYPES;
        info.packageNames=target==null?new String[]{getPackageName()}:target.clone();
        setServiceInfo(info);
    }
    private boolean visible(){
        if(!allowed(this))return false;
        for(android.service.notification.StatusBarNotification n:notices.getActiveNotifications())
            if(n.getId()==ID)return true;
        return false;
    }
    static boolean allowed(Context ctx){
        NotificationManager n=ctx.getSystemService(NotificationManager.class);
        NotificationChannel ch=n.getNotificationChannel(CHANNEL);
        return n.areNotificationsEnabled()&&(ch==null||ch.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    static boolean running(){return connected!=null&&connected.session!=null;}
    static void stop(){if(connected!=null)connected.finish();}
    static JSONObject status(Context ctx) throws JSONException {
        InteractionSession s=running()?connected.session:null;
        return new JSONObject().put("connected",connected!=null).put("notifications",allowed(ctx))
            .put("apps",s==null?0:s.targets.size()).put("raw",s==null?0:s.rawClicks+s.rawScrolls).put("active",s!=null).put("clicks",s==null?0:s.clicks).put("scrolls",s==null?0:s.scrolls)
            .put("remaining",s==null?0:Math.max(0,(s.start+InteractionSession.LIMIT-SystemClock.uptimeMillis())/1000));
    }
    void begin(String... pkg){
        for(String s:pkg)if(s==null||s.isEmpty()||getPackageName().equals(s))throw new IllegalStateException();
        if(connected!=this||session!=null||pkg.length==0||pkg.length>5)
            throw new IllegalStateException();
        notices.createNotificationChannel(new NotificationChannel(CHANNEL,"跨应用监测",NotificationManager.IMPORTANCE_LOW));
        if(!allowed(this))throw new IllegalStateException();
        PendingIntent stop=PendingIntent.getBroadcast(this,ID,new Intent(this,Stop.class),PendingIntent.FLAG_IMMUTABLE);
        Intent launch=new Intent(this,MobileActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification note=new Notification.Builder(this,CHANNEL).setSmallIcon(getApplicationInfo().icon)
            .setContentTitle("知微 · 正在进行跨应用监测").setContentText("仅统计所选应用的点击与滚动，最长 30 分钟")
            .setContentIntent(PendingIntent.getActivity(this,ID,launch,PendingIntent.FLAG_IMMUTABLE))
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止监测",stop).build())
            .setDeleteIntent(stop).setTimeoutAfter(InteractionSession.LIMIT).setOngoing(true).build();
        notices.notify(ID,note);
        try{
            configure(pkg);
            session=new InteractionSession(pkg,SystemClock.uptimeMillis(),System.currentTimeMillis());
            saved=session.start;
            handler.postDelayed(pulse,3000);
        }catch(RuntimeException e){notices.cancel(ID);throw e;}
    }
    private boolean valid(){
        return SystemClock.uptimeMillis()-session.start<InteractionSession.LIMIT
            && getSystemService(PowerManager.class).isInteractive()
            && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(session==null||e==null)return;
        if(!valid()){finish();return;}
        long now=SystemClock.uptimeMillis();
        if(e.getEventTime()>now)return;
        save(session.roll(now));
        int count=session.clicks+session.scrolls;
        session.event(e.getPackageName(),e.getEventType(),e.getEventTime());
        if(count<session.clicks+session.scrolls)session.bout.hit(this,e.getEventTime(),"跨应用操作");
    }
    private void save(ContentValues row){
        if(row==null)return;
        MobileActivity.IO.execute(()->{
            try{db.getWritableDatabase().replaceOrThrow("outside",null,row);}
            catch(RuntimeException error){handler.post(()->{
                if(session!=null){
                    finish();
                    android.widget.Toast.makeText(this,"统计保存失败，监测已停止",android.widget.Toast.LENGTH_SHORT).show();
                }
            });}
        });
    }
    void flush(){
        if(session==null)return;
        saved=SystemClock.uptimeMillis();
        save(session.roll(saved));save(session.snapshot(saved));
    }
    void finish(){
        if(session==null)return;
        handler.removeCallbacks(pulse);
        flush();session=null;
        notices.cancel(ID);
        try{configure(null);}catch(RuntimeException ignored){/* service disconnected */}
    }
    @Override public void onInterrupt(){finish();}
    @Override public boolean onUnbind(Intent intent){
        finish();if(connected==this)connected=null;
        return super.onUnbind(intent);
    }
    @Override public void onDestroy(){
        finish();if(connected==this)connected=null;
        unregisterReceiver(lock);
        MobileActivity.IO.execute(db::close);
        super.onDestroy();
    }
    public static final class Stop extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){stop();c.getSystemService(NotificationManager.class).cancel(ID);}
    }
}

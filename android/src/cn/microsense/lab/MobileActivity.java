package cn.microsense.lab;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

public final class MobileActivity extends Activity implements SensorEventListener {
    static final String ORIGIN="https://appassets.androidplatform.net";
    static final ExecutorService IO=Executors.newSingleThreadExecutor();
    final Handler main=new Handler(Looper.getMainLooper());
    WebView web;
    SharedPreferences prefs;
    History db;
    Timeline timeline;
    SensorManager sensors;
    NotificationManager notifications;
    Vibrator vibrator;
    Sensor accel,gyro;
    boolean foreground,monitor;
    long since,accelAt,gyroAt;
    int notificationRequest=-1;
    LabController lab;
    Monitor counters;
    SignalBuffer signal;
    WristModel wrist;
    // Accessed exclusively on IO. Retain aggregates only, never UsageEvents.
    final Map<Integer,Dashboard> screenCache=new HashMap<>();
    String screens(Dashboard d,boolean enabled){
        if(!enabled || !Usage.allowed(this)){
            screenCache.clear();
            return Usage.allowed(this)?"未开启":"未授权";
        }
        Dashboard previous=screenCache.get(d.days);
        if(previous!=null && previous.from==d.from && d.now>=previous.now && d.now-previous.now<60000){
            System.arraycopy(previous.screen,0,d.screen,0,d.size);
            d.partial=previous.partial;
            return "可用";
        }
        if(Usage.query(this,d)==null){
            Arrays.fill(d.screen,0);screenCache.remove(d.days);
            return "暂无记录";
        }
        screenCache.put(d.days,d);
        return "可用";
    }
    long nextSplit;
    boolean samplingAccel,samplingGyro;

    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        SharedPreferences defaults=WristLink.store(this);
        if(defaults.getInt("goal",0)==0)defaults.edit().putInt("goal",1).apply();
        link=new WristLink(this,false);
        link.selected=()->{
            try{startForegroundService(new Intent(this,SyncService.class));}
            catch(RuntimeException ex){toast("无法启动，请检查附近设备权限");}
        };
        showCare="care.open".equals(getIntent().getAction());
        prefs=getSharedPreferences("options",MODE_PRIVATE);
        db=new History(getApplicationContext());
        timeline=new Timeline(db);
        sensors=getSystemService(SensorManager.class);
        accel=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyro=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        notifications=getSystemService(NotificationManager.class);
        vibrator=getSystemService(Vibrator.class);
        web=new WebView(this);
        lab=new LabController(this);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        android.widget.FrameLayout root=new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.addView(web);
        if(Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){
                return !local(req.getUrl());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){
                return resource(req.getUrl());
            }
        });
        web.addJavascriptInterface(new Bridge(),"androidBridge");
        web.setOnTouchListener((v,e)->{
            if(counters!=null){
                roll();int before=counters.events();counters.touch(e,elapsed());
                if(before<counters.events())bout.hit(this,elapsed(),"应用内操作");
            }
            lab.touch(e,v.getWidth());return false;
        });
        web.loadUrl(ORIGIN+"/index.html");
    }
    static boolean local(Uri uri){
        return "https".equals(uri.getScheme()) && "appassets.androidplatform.net".equals(uri.getAuthority());
    }
    WebResourceResponse resource(Uri uri){
        String path=uri.getPath();
        if(local(uri) && path!=null && path.matches("/(index\\.html|dashboard\\.js|mobile\\.(js|css)|assets/[A-Za-z0-9_-]+\\.(js|css|svg))")){
            String mime=path.endsWith(".js")?"application/javascript":path.endsWith(".css")?"text/css":
                path.endsWith(".svg")?"image/svg+xml":"text/html";
            try{return new WebResourceResponse(mime,"UTF-8",getAssets().open("public"+path));}
            catch(IOException ignored){}
        }
        return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
    }
    void js(String code){
        if(!isDestroyed() && web!=null) web.evaluateJavascript(code,null);
    }
    void emit(String event,JSONObject value){
        js("window.msEvent&&msEvent("+JSONObject.quote(event)+","+value+")");
    }
    void toast(String message){
        main.post(()->{if(!isDestroyed())Toast.makeText(this,message,Toast.LENGTH_SHORT).show();});
    }
    void reply(int id,JSONObject value,String error){
        main.post(()->js("window.msReply&&msReply("+id+","+(value==null?"{}":value)+","+
            (error==null?"null":JSONObject.quote(error))+")"));
    }
    void async(int id,Callable<JSONObject> job){
        IO.execute(()->{
            try{reply(id,job.call(),null);}
            catch(Exception ex){reply(id,null,ex instanceof IllegalStateException?"记录已处理或不存在":"无法完成本机操作，请重试");}
        });
    }
    public final class Bridge {
        @JavascriptInterface public void send(int id,String method,String data){
            if(id<0 || method==null || data==null || data.length()>4096) return;
            main.post(()->{
                if(isDestroyed())return;
                try{dispatch(id,method,new JSONObject(data));}
                catch(Exception ex){reply(id,null,"操作未完成，请检查参数或系统权限");}
            });
        }
    }
    JSONObject status() throws JSONException {
        return new JSONObject().put("api",Build.VERSION.SDK_INT).put("active",monitor)
            .put("usageGranted",Usage.allowed(this)).put("screenEnabled",prefs.getBoolean("usage",false))
            .put("watchSupported",true).put("connected",SyncService.current!=null&&SyncService.current.pipe!=null&&SyncService.current.pipe.socket!=null&&SyncService.current.pipe.socket.isConnected()).put("accelerometer",accel!=null)
            .put("gyroscope",gyro!=null).put("notifications",notifications.areNotificationsEnabled())
            .put("vibration",vibrator!=null && vibrator.hasVibrator());
    }
    long elapsed(){return SystemClock.elapsedRealtime();}
    long monitorMs(){
        long stored=LocalDate.now().toString().equals(prefs.getString("day",""))?prefs.getLong("ms",0):0;
        return stored+(monitor?Math.max(0,Math.min(elapsed()-since,System.currentTimeMillis()-Timeline.since(1))):0);
    }
    void saveTotals(ContentValues row){
        if(row==null||row.getAsLong("ms")<=0)return;
        IO.execute(()->{
            try{db.getWritableDatabase().replaceOrThrow("monitor",null,row);}
            catch(RuntimeException e){toast("监测统计保存失败，请检查存储");}
        });
    }
    void roll(){
        if(counters==null)return;
        long t=elapsed();
        if(t<nextSplit)return;
        nextSplit=t+1000;
        saveTotals(counters.split(System.currentTimeMillis(),t));
    }
    void flush(){
        if(counters==null)return;
        roll();saveTotals(counters.snapshot(elapsed()));
    }
    final Runnable checkpoint=new Runnable(){
        @Override public void run(){
            if(!monitor)return;
            flush();main.postDelayed(this,15000);
        }
    };
    void stopMonitor(){
        if(!monitor)return;
        main.removeCallbacks(checkpoint);
        flush();counters=null;signal=null;
        sensors.unregisterListener(this);
        prefs.edit().putString("day",LocalDate.now().toString()).putLong("ms",monitorMs()).apply();
        monitor=false;
    }
    boolean startMonitor(){
        if(monitor)return true;
        if(!foreground)return false;
        samplingAccel=accel!=null && sensors.registerListener(this,accel,20000);
        samplingGyro=gyro!=null && sensors.registerListener(this,gyro,20000);
        monitor=true; since=elapsed();nextSplit=0;
        bout=new Care.Bout();
        counters=new Monitor(ViewConfiguration.get(this).getScaledTouchSlop(),System.currentTimeMillis(),since);
        signal=new SignalBuffer();
        main.postDelayed(checkpoint,15000);
        return monitor;
    }
    @Override public void onAccuracyChanged(Sensor s,int accuracy){}
    @Override public void onSensorChanged(SensorEvent e){
        if(!monitor || !foreground)return;
        boolean a=e.sensor.getType()==Sensor.TYPE_ACCELEROMETER;
        long t=elapsed();
        roll();
        signal.add(a,e.timestamp,e.values);
        if(a)counters.acceleration(e.values,e.timestamp/1000000L);
        if(t-(a?accelAt:gyroAt)<125)return;
        if(a)accelAt=t;else gyroAt=t;
        try{
            JSONArray xyz=new JSONArray();
            for(int i=0;i<3;i++)xyz.put((double)e.values[i]);
            emit("sensorData",new JSONObject().put("type",a?"accel":"gyro").put("xyz",xyz));
        }catch(JSONException ignored){}
    }
    void stopSync(){
        WristLink.store(this).edit().remove("peer").putLong("retryAt",0).apply();
        if(SyncService.current!=null&&SyncService.current.pipe!=null)SyncService.current.pipe.stop();
        stopService(new Intent(this,SyncService.class));
    }
    void chooseApp(){
        PackageManager pm=getPackageManager();
        Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String,String> choices=new TreeMap<>();
        for(android.content.pm.ResolveInfo r:pm.queryIntentActivities(home,0)){
            String pkg=r.activityInfo.packageName;
            if(!pkg.equals(getPackageName())&&r.activityInfo.exported)
                choices.put(r.loadLabel(pm).toString()+"  ("+pkg+")",pkg);
        }
        if(choices.isEmpty()){toast("未找到可选应用");return;}
        String[] labels=choices.keySet().toArray(new String[0]);
        Set<String> selected=new LinkedHashSet<>();
        new AlertDialog.Builder(this).setTitle("本轮选择 1 至 5 个应用")
            .setMultiChoiceItems(labels,null,(dialog,i,checked)->{
                if(checked)selected.add(labels[i]);else selected.remove(labels[i]);
            }).setPositiveButton("下一步",(d,which)->{
                if(selected.size()<1||selected.size()>5){toast("请选择 1 至 5 个应用");return;}
                Set<String> targets=new LinkedHashSet<>();
                for(String label:selected)targets.add(choices.get(label));
                new AlertDialog.Builder(this).setTitle("开始跨应用监测？")
                    .setMessage(android.text.TextUtils.join("\n",selected)+"\n\n仅汇总点击和滚动，不读取内容。按连续操作分级提醒，可在用手记录中关闭。锁屏或 30 分钟后停止，可从通知栏提前结束。")
                    .setNegativeButton("取消",null).setPositiveButton("同意并开始",(dlg,ok)->{
                        try{
                            if(!foreground||InteractionService.connected==null)throw new IllegalStateException();
                            InteractionService.connected.begin(targets.toArray(new String[0]));
                            emit("resume",new JSONObject());
                        }catch(RuntimeException e){toast("无法启动，请检查无障碍服务和通知权限");}
                    }).show();
            }).setNegativeButton("取消",null).show();
    }
    WristLink link;
    Care.Bout bout;
    boolean showCare;
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if("care.open".equals(intent.getAction())){showCare=true;js("window.openCare&&openCare()");}
    }
    final Runnable timers=new Runnable(){
        @Override public void run(){
            if(!foreground)return;
            Care.check(MobileActivity.this);
            main.postDelayed(this,1500);
        }
    };
    void dispatch(int id,String method,JSONObject args) throws Exception {
        switch(method){
            case "paired":{
                if(!foreground)throw new IllegalStateException();
                String op=args.optString("op","");
                if(op.equals("export")){
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"MicroSense-paired.jsonl"),19);
                    break;
                }
                async(id,()->{
                    synchronized(PairedData.class){
                        SharedPreferences p=WristLink.store(this);
                        if(op.equals("fusion"))return Fusion.review(this,PairedData.subject(p));
                        if(op.equals("cancel"))PairedData.cancel(p,"已取消");
                        if(op.equals("next")&&!PairedData.pending(p)){
                            PairedData.cancel(p,"");p.edit().remove("participant").apply();
                        }
                        if(op.equals("clear"))PairedData.clear(this);
                        return PairedData.summary(this);
                    }
                });return;
            }
            case "cameraCheck":
                if(!foreground)throw new IllegalStateException();
                startActivity(new Intent(this,CameraCheck.class).putExtra("habit",args.optBoolean("habit",false))
                    .putExtra("study",args.optBoolean("study",false)).putExtra("minutes",args.optInt("minutes",1)));break;
            case "connectWatch":
                if(!foreground)throw new IllegalStateException();
                link.pick();break;
            case "disconnectWatch":stopSync();break;
            case "retrySync":
                if(!foreground)throw new IllegalStateException();
                if(!WristLink.store(this).contains("peer")||(Build.VERSION.SDK_INT>=31&&checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=0))link.pick();
                else link.selected.run();
                break;
            case "scenes":{
                if(args.has("cfg")||args.has("scene")){notifications.cancel(83);Care.cancel(this);}
                reply(id,Scenes.command(WristLink.store(this),args),null);return;
            }
            case "daily.day":async(id,()->DailyStore.day(this,args.getString("date")));return;
            case "daily.emotion.add":async(id,()->DailyStore.addEmotion(this,args));return;
            case "daily.emotion.delete":async(id,()->{DailyStore.removeEmotion(this,args.getString("id"));return null;});return;
            case "review":{
                SharedPreferences p=WristLink.store(this);
                if(p.getInt("goal",0)==0)p.edit().putInt("goal",1).apply();
                if(args.optBoolean("cancelClip",false))p.edit().remove("clipTime").remove("clipPeer").remove("clipId").remove("clipStatus").apply();
                if(args.has("setting")){
                    String k=args.getString("setting");int n=args.getInt("value");
                    if(!Arrays.asList("goal","delivery","sound","focus","first").contains(k)||
                        (k.equals("first")?(n!=5&&n!=15&&n!=25):n<0||n>3))throw new IllegalArgumentException();
                    p.edit().putInt(k,n).apply();
                    if(k.equals("goal")&&n==1)p.edit().remove("clipTime").remove("clipPeer").remove("clipId").remove("clipStatus").apply();
                    notifications.cancel(83);
                }
                if(args.has("event")){
                    String key=UUID.fromString(args.getString("event")).toString();
                    String answer=args.getString("answer"),context=args.optString("context","");
                    if(!Arrays.asList("是","不是","不确定").contains(answer)||context.length()>18)throw new IllegalArgumentException();
                    String feedback=answer+(context.isEmpty()?"":" · "+context);
                    p.edit().putString("feedbackRev",UUID.randomUUID().toString()).putString("fb"+key,feedback).putInt("review"+LocalDate.now(),1).apply();
                    IO.execute(()->{try{DailyStore.feedback(this,key,feedback);}catch(Exception ex){android.util.Log.w("DailyStore","Feedback archive deferred");}});
                }
                reply(id,Journal.report(p).put("local",Growth.local(p)).put("phone",monitor).put("at",p.getLong("at",0))
                    .put("notices",notifications.areNotificationsEnabled()).put("listening",SyncService.current!=null&&p.contains("peer")).put("radio",SyncService.current==null||!p.contains("peer")?"同步未运行":p.getString("radio","等待同步")),null);return;
            }
            case "watch.summary":{
                JSONObject packet=WristLink.payload(this);
                reply(id,packet.put("state",SyncService.current!=null?WristLink.store(this).getString("radio","等待同步"):"同步未运行").put("synced",WristLink.store(this).getLong("sync",0)),null);return;
            }
            case "care.open":reply(id,new JSONObject().put("show",showCare),null);showCare=false;return;
            case "care.state":reply(id,Care.state(this),null);return;
            case "care.act":
                if(!foreground)throw new IllegalStateException();
                {
                    String op=args.getString("op");
                    SharedPreferences w=WristLink.store(this),c=Care.data(this);
                    long before=Care.state(this).getLong("rest");
                    if(op.equals("rest")&&before<0)c.edit().putString("origin",args.optString("ref","")).putString("practice",args.optString("practice","短休")).apply();
                    String ref=c.getString("origin","");
                    if(op.equals("later")||op.equals("dismiss")){
                        String target=args.optString("ref","");
                        JSONArray previous=Growth.local(w);Growth.record(w,op,target,"");notifications.cancel(83);
                        JSONArray current=Growth.local(w);
                        if(previous.length()>=220)current.put(previous.getJSONObject(0));
                        IO.execute(()->DailyStore.archiveLocal(this,current));
                        if(!target.isEmpty()){reply(id,Care.state(this),null);return;}
                    }
                    if(op.equals("confirm")&&before>=60000){
                        JSONArray previous=Growth.local(w);Growth.record(w,op,ref,c.getString("practice","短休")+" · 已确认");notifications.cancel(83);
                        JSONArray current=Growth.local(w);
                        if(previous.length()>=220)current.put(previous.getJSONObject(0));
                        IO.execute(()->DailyStore.archiveLocal(this,current));
                    }
                    Care.act(this,op,args.optInt("value",0));
                }
                reply(id,Care.state(this),null);return;
            case "care.progress":
                Care.check(this);
                if(InteractionService.running())InteractionService.connected.flush();
                async(id,()->Care.progress(this,db));return;
            case "care.shutdown":stopSync();link.close();Care.finish(this);break;
            case "getDeviceStatus":reply(id,status(),null);return;
            case "getTodayStats":{
                JSONObject stats=new JSONObject().put("monitorMs",monitorMs()).put("at",System.currentTimeMillis())
                    .put("goal",prefs.getInt("goal",3));
                boolean enabled=prefs.getBoolean("usage",false);
                async(id,()->{
                    ScreenIntervals s=enabled?Usage.query(this):null;
                    return stats.put("screenMs",s==null?JSONObject.NULL:s.total);
                }); return;
            }
            case "getBehaviorHistory":async(id,()->timeline.list(args.getInt("days")));return;
            case "cross.status":reply(id,InteractionService.status(this),null);return;
            case "cross.settings":
                if(!foreground)throw new IllegalStateException();
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));break;
            case "cross.select":
                if(!foreground||InteractionService.connected==null||InteractionService.running()||!InteractionService.allowed(this)){
                    reply(id,null,"请检查无障碍服务和通知权限");return;
                }
                chooseApp();break;
            case "cross.stop":InteractionService.stop();break;
            case "dashboard":{
                final boolean tracking=InteractionService.running();
                if(tracking)InteractionService.connected.flush();
                flush();
                final int days=args.getInt("days");
                final boolean enabled=prefs.getBoolean("usage",false);
                final long wall=System.currentTimeMillis();
                async(id,()->{
                    Dashboard d=new Dashboard(days,wall);
                    d.collect(db);
                    return d.result(screens(d,enabled)).put("tracking",tracking);
                });return;
            }
            case "trend":async(id,()->timeline.trend(args.getInt("days")));return;
            case "recordEvent":{
                long t=System.currentTimeMillis();
                async(id,()->{timeline.record(args.getString("label"),args.getString("status"),t);return null;});return;
            }
            case "submitFeedback":
                async(id,()->{timeline.feedback(args.getString("id"),args.getString("status"));return null;});return;
            case "startMonitoring":
                if(!startMonitor()){reply(id,null,"请在前台重试");return;}break;
            case "stopMonitoring":InteractionService.stop();stopMonitor();break;
            case "setPreference":{
                String key=args.getString("key");
                if("screen".equals(key)){
                    boolean value=args.getBoolean("value");
                    if(value&&!Usage.allowed(this)){reply(id,null,"请先授权使用情况访问");return;}
                    prefs.edit().putBoolean("usage",value).apply();
                    IO.execute(screenCache::clear);
                }else if("goal".equals(key)){
                    int value=args.getInt("value");
                    if(value<1||value>4)throw new IllegalArgumentException();
                    prefs.edit().putInt("goal",value).apply();
                }else throw new IllegalArgumentException();
                break;
            }
            case "clearLocalData":
                lab.exit(false);InteractionService.stop();stopMonitor();notifications.cancel(4);
                Care.finish(this);Care.data(this).edit().clear().apply();
                stopSync();synchronized(WristLink.class){link.close();WristLink.store(this).edit().clear().apply();}
                async(id,()->{DailyStore.clear(this);screenCache.clear();PairedData.clear(this);db.clear();if(!prefs.edit().clear().commit())throw new IOException();return null;});return;
            case "openSettings":
                startActivity("usage".equals(args.getString("section"))?new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS):
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));break;
            case "triggerVibration":
                if(vibrator==null||!vibrator.hasVibrator())throw new IllegalStateException();
                vibrator.vibrate(VibrationEffect.createOneShot(Math.max(1,Math.min(500,args.optInt("durationMs",150))),
                    VibrationEffect.DEFAULT_AMPLITUDE));break;
            case "requestPermissions":
                if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                    if(notificationRequest!=-1)throw new IllegalStateException();
                    notificationRequest=id;
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},44);return;
                }
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));break;
            case "testNotification":
                if(!notifications.areNotificationsEnabled())throw new SecurityException();
                notifications.createNotificationChannel(new NotificationChannel("test","测试提醒",NotificationManager.IMPORTANCE_DEFAULT));
                Intent open=new Intent(this,MobileActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
                notifications.notify(4,new Notification.Builder(this,"test").setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle("知微 · 休息提醒").setContentText("已收到本机测试通知。")
                    .setContentIntent(PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE))
                    .setAutoCancel(true).build());break;
            case "minimizeApp":moveTaskToBack(true);break;
            case "export":
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,"MicroSense.json"),9);break;
            case "personal.status":
                async(id,()->Personal.profile(db,null,null));return;
            case "personal.add":{
                long now=SystemClock.elapsedRealtimeNanos();
                float[][] recent=foreground&&signal!=null?signal.windows(now):null;
                if(recent==null||recent.length!=4){
                    reply(id,null,"请先在首页开始监测，保持前台至少 12 秒，需双传感器连续数据");return;
                }
                long end=System.currentTimeMillis()-(now-Math.min(signal.accel.getLast().ns,signal.gyro.getLast().ns))/1000000L;
                int label=args.getInt("label");
                async(id,()->{
                    try{Personal.add(db,label,recent,end);}
                    catch(IllegalStateException e){return new JSONObject().put("error","请间隔 12 秒采集，最多 60 段，已满请先导出并清理");}
                    return Personal.profile(db,null,null);
                });return;
            }
            case "personal.delete":
                async(id,()->{
                    db.getWritableDatabase().delete("samples",args.optBoolean("all")?null:"time=(SELECT max(time) FROM samples)",null);
                    return Personal.profile(db,null,null);
                });return;
            case "personal.export":
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/csv").putExtra(Intent.EXTRA_TITLE,"MicroSense-IMU.csv"),10);break;
            case "wrist":{
                float[][] window=signal==null?null:signal.windows(SystemClock.elapsedRealtimeNanos());
                String reason=!monitor?"请在首页开始监测后再试":!samplingAccel||!samplingGyro?
                    "需要加速度计和陀螺仪":"尚未取得连续的六轴数据，请保持前台监测 4 秒后重试";
                async(id,()->{
                    JSONObject report;
                    try(Scanner in=new Scanner(getAssets().open("wrist.json"),"UTF-8")){
                        report=new JSONObject(in.useDelimiter("\\A").next());
                    }
                    JSONObject result=new JSONObject().put("metrics",report.getJSONObject("pooled"))
                        .put("windows",report.getInt("windows")).put("kind",report.getString("kind"));
                    if(window==null)return result.put("reason",reason);
                    if(wrist==null)wrist=new WristModel(getAssets().open("wrist.bin"));
                    long t=System.nanoTime();
                    double score=wrist.score(window);
                    JSONObject personal=Personal.profile(db,wrist,window);
                    if(personal.has("adjusted"))result.put("adjusted",personal.getDouble("adjusted"));
                    return result.put("seconds",3*window.length).put("threshold",report.getDouble("threshold")).put("score",score).put("ms",(System.nanoTime()-t)/1e6);
                });return;
            }
            case "model":
                async(id,()->{
                    HabitNet net=new HabitNet(getAssets().open("habit.bin"));
                    float[] sample=new float[900];
                    for(int i=2;i<900;i+=6)sample[i]=1;
                    net.predict(sample);
                    long t=System.nanoTime();
                    float[] p=net.predict(sample);
                    return new JSONObject().put("ms",(System.nanoTime()-t)/1e6).put("gate",p[7]);
                });return;
            case "report":
                async(id,()->new JSONObject().put("text",db.report(Timeline.since(args.getInt("days")),true)));return;
            default:
                if(method.startsWith("lab.")){reply(id,lab.call(method,args),null);return;}
                reply(id,null,"当前版本尚未接入该设备");return;
        }
        reply(id,null,null);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants){
        super.onRequestPermissionsResult(code,names,grants);
        if(code==72){
            if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)link.pick();
            else toast("蓝牙授权未开启");
        }
        if(code==44 && notificationRequest!=-1){
            reply(notificationRequest,null,grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED?null:"未获得通知权限，可在应用设置中开启");
            notificationRequest=-1;
        }
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if((code==9||code==10||code==19) && result==RESULT_OK && data!=null && data.getData()!=null){
            IO.execute(()->{
                try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(out==null)throw new IOException();
                    if(code==19){PairedData.export(this,out);toast("已导出配对数据集");}
                    else if(code==10){Personal.export(db,out);toast("已导出标注的手机六轴片段");}
                    else{db.export(out);toast("已导出全部手势实验汇总");}
                }catch(Exception ex){toast("保存失败，请重新选择位置");}
            });
        }
    }
    @Override public void onBackPressed(){js("window.msBack&&msBack()");}
    @Override public void onResume(){
        IO.execute(screenCache::clear);
        super.onResume();foreground=true;
        if(SyncService.current==null&&WristLink.store(this).contains("peer")&&(Build.VERSION.SDK_INT<31||checkSelfPermission("android.permission.BLUETOOTH_CONNECT")==0))link.selected.run();main.removeCallbacks(timers);timers.run();web.onResume();emit("resume",new JSONObject());
    }
    @Override public void onPause(){
        foreground=false;main.removeCallbacks(timers);lab.exit(false);stopMonitor();emit("pause",new JSONObject());web.onPause();super.onPause();
    }
    @Override public void onDestroy(){
        link.close();main.removeCallbacksAndMessages(null);
        web.removeJavascriptInterface("androidBridge");
        ((ViewGroup)web.getParent()).removeView(web);
        web.destroy();web=null;
        IO.execute(db::close);
        super.onDestroy();
    }
}

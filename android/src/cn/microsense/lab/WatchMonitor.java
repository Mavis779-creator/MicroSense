package cn.microsense.lab;

import android.app.*;
import android.content.*;
import android.hardware.*;
import android.os.*;
import java.time.LocalDate;
import java.util.concurrent.*;

public final class WatchMonitor extends android.app.Service implements SensorEventListener {
    static WatchMonitor current;
    static String message="请将手表戴在常用手腕";
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    final Handler main=new Handler(Looper.getMainLooper());
    final WristMotion motion=new WristMotion();
    SignalBuffer buffer=new SignalBuffer();
    SensorManager manager;
    PowerManager power;
    PowerManager.WakeLock lock;
    SharedPreferences stats;
    Sensor wear,accelerometer,gyroscope;
    boolean registered;
    boolean on,verified,batch,saver;
    long start,latest,silent,rest=-1,saved,off,good;
    int batteryStart,missed,pendingHabit;
    String alert="",mode="";
    WristModel model;
    volatile double[][] refs;
    double score=-1;
    History db;
    AutoPipe pipe;
    final Journal.Detector detector=new Journal.Detector(9);
    final Trail trail=new Trail();
    final ClipCache clips=new ClipCache();
    boolean labeling;
    void applyLabel(){
        String id=stats.getString("cameraId","");
        if(labeling||id.isEmpty()||id.equals(stats.getString("cameraAck","")))return;
        long end=stats.getLong("cameraEnd",0);
        int label=stats.getInt("cameraLabel",-1);
        if(System.currentTimeMillis()-end<4000)return;
        float[][] sample=System.currentTimeMillis()-end>ClipCache.TTL?null:clips.ending(end);
        if(sample==null){finishLabel(id,"没有对应的连续佩戴数据");return;}
        if(label==0){
            int near=stats.getInt("cameraNearMs",-1);
            float[] f=WristModel.features(sample[0]);
            double motion=Math.sqrt(f[8]*f[8]+f[9]*f[9]+f[10]*f[10]);
            if(near<600||near>3000||!(motion>=.003&&motion<.16)){
                finishLabel(id,"手嘴靠近或腕部微动不足，未加入目标样本");return;
            }
        }
        labeling=true;
        io.execute(()->{
            try{
                Personal.add(db,label,sample,end);
                main.post(()->{
                    if(current!=this)return;
                    stats.edit().putInt("cal"+LocalDate.now(),1).apply();
                    finishLabel(id,"已校准 · "+Personal.LABELS[label]);reload();
                });
            }catch(Exception ex){main.post(()->finishLabel(id,"未保存，请检查采样间隔和容量"));}
        });
    }
    void finishLabel(String id,String note){
        if(current!=this)return;
        labeling=false;
        stats.edit().putString("cameraAck",id).putString("cameraNote",note).apply();
        if(pipe!=null)pipe.request();
    }
    final WristModel.Sequence sequence=new WristModel.Sequence();
    String lastPrompt="";
    long lastFastSync;
    long promptAt,lastPosture,lastSample;
    boolean ready(){
        double[][] r=refs;
        if(r==null||r[0]==null)return false;
        int n=0;for(int i=1;i<r.length;i++)if(r[i]!=null)n++;
        return n>=3;
    }
    void connect(){
        if(pipe!=null)pipe.stop();
        if(stats.contains("peer")){pipe=new AutoPipe(this,true);pipe.start();}
    }
    void closeEpisode(){
        if(detector.confirmed){detector.annotate(stats);detector.commit(stats,detector.seconds);}
        detector.reset();sequence.reset();trail.reset();
    }
    final int[] pending=new int[WristLink.KEYS.length];
    String day;
    int battery(){
        int n=getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        return n<0||n>100?-1:n;
    }
    long now(){return SystemClock.elapsedRealtime();}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||"stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if("break".equals(i.getAction())||"later".equals(i.getAction())){
            if(current!=this){stopSelf();return START_NOT_STICKY;}
            if(!alert.isEmpty()&&i.getLongExtra("prompt",-1)==promptAt&&rest<0&&now()-promptAt<600000){
                if("break".equals(i.getAction()))takeBreak();else defer();
            }
            return START_NOT_STICKY;
        }
        if(current==this)return START_NOT_STICKY;
        current=this;stats=WristLink.store(this);if(!stats.contains("feedbackRev"))stats.edit().putString("feedbackRev","").apply();day=LocalDate.now().toString();
        start=now();batteryStart=battery();saved=start;
        manager=getSystemService(SensorManager.class);power=getSystemService(PowerManager.class);
        saver=stats.getBoolean("save",false);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("watch","腕部监测",NotificationManager.IMPORTANCE_LOW));
        NotificationChannel reminders=new NotificationChannel("wristQuiet","腕部提醒",NotificationManager.IMPORTANCE_LOW);
        reminders.setSound(null,null);reminders.enableVibration(false);nm.createNotificationChannel(reminders);
        startForeground(8,note("腕部监测中 · 最长两小时","watch"));
        try{
            db=new History(this);
            model=new WristModel(getAssets().open("pair.bin"));model.contrast=new Contrast(getAssets().open("contrast.bin"));model.brief=new Brief(getAssets().open("brief.bin"));
            try{model.temporal=new Temporal(getAssets().open("temporal.bin"));model.temporal.cross=new Temporal(getAssets().open("cross19.bin"));}catch(java.io.IOException unavailable){model.temporal=null;}
            reload();
            wear=manager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT);
            try{verified=wear!=null&&manager.registerListener(this,wear,SensorManager.SENSOR_DELAY_NORMAL);}
            catch(SecurityException unavailable){verified=false;}
            on=!verified;
            Sensor a=manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER,true);
            Sensor g=manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE,true);
            batch=a!=null&&g!=null&&a.getFifoMaxEventCount()>=160&&g.getFifoMaxEventCount()>=160;
            if(!batch){
                a=manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                g=manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            }
            if(a==null||g==null)throw new IllegalStateException();
            accelerometer=a;gyroscope=g;
            if(!batch&&!saver){
                lock=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MicroSense:Wrist");

            }
            updateSensors();
            mode=(saver?"省电 25 Hz":"标准 50 Hz")+(batch?" · 硬件批采":saver?" · 休眠可能缺测":" · 保持处理器");
            message=verified?"等待佩戴信号":"无离腕接口 · 佩戴未核实";
            Journal.add(stats,"监测","腕表开始采样",0,"");flush();connect();
            main.postDelayed(health,15000);
        }catch(Exception ex){message="无法启动，请检查六轴传感器和权限";stopSelf();}
        return START_NOT_STICKY;
    }
    void reload(){
        io.execute(()->{
            try{
                double[][] next=Personal.templates(db,model);
                Brief.Profile profile=model.brief.profile;
                main.post(()->{
                    if(current!=this)return;
                    refs=next;
                    SharedPreferences.Editor e=stats.edit();
                    boolean changed=false;
                    for(int k:WristLink.CAL){
                        int n=profile.counts[k]/4;
                        changed|=stats.getInt("examples/"+k,0)!=n;
                        e.putInt("examples/"+k,n);
                    }
                    changed|=stats.getBoolean("ready",false)!=ready();
                    e.putBoolean("ready",ready()).apply();
                    if(changed&&pipe!=null)pipe.request();
                });
            }catch(Exception ex){refs=null;}
        });
    }
    Notification note(String text,String channel){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,WatchActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,WatchMonitor.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,channel).setContentTitle("知微腕上").setContentText(text)
            .setSmallIcon(getApplicationInfo().icon).setContentIntent(open).setOngoing(channel.equals("watch"))
            .setOnlyAlertOnce(true);
        if("watch".equals(channel))b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止监测",stop).build());
        else{
            b.setTimeoutAfter(600000);
            for(String cmd:new String[]{"break","later"}){
                PendingIntent action=PendingIntent.getService(this,2,new Intent(this,WatchMonitor.class).setAction(cmd)
                    .putExtra("prompt",promptAt),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,
                    cmd.equals("break")?"开始短休":"延后 5 分钟",action).build());
            }
        }
        return b.build();
    }
    String group="";
    int priorSpan;
    void reset(){
        priorSpan=0;
        if(stats!=null)closeEpisode();
        PairedData.gap();clips.clear();buffer=new SignalBuffer();motion.reset();latest=0;score=-1;alert="";
        getSystemService(NotificationManager.class).cancel(9);
    }
    void flush(){
        if(stats==null)return;
        SharedPreferences.Editor e=stats.edit();
        for(int i=0;i<pending.length;i++){
            if(pending[i]==0)continue;
            String k=WristLink.KEYS[i]+day;e.putInt(k,stats.getInt(k,0)+pending[i]);pending[i]=0;
        }
        if(pendingHabit>0){
            String key="habitMs"+day;
            e.putInt(key,stats.getInt(key,0)+pendingHabit);pendingHabit=0;
        }
        e.putBoolean("screenOff",power!=null&&!power.isInteractive()).putBoolean("idle",!on||rest>=0).putBoolean("ready",ready()).putLong("sample",lastSample);
        e.putString("status",current!=this?"监测已停止":rest>=0?"短休中":!verified?"佩戴未知":!on?"离腕或等待佩戴":latest==0?"等待采样":message);
        e.putInt("before",batteryStart).putInt("after",battery()).putLong("runtime",now()-start)
            .putInt("gaps",missed).putString("power",mode).putBoolean("hardware",verified)
            .putBoolean("batch",batch).putBoolean("low",saver).putLong("off",off).putLong("good",good).apply();
        saved=now();
    }
    final Runnable health=new Runnable(){
        @Override public void run(){
            if(current!=WatchMonitor.this)return;
            if(now()-start>=7200000L||(battery()>=0&&battery()<=10)){
                message="已达两小时或低电量，监测已停";stopSelf();return;
            }
            if(on&&rest<0&&now()-latest>10000&&latest!=0){
                reset();missed++;message="采样中断，等待恢复";flush();
            }
            boolean idle=saver||!on||rest>=0;
            if(registered&&latencyUs!=latency())updateSensors();
            if(now()-saved>=(idle?120000:!power.isInteractive()?60000:30000))flush();
            main.postDelayed(this,!on||rest>=0?45000:!power.isInteractive()&&batch?25000:15000);
        }
    };
    int latencyUs;
    int latency(){
        if(!batch)return 400000;
        if(saver)return 4800000;
        if(verified&&stats.getInt("goal",1)>=2&&ready())
            return power!=null&&!power.isInteractive()?1200000:750000;
        return 2600000;
    }
    void updateSensors(){
        if(accelerometer==null)return;
        boolean active=on&&rest<0;
        if(active&&(!registered||latencyUs!=latency())){
            int rate=saver?40000:20000;
            int latency=latency();latencyUs=latency;
            if(!manager.registerListener(this,accelerometer,rate,latency)||!manager.registerListener(this,gyroscope,rate,latency)){
                message="六轴不可用";stopSelf();return;
            }
            registered=true;
        }else if(!active&&registered){
            manager.unregisterListener(this,accelerometer);manager.unregisterListener(this,gyroscope);registered=false;
        }
        if(lock!=null){
            if(!active&&lock.isHeld())lock.release();
            if(active&&!lock.isHeld()&&now()-start<7200000L)lock.acquire(Math.max(1,7200000L-(now()-start)));
        }
    }
    void worn(boolean value){
        if(on==value&&latest!=0)return;
        if(stats!=null)Journal.add(stats,"佩戴",value?"已佩戴":"离腕暂停",0,"");
        if(!value)score=-1;
        on=value;reset();
        updateSensors();
        if(!value){PairedData.end();lastPrompt="";rest=-1;}
        if(stats!=null){flush();if(pipe!=null)pipe.request();}
        message=on?"已佩戴 · 采集中":"已摘表 · 暂停判断";
    }
    @Override public void onAccuracyChanged(Sensor s,int value){}
    @Override public void onSensorChanged(SensorEvent e){
        if(current!=this)return;
        if(now()-start>=7200000L){message="已达两小时，监测已停";stopSelf();return;}
        if(verified&&e.sensor==wear){worn(e.values[0]>.5f);return;}
        if(!on||rest>=0)return;
        buffer.add(e.sensor.getType()==Sensor.TYPE_ACCELEROMETER,e.timestamp,e.values);
        if(buffer.accel.isEmpty()||buffer.gyro.isEmpty())return;
        long ns=Math.min(buffer.accel.getLast().ns,buffer.gyro.getLast().ns),t=ns/1000000;
        if(latest==0){
            if(ns-Math.max(buffer.accel.getFirst().ns,buffer.gyro.getFirst().ns)<2980000000L)return;
        }else if(t-latest<3000)return;
        if(latest>0&&t-latest>3800){missed++;closeEpisode();}
        latest=t;
        int goal=stats.getInt("goal",1);
        double[][] samples=refs;
        boolean habit=verified&&goal>=2&&ready()&&!saver;
        boolean personalize=!saver&&(habit||(samples!=null&&samples.length>12&&samples[12]!=null));
        float[][] windows=buffer.windows(ns,personalize?4:1);
        if(windows==null){PairedData.gap();clips.clear();priorSpan=0;closeEpisode();motion.reset();score=-1;message="等待连续数据";return;}
        if(verified&&on&&!saver)PairedData.sample(stats.getString("peer",""),System.currentTimeMillis()-Math.max(0,now()-t),windows[0]);
        if(verified&&on&&!saver&&goal>=2){
            clips.add(System.currentTimeMillis()-Math.max(0,now()-t),windows[0]);
            applyLabel();
        }else clips.clear();
        boolean writing=false;
        double[] candidate=null;
        float[] latestFeatures=null;
        score=-1;
        if(!saver&&(habit||windows.length==4)){
            if(habit)latestFeatures=WristModel.features(windows[0]);
            double[] z=model.standardize(windows,latestFeatures);candidate=z;
            if(goal>=2)score=model.scoreOf(z);
            if(samples!=null){
                if(goal>=2)score=Personal.adjust(score,z,samples);
                writing=windows.length==4&&Personal.writing(z,samples);
            }
        }
        int grade=motion.update(windows[0],t,true,verified,writing,stats.getInt("first",15));
        message=WristMotion.LABEL[motion.state];
        String date=LocalDate.now().toString();
        if(!day.equals(date)){flush();day=date;}
        if(motion.state!=0){
            lastSample=System.currentTimeMillis()-Math.max(0,now()-t);
            pending[motion.state-1]+=3;
            if(verified&&on)pending[8]+=3;good+=3000;
            if(!power.isInteractive()){pending[7]+=3;off+=3000;}
        }else score=-1;
        if(habit&&on&&candidate!=null&&motion.state!=0){
            pendingHabit+=3000;
            double[] single=windows.length==1?candidate:model.singleWindow(latestFeatures);
            sequence.extended=true;
            boolean hit=motion.state!=WristMotion.STILL&&!writing
                &&!detector.similar(stats,candidate,samples,single)
                &&model.trackFeatures(sequence,t,detector.run,score,candidate,samples,windows[0],windows.length==4,latestFeatures);
            boolean offset=trail.scan(model,windows,samples,t,!hit&&!writing&&detector.run==0,detector);
            if(offset){
                candidate=single=trail.selected;hit=true;sequence.instant=true;sequence.strongAt=t;
            }
            int length=detector.step(t,hit,candidate,hit&&sequence.instant);
            if(hit&&detector.run==1){detector.shortExample=single;detector.trace=0;}
            if(hit&&(!detector.confirmed||detector.newEvent))detector.trace|=trail.bits|(!offset&&sequence.reviewed?16:0);
            if(trail.complete&&detector.confirmed&&t-detector.lastHit<=3000){
                detector.trace|=7;detector.annotate(stats);
            }
            if(length>0){
                boolean changed=length>detector.recorded||detector.trace!=detector.savedTrace;
                detector.annotate(stats);
                detector.commit(stats,length);
                if(changed&&pipe!=null&&now()-lastFastSync>=30000){lastFastSync=now();flush();pipe.request();}
            }
            if(detector.newEvent){
                detector.begin(stats);
                flush();
                if(stats.contains("peer")&&(lastFastSync==0||now()-lastFastSync>=30000)){
                    lastFastSync=now();
                    if(pipe==null)connect();else pipe.request();
                }
            }
        }else closeEpisode();
        if(priorSpan==0||motion.span<priorSpan){
            group=java.util.UUID.randomUUID().toString();lastPosture=-600001;
        }
        priorSpan=motion.span;
        if(verified&&goal!=2&&motion.span>=300&&now()-lastPosture>600000&&motion.state!=WristMotion.STILL){
            Journal.add(stats,"活动",message,motion.span,"",group,Journal.currentScene(stats),0,"");lastPosture=now();
        }
        if(!lastPrompt.isEmpty()&&rest<0){
            org.json.JSONObject response=Scenes.read(stats,"response");
            if(response.optString("id").equals(lastPrompt)&&now()-promptAt<=600000){
                String op=response.optString("op");lastPrompt="";alert="";
                getSystemService(NotificationManager.class).cancel(9);
                if(op.equals("confirm")){motion.reset();priorSpan=0;}
                if(op.equals("later"))motion.grade=0;
                silent=now()+(op.equals("later")?300000:120000);
                return;
            }
        }
        boolean active=verified&&goal!=2&&stats.getBoolean("alertsOn",true);
        if(!alert.isEmpty()&&(motion.span==0||now()-promptAt>=600000||!active||Scenes.action(stats,Math.max(1,motion.grade))==0)){
            alert="";getSystemService(NotificationManager.class).cancel(9);
        }
        if(grade<=0||!active||now()-t>5000)return;
        if(now()<silent){motion.grade=grade-1;return;}
        int code=Scenes.action(stats,grade),mode=code&7;
        String text=new String[]{"","一级 · 换个姿势","二级 · 建议短休","三级 · 暂停重复动作"}[grade];
        String channel=Scenes.LABEL[mode];
        String id=Journal.add(stats,mode==0?"静默":"提醒",message+" · "+text+" · "+(mode==5?"手机卡片 · ":"")+channel,
            motion.span,"",group,Journal.currentScene(stats),grade,channel);
        if(mode==0)return;
        alert=text;pending[6]++;lastPrompt=id;promptAt=now();silent=now()+120000;
        if(mode>=4){flush();connect();return;}
        if(mode==3)getSystemService(NotificationManager.class).notify(9,note(alert,"wristQuiet"));
        if((code&8)!=0){
            try{android.media.Ringtone tone=android.media.RingtoneManager.getRingtone(this,android.media.RingtoneManager.getDefaultUri(2));if(tone!=null)tone.play();}catch(RuntimeException ignored){}
        }
        Vibrator v=getSystemService(Vibrator.class);
        if(mode<3&&v!=null&&v.hasVibrator())v.vibrate(mode==2?VibrationEffect.createWaveform(new long[]{0,45,130,45},-1):VibrationEffect.createOneShot(45,VibrationEffect.DEFAULT_AMPLITUDE));
    }
    void defer(){
        if(lastPrompt.isEmpty()||alert.isEmpty()||rest>=0)return;
        Journal.add(stats,"延后","稍后提醒",0,lastPrompt);lastPrompt="";
        silent=now()+300000L;motion.grade=0;alert="";flush();if(pipe!=null)pipe.request();getSystemService(NotificationManager.class).cancel(9);
    }
    void takeBreak(){
        if(rest<0){
            if(!on)return;
            rest=now();reset();updateSensors();flush();connect();
        }
        else if(now()-rest>=60000){
            if(!on)return;
            boolean linked=!lastPrompt.isEmpty()&&rest>=promptAt&&rest-promptAt<=600000L;
            Journal.add(stats,"休息",linked?"提醒后确认短休":"自主短休",60,linked?lastPrompt:"");
            if(linked)Journal.plus(stats,"linked",System.currentTimeMillis(),1);
            lastPrompt="";pending[5]++;rest=-1;reset();updateSensors();flush();connect();
        }
    }
    void cancelBreak(){
        if(rest<0)return;
        rest=-1;lastPrompt="";reset();updateSensors();flush();connect();
    }
    @Override public void onDestroy(){
        if(current==this){
            if(pipe!=null)pipe.stop();
            if(stats!=null)Journal.add(stats,"监测","腕表结束采样",0,"");
            if(!message.startsWith("无法启动")&&!message.startsWith("已达")&&!message.contains("不可用"))message="监测已停止";
            PairedData.end();current=null;main.removeCallbacksAndMessages(null);
            manager.unregisterListener(this);
            if(lock!=null&&lock.isHeld())lock.release();
            reset();flush();if(db!=null)io.execute(db::close);
            if(stats!=null&&stats.contains("peer")){
                AutoPipe last=new AutoPipe(getApplicationContext(),true);
                last.once=true;last.start();
            }
        }
        super.onDestroy();
    }
}

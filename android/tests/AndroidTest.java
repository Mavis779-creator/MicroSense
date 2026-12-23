package cn.microsense.lab;

import android.app.*;
import android.app.usage.*;
import android.view.*;
import android.widget.TextView;
import android.os.SystemClock;
import java.io.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,36}, manifest=Config.NONE)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class AndroidTest {
    @Test public void visualSelection(){
        java.util.ArrayList<Long> times=new java.util.ArrayList<>();
        java.util.ArrayList<Landmarks.Reading> frames=new java.util.ArrayList<>();
        Landmarks.Reading r=new Landmarks.Reading();r.hand=true;r.distance=.3f;
        for(int i=0;i<=15;i++){times.add(i*250L);frames.add(i<10||i>13?null:r);}
        assertEquals(13,BodySession.suggest(times,frames));
        frames.set(12,null);assertEquals(-1,BodySession.suggest(times,frames));
        frames.set(12,r);times.set(13,3950L);assertEquals(-1,BodySession.suggest(times,frames));
        r.hand=false;assertFalse(r.near());
    }
    private JSONObject pairedExample(double gesture,String side,int delay)throws Exception{
        JSONArray imu=new JSONArray(),v=new JSONArray();
        for(int i=0;i<150;i++){
            imu.put(gesture).put(0).put(1).put(8+gesture).put(0).put(0);
        }
        for(int t=-3000;t<=0;t+=250)v.put(new JSONArray().put(t).put(40).put(0).put(80).put(100).put(80+gesture*40).put(100).put(gesture));
        return new JSONObject().put("id",java.util.UUID.randomUUID().toString()).put("side",side)
                .put("participant","p").put("rttMs",delay).put("frames",v).put("imu",imu);
    }
    @Test public void pairedReviewNoLeakage()throws Exception{
        Fusion.Clip q=new Fusion.Clip(pairedExample(.2,"L",120));
        Fusion.Vote vote=new Fusion.Vote(q);
        vote.add(q,0);
        vote.add(new Fusion.Clip(pairedExample(.19,"R",100)),0);
        vote.add(new Fusion.Clip(pairedExample(.19,"L",460)),0);
        assertTrue(vote.result().contains("8 段"));
        for(int cls=0;cls<4;cls++)for(int n=0;n<2;n++)
            vote.add(new Fusion.Clip(pairedExample(.21+.33*cls+n*.015,"L",100)),Fusion.classes[cls]);
        assertTrue(vote.result().contains("咬指甲"));
        assertFalse(new Fusion.Clip(pairedExample(.22,"L",400)).quality);
    }
    @Test public void alternatingPostureDoesNotAccumulate(){
        BodySession s=new BodySession();Landmarks.Reading r=new Landmarks.Reading();r.eyes=36;r.y=150;
        for(int i=0;i<3;i++)s.update(500*i,r);
        for(int i=3;i<9;i++){r.eyes=i%2==0?50:36;r.y=i%2==0?150:210;s.update(500*i,r);}
        assertEquals(0,s.alerts);s.update(4500,r);s.update(5000,r);assertEquals(1,s.alerts);
        assertEquals(500,s.nearMs);s.recalibrate();assertEquals(0,s.stable);assertEquals(500,s.offsetMs);
    }
    @Test public void visualPosture(){
        BodySession s=new BodySession();Landmarks.Reading r=new Landmarks.Reading();r.eyes=35;r.y=130;
        for(int i=0;i<3;i++)s.update(i*600,r);
        r.eyes=46;s.update(1800,r);s.update(2400,r);assertEquals(0,s.alerts);
        s.update(3000,r);assertEquals(1,s.alerts);assertEquals(600,s.offsetMs);
        r.eyes=35;s.update(3600,r);assertEquals(0,s.recovered);s.update(3800,r);s.update(4000,r);assertEquals(1,s.recovered);
        s.update(4200,null);s.update(5000,r);assertEquals(2800,s.validMs);
        r.tilt=.3f;for(int i=1;i<=3;i++)s.update(5000+600*i,r);
        assertEquals(1,s.alerts);
    }
    @Test public void automaticClipAndWristFusion()throws Exception{
        org.robolectric.android.controller.ServiceController<WatchMonitor> ctrl=Robolectric.buildService(WatchMonitor.class).create();
        WatchMonitor m=ctrl.get();
        m.stats=WristLink.store(m);m.stats.edit().clear().commit();
        m.manager=m.getSystemService(android.hardware.SensorManager.class);
        m.power=m.getSystemService(android.os.PowerManager.class);
        m.start=m.now();m.day=java.time.LocalDate.now().toString();
        WatchMonitor.current=m;m.db=new History(m);m.model=new WristModel(new FileInputStream("assets/pair.bin"));
        m.model.brief=new Brief(new FileInputStream("assets/brief.bin"));
        m.verified=m.on=true;
        long end=System.currentTimeMillis()-6000;
        String id=java.util.UUID.randomUUID().toString();
        android.content.SharedPreferences phone=m.getSharedPreferences("phoneVisual",0);
        phone.edit().putString("peer","watch").putString("clipPeer","watch").putString("clipId",id)
            .putInt("goal",3).putInt("clipNearMs",1250).putInt("clipLabel",0).putLong("clipTime",end).apply();
        JSONObject packet=new JSONObject().put("watchBuild",18);
        Journal.accept(m.stats,AutoPipe.responseFor(phone,packet).put("accepted",System.currentTimeMillis()));
        long t=m.stats.getLong("cameraEnd",0);
        for(int i=0;i<4;i++)m.clips.add(t-(3-i)*3000,new float[900]);
        m.applyLabel();
        assertEquals(id,m.stats.getString("cameraAck",""));assertTrue(m.stats.getString("cameraNote","").contains("未加入"));
        m.clips.clear();id=java.util.UUID.randomUUID().toString();
        phone.edit().putString("clipId",id).apply();
        Journal.accept(m.stats,AutoPipe.responseFor(phone,packet).put("accepted",System.currentTimeMillis()));
        t=m.stats.getLong("cameraEnd",0);
        for(int i=0;i<4;i++){
            float[] v=new float[900];
            for(int k=0;k<150;k++){v[k*6+2]=1;v[k*6]=(float)(.035*Math.sin(k*.4));v[k*6+4]=(float)(7*Math.sin(k*.4));}
            m.clips.add(t-(3-i)*3000,v);
        }
        m.applyLabel();WatchMonitor.io.submit(()->{}).get();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        WatchMonitor.io.submit(()->{}).get();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(id,m.stats.getString("cameraAck",""));assertTrue(m.stats.getString("cameraNote","").contains("已校准"));
        assertNotNull(m.refs[0]);assertEquals(4,m.model.brief.profile.counts[0]);
        m.applyLabel();assertFalse(m.labeling);
        ctrl.destroy();WatchMonitor.io.submit(()->{}).get();
    }
    @Test public void selectedPairRoundTrip()throws Exception{
        Application c=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(c);
        PairedData.clear(c);p.edit().clear().putString("peer","w").commit();
        PairedData.begin("p");
        JSONObject packet=new JSONObject().put("watchBuild",19);
        PairedData.advertise(packet,"p");
        String id=java.util.UUID.randomUUID().toString();
        long now=System.currentTimeMillis(),end=now-10000;
        JSONObject row=new JSONObject().put("schema",1).put("id",id).put("participant",PairedData.subject(p)).put("label",7);
        p.edit().putString("pairRow",row.toString()).putString("pairGrant",packet.getString("collectSession"))
            .putString("pairPeer","w").putLong("pairEnd",end).putString("pairId",id).commit();
        assertTrue(PairedData.pending(p));assertNull(PairedData.request(p,new JSONObject().put("watchBuild",18)));
        JSONObject req=PairedData.request(p,packet);assertNotNull(req);
        now=end+req.getLong("age");
        for(int k=0;k<5;k++){
            float[] v=new float[900];v[0]=k;
            PairedData.sample("p",end+(k-4)*3000,v);
        }
        assertTrue(PairedData.match("p",req,now-600,now).has("error"));
        JSONObject data=PairedData.match("p",req,now-50,now+50);
        assertEquals(4,data.getJSONArray("imu").getDouble(0),0);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();AutoPipe.write(bytes,data);
        JSONObject copy=AutoPipe.read(new ByteArrayInputStream(bytes.toByteArray()));
        PairedData.receive(c,"wrong",copy);assertEquals(0,PairedData.summary(c).getInt("total"));
        PairedData.receive(c,"w",copy);PairedData.receive(c,"w",copy);
        assertEquals(1,PairedData.summary(c).getInt("total"));assertFalse(PairedData.pending(p));
        ByteArrayOutputStream out=new ByteArrayOutputStream();PairedData.export(c,out);
        assertEquals(900,new JSONObject(out.toString("UTF-8")).getJSONArray("imu").length());
        PairedData.end();assertTrue(PairedData.match("p",req,now,now).has("error"));
        PairedData.clear(c);assertEquals(0,PairedData.summary(c).getInt("total"));
    }
    @Test public void cameraAlignment(){
        ClipCache c=new ClipCache();
        for(int i=1;i<=5;i++){
            float[] x=new float[900];for(int k=0;k<150;k++)x[k*6]=(i-1)*150+k;
            c.add(i*3000,x);
        }
        assertNull(c.ending(11000));assertNull(c.ending(15001));
        float[][] v=c.ending(14000);
        assertEquals(699,v[0][149*6],0);assertEquals(100,v[3][0],0);
        c.add(20000,new float[900]);assertNull(c.ending(15000));
    }
    @Test public void cameraSync()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences a=WristLink.store(ctx),b=ctx.getSharedPreferences("watchClip",0);
        long now=System.currentTimeMillis();
        String id=java.util.UUID.randomUUID().toString();
        a.edit().putString("peer","p").putString("clipPeer","p").putString("clipId",id).putInt("goal",3).putInt("clipNearMs",850).putInt("clipLabel",15).putLong("clipTime",now-30000).apply();
        JSONObject packet=new JSONObject().put("watchBuild",16);
        assertFalse(AutoPipe.responseFor(a,packet).has("clipId"));
        packet.put("watchBuild",17);
        JSONObject r=AutoPipe.responseFor(a,packet).put("accepted",now-3000);
        Journal.accept(b,r);assertFalse(b.contains("cameraId"));
        Journal.accept(b,r.put("accepted",now));assertEquals(id,b.getString("cameraId",""));assertEquals(15,b.getInt("cameraLabel",-1));assertEquals(850,b.getInt("cameraNearMs",0));
        b.edit().putString("cameraAck",id).remove("cameraId").apply();Journal.accept(b,r);assertFalse(b.contains("cameraId"));
        a.edit().putString("peer","other").apply();assertFalse(AutoPipe.responseFor(a,packet).has("clipId"));
        a.edit().putString("peer","p").putLong("clipTime",now-181000).apply();assertFalse(AutoPipe.responseFor(a,packet).has("clipId"));
        WristLink.receive(ctx,WristLink.payload(ctx).put("cameraAck",id).put("cameraNote","ok"));
        assertFalse(a.contains("clipTime"));assertEquals("ok",a.getString("clipStatus",""));
    }
    @Test public void sceneAndForest()throws Exception{
        android.content.SharedPreferences a=RuntimeEnvironment.getApplication().getSharedPreferences("scenes",0);
        android.content.SharedPreferences b=RuntimeEnvironment.getApplication().getSharedPreferences("second",0);
        org.json.JSONObject cfg=Scenes.config(a);
        cfg.getJSONArray("slots").put(new JSONObject().put("start",1320).put("end",80).put("days",1).put("id",2));
        Scenes.validate(cfg);
        assertEquals(2,Scenes.scheduled(cfg.getJSONArray("slots"),java.time.LocalDateTime.parse("2026-12-15T01:19"),0));
        assertEquals(0,Scenes.scheduled(cfg.getJSONArray("slots"),java.time.LocalDateTime.parse("2026-12-15T01:20"),0));
        Scenes.select(a,false,2,30);assertEquals(0,Scenes.action(a,2));assertEquals(1,Scenes.action(a,3));
        Journal.accept(b,Journal.response(a));assertEquals(1,Scenes.action(b,3));
        Scenes.select(b,true,4,0);Scenes.select(a,false,3,60);
        a.edit().putString("watchMode",Scenes.read(b,"watchMode").toString()).apply();
        assertTrue(Scenes.state(a).getBoolean("clash"));assertEquals(0,Scenes.action(a,3));
        Scenes.select(a,false,-1,0);assertFalse(Scenes.state(a).getBoolean("clash"));
        for(int i=1;i<=6;i++)b.edit().putInt("rest/2026-10-0"+i,4).apply();
        assertEquals(120,Growth.forest(a,b).getInt("score"));
        a.edit().putInt("review2026-10-07",1).apply();
        for(int n=0;n<2;n++)assertEquals(1,Growth.forest(a,b).getJSONArray("trees").length());
        assertEquals(0,Growth.forest(a,b).getInt("days"));
    }

    @After public void drainDatabaseQueues() throws Exception {
        // Robolectric tears down its database directory after each method. Wait for
        // both activities' queued saves and close() calls before that happens.
        MobileActivity.IO.submit(()->{}).get();
        MainActivity.IO.submit(()->{}).get();
    }
    // Android's binder is unavailable in Robolectric. Emulate only the dynamic service settings.
    @Implements(android.accessibilityservice.AccessibilityService.class)
    public static class ConfiguredService extends org.robolectric.shadows.ShadowAccessibilityService {
        final android.accessibilityservice.AccessibilityServiceInfo info=new android.accessibilityservice.AccessibilityServiceInfo();
        @Implementation protected android.accessibilityservice.AccessibilityServiceInfo getServiceInfo(){return info;}
        @Implementation protected void setServiceInfo(android.accessibilityservice.AccessibilityServiceInfo value){
            info.packageNames=value.packageNames;info.eventTypes=value.eventTypes;
        }
    }
    @Test @Config(shadows={ConfiguredService.class})
    public void selectedAppOnly() throws Exception {
        org.robolectric.android.controller.ServiceController<InteractionService> ctrl=Robolectric.buildService(InteractionService.class).create();
        InteractionService service=ctrl.get();
        service.onServiceConnected();
        assertFalse(InteractionService.running());assertEquals(0,service.getServiceInfo().eventTypes);
        try{service.begin(service.getPackageName());fail();}catch(IllegalStateException expected){}
        service.begin("chosen");
        assertTrue(InteractionService.running());
        assertArrayEquals(new String[]{"chosen"},service.getServiceInfo().packageNames);
        assertEquals(InteractionService.TYPES,service.getServiceInfo().eventTypes);
        NotificationManager manager=service.getSystemService(NotificationManager.class);
        assertEquals(1,manager.getActiveNotifications().length);
        for(String name:new String[]{"another","chosen"}){
            SystemClock.sleep(200);
            android.view.accessibility.AccessibilityEvent e=android.view.accessibility.AccessibilityEvent.obtain(1);
            e.setPackageName(name);e.setEventTime(SystemClock.uptimeMillis());
            service.onAccessibilityEvent(e);
        }
        assertEquals(1,InteractionService.status(service).getInt("clicks"));
        new InteractionService.Stop().onReceive(service,null);
        assertFalse(InteractionService.running());assertEquals(0,service.getServiceInfo().eventTypes);
        assertEquals(0,manager.getActiveNotifications().length);
        ctrl.destroy();
    }
    @Test public void multipleTargets(){
        InteractionSession s=new InteractionSession(new String[]{"a","b"},50,System.currentTimeMillis());
        s.event("a",1,200);s.event("b",1,201);s.event("a",1,202);s.event("c",1,330);
        assertEquals(2,s.clicks);assertEquals(3,s.rawClicks);
        for(String name:new String[]{"a","b","a","c"})s.event(name,4096,400);
        assertEquals(2,s.scrolls);assertEquals(3,s.rawScrolls);
    }
    @Test public void journal() throws Exception {
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=Care.data(ctx);p.edit().clear().commit();
        History h=new History(ctx);h.clear();
        Care.act(ctx,"rest",0);
        Care.act(ctx,"confirm",0);
        assertTrue(p.contains("rest"));
        SystemClock.sleep(60000);Care.act(ctx,"confirm",0);Care.act(ctx,"confirm",0);
        assertFalse(p.contains("rest"));
        Timeline timeline=new Timeline(h);
        for(int i=0;i<2;i++)timeline.record("手部放松","已完成",System.currentTimeMillis());
        timeline.record("起身活动","已跳过",System.currentTimeMillis());
        Care.act(ctx,"rating",6);
        JSONObject r=Care.progress(ctx,h).getJSONArray("rows").getJSONObject(0);
        assertEquals(15,r.getInt("points"));assertEquals(1,r.getInt("rests"));assertEquals(6,r.getInt("rating"));

        Care.finish(ctx);h.close();
    }
    @Test public void levels() throws Exception {
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=Care.data(ctx);p.edit().clear().commit();
        Care.act(ctx,"minutes",5);
        assertEquals(0,Care.level(p,299999));assertEquals(1,Care.level(p,300000));
        assertEquals(2,Care.level(p,900000));assertEquals(3,Care.level(p,1500000));
        Care.Bout b=new Care.Bout();
        for(int i=0;i<59;i++)b.hit(ctx,i*1000,"test");
        b.hit(ctx,92000,"test");assertEquals(1,b.count);
        for(int i=1;i<60;i++)b.hit(ctx,92000+i*1000,"test");
        assertEquals(1,p.getInt("grade",0));
        Care.act(ctx,"toggle",0);
        for(int i=60;i<120;i++)b.hit(ctx,92000+i*1000,"test");
        assertFalse(p.contains("grade"));Care.finish(ctx);
    }
    @Test public void journalTests()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(app);p.edit().clear().apply();
        Journal.Detector d=new Journal.Detector();
        double[] z=new double[112];
        assertEquals(0,d.step(3000,true,z));assertEquals(0,d.step(6000,false,z));
        assertEquals(0,d.step(9000,false,z));
        d.step(12000,true,z);d.step(15000,true,z);d.step(18000,false,z);
        assertEquals(6,d.step(21000,false,z));d.commit(p,6);
        assertEquals(1,Journal.events(p).length());
        String key=Journal.events(p).getJSONObject(0).getString("id");
        p.edit().putString("fb"+key,"不确定").apply();assertFalse(d.similar(p,z,null));
        p.edit().putString("fb"+key,"不是 · 喝水").apply();assertTrue(d.similar(p,z,null));
        assertFalse(Journal.report(p).has("index"));
        String day=java.time.LocalDate.now().toString();
        String past=java.time.LocalDate.now().minusDays(8).toString();
        p.edit().putInt("habitMs"+day,3600000).putInt("habitMs"+past,3600000).putInt("episodes"+past,1).apply();
        assertEquals(25,Journal.report(p).getInt("index"));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        AutoPipe.write(bytes,WristLink.payload(app));
        JSONObject packet=AutoPipe.read(new ByteArrayInputStream(bytes.toByteArray()));
        assertFalse(packet.toString().contains("不是"));
        WristLink.receive(app,packet);WristLink.receive(app,packet);
        assertEquals(1,Journal.events(p).length());
        assertEquals(300000,AutoPipe.retry(20));assertEquals(5000,AutoPipe.retry(0));
        assertTrue(Journal.response(p).getJSONObject("answers").getString(key).contains("喝水"));
        p.edit().clear().apply();
    }
    @Test public void echoSettings() throws Exception {
        Application c=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(c);
        p.edit().clear().putInt("goal",2).putLong("sample",123).putBoolean("ready",true).commit();
        assertFalse(Journal.confirmed(p));
        JSONObject packet=WristLink.payload(c);
        WristLink.receive(c,packet);
        assertTrue(Journal.confirmed(p));
        assertTrue(Journal.report(p).getBoolean("ready"));
        assertEquals(123,Journal.report(p).getLong("sample"));
        assertEquals(7,Journal.report(p).getJSONArray("week").length());
        p.edit().putInt("focus",2).commit();assertFalse(Journal.confirmed(p));
        packet.remove("settings");WristLink.receive(c,packet);assertFalse(Journal.confirmed(p));
        p.edit().clear().commit();
    }
    @Test public void cardsExpireAndRespectBreak() throws Exception {
        JSONArray a=new JSONArray().put(new JSONObject().put("kind","提醒").put("detail","换姿势 · 手机卡片").put("t",1000));
        assertFalse(SyncService.card(a,5000,0).isEmpty());
        assertEquals("",SyncService.card(a,5000,1000));
        assertEquals("",SyncService.card(a,121001,0));
        assertEquals("",SyncService.card(a,900,0));
        a.put(new JSONObject().put("kind","休息"));assertEquals("",SyncService.card(a,5000,0));
    }
    @Test public void feedbackReceipt()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences phone=ctx.getSharedPreferences("phone-test",0),watch=WristLink.store(ctx);
        watch.edit().clear().apply();
        String id=Journal.add(watch,"习惯","候选",9,"");
        phone.edit().putString("journal",Journal.events(watch).toString()).putString("fb"+id,"不是")
            .putString("feedbackRev","rev-one").apply();
        Journal.accept(watch,Journal.response(phone));
        assertEquals("不是",watch.getString("fb"+id,""));
        JSONObject snapshot=WristLink.payload(ctx);
        assertEquals("rev-one",snapshot.getString("echoFeedback"));
        assertEquals(20,snapshot.getInt("watchBuild"));
        watch.edit().clear().apply();
    }
    @Test public void earlyEventKeepsFeedback()throws Exception{
        android.content.SharedPreferences p=RuntimeEnvironment.getApplication().getSharedPreferences("early",0);
        Journal.Detector d=new Journal.Detector(4);double[] z=new double[112];
        d.step(3000,true,z);d.begin(p);assertEquals(0,Journal.events(p).length());
        d.step(6000,true,z);d.begin(p);d.begin(p);
        String id=Journal.events(p).getJSONObject(0).getString("id");
        p.edit().putString("fb"+id,"不是").apply();
        d.step(9000,true,z);d.commit(p,d.seconds);
        assertEquals(1,Journal.events(p).length());
        assertEquals(9,Journal.events(p).getJSONObject(0).getInt("seconds"));
        assertEquals("不是",Journal.report(p).getJSONArray("events").getJSONObject(0).getString("answer"));
        String day=java.time.LocalDate.now().toString();
        assertEquals(1,p.getInt("episodes"+day,0));assertEquals(9,p.getInt("duration"+day,0));
    }
    @Test public void fusionBoundaries(){
        WristModel.Sequence s=new WristModel.Sequence();
        assertFalse(s.fused(3000,0,.9,.3,.5,.6,.08));
        assertTrue(s.fused(6000,0,.1,.24,.5,.55,.6));
        assertFalse(s.fused(9000,1,.2,.15,.4,.5,.4));
        assertTrue(s.fused(15000,2,.2,.15,.4,.5,.4));
        assertFalse(s.fused(21000,3,.2,.15,.4,.5,.4));
    }
    @Test public void weakWindowsNeverStart() {
        WristModel.Sequence s=new WristModel.Sequence();
        assertFalse(s.hit(3000,0,.4,.15,.4,.5));
        assertTrue(s.hit(6000,0,.6,.4,.4,.5));
        assertFalse(s.hit(9000,1,.4,.15,.4,.5));
        assertTrue(s.hit(12000,1,.6,.4,.4,.5));
        assertTrue(s.hit(21000,2,.4,.15,.4,.5));
        assertFalse(s.hit(24000,3,.4,.15,.4,.5));
        assertFalse(s.hit(27000,0,.6,.4,.6,.5));
    }
    @Test public void shortWindowMatchesFullBuffer(){
        SignalBuffer b=new SignalBuffer();
        for(int i=0;i<650;i++){
            float[] xyz={i,0,1};b.add(true,i*20000000L,xyz);b.add(false,i*20000000L,xyz);
        }
        long t=649*20000000L;
        assertArrayEquals(b.windows(t)[0],b.window(t),0);
        assertEquals(1,b.windows(t,1).length);
    }
    @Test public void reconnectHistory()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(ctx);p.edit().clear().commit();
        for(int i=0;i<100;i++)Journal.add(p,"监测","腕部采样",i,"");
        JSONObject full=WristLink.payload(ctx);
        String hash=AutoPipe.digest(full.getJSONArray("journal"));
        ByteArrayOutputStream b=new ByteArrayOutputStream();AutoPipe.write(b,full);
        int before=b.size();b.reset();
        JSONObject packet=WristLink.payload(ctx);
        assertTrue(AutoPipe.compact(packet,hash));
        AutoPipe.write(b,packet);
        assertTrue(b.size()<before);
        System.out.println("sync test bytes "+before+" -> "+b.size());
        assertTrue(AutoPipe.expand(packet,p));
        assertEquals(100,packet.getJSONArray("journal").length());
        AutoPipe.compact(packet,hash);
        p.edit().clear().commit();assertFalse(AutoPipe.expand(packet,p));
        WristLink.receive(ctx,full);assertTrue(AutoPipe.expand(packet,p));
        assertEquals(100,Journal.events(p).length());
        try{AutoPipe.read(new ByteArrayInputStream(new byte[]{0,4,0,0}));fail();}catch(IOException expected){}
        p.edit().clear().commit();
    }
    @Test public void watchPacket() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(app);
        String day=java.time.LocalDate.now().toString();
        p.edit().clear().putInt("still"+day,720).putInt("breaks"+day,2).putInt("screenOff"+day,600).putLong("off",600000L).putInt("before",88).putInt("after",86).apply();
        JSONObject out=WristLink.payload(app);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        new DataOutputStream(bytes).writeUTF(out.toString());
        JSONObject copy=new JSONObject(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())).readUTF());
        p.edit().clear().apply();
        WristLink.receive(app,copy);WristLink.receive(app,copy);
        assertEquals(720,p.getInt("still"+day,0));
        assertEquals(2,p.getInt("breaks"+day,0));
        copy.getJSONArray("rows").getJSONArray(1).put(1,-20);
        try{WristLink.receive(app,copy);fail();}catch(IOException ok){}
        assertEquals(600,p.getInt("screenOff"+day,0));assertEquals(600000L,p.getLong("off",0));assertEquals(86,p.getInt("after",0));
        History db=new History(app);db.clear();
        assertEquals(20,Care.progress(app,db).getInt("points"));db.close();
    }
    @Test public void offWrist(){
        WatchMonitor monitor=Robolectric.buildService(WatchMonitor.class).create().get();
        monitor.on=true;monitor.motion.span=600;monitor.score=.82;
        monitor.buffer.add(true,300,new float[]{1,2,3});
        monitor.worn(false);
        assertFalse(monitor.on);assertEquals(0,monitor.motion.span);assertTrue(monitor.buffer.accel.isEmpty());
        assertTrue(monitor.score<0);
        monitor.worn(true);assertTrue(monitor.on);
    }
    @Test public void screenOffSensorReplay() throws Exception {
        org.robolectric.android.controller.ServiceController<WatchMonitor> ctrl=Robolectric.buildService(WatchMonitor.class).create();
        WatchMonitor m=ctrl.get();
        m.manager=m.getSystemService(android.hardware.SensorManager.class);
        m.power=m.getSystemService(android.os.PowerManager.class);
        Shadows.shadowOf(m.power).setIsInteractive(false);
        m.stats=WristLink.store(m);m.stats.edit().clear().commit();
        m.start=m.now();m.day=java.time.LocalDate.now().toString();
        m.model=new WristModel(new FileInputStream("assets/pair.bin"));
        m.verified=true;
        android.hardware.SensorEvent body=org.robolectric.shadows.ShadowSensorManager.createSensorEvent(1,android.hardware.Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT);
        m.wear=body.sensor;
        WatchMonitor.current=m;
        body.values[0]=1;m.onSensorChanged(body);
        android.hardware.SensorEvent acc=org.robolectric.shadows.ShadowSensorManager.createSensorEvent(3,android.hardware.Sensor.TYPE_ACCELEROMETER);
        android.hardware.SensorEvent gyro=org.robolectric.shadows.ShadowSensorManager.createSensorEvent(3,android.hardware.Sensor.TYPE_GYROSCOPE);
        acc.values[2]=9.80665f;
        for(int i=0;i<1100;i++){
            if(i==800){
                assertEquals(WristMotion.REPEAT,m.motion.state);
                assertTrue(m.score<0);
                m.stats.edit().putInt("goal",3).commit();
            }
            if(i==970){
                assertFalse(m.ready());assertTrue(m.score<0);
                m.refs=new double[16][];
                for(int k=0;k<4;k++)m.refs[k]=new double[112];
                assertTrue(m.ready());
            }
            gyro.values[0]=(float)(.6*Math.sin(i*Math.PI/10));
            acc.timestamp=gyro.timestamp=(3000L+i*20L)*1000000L;
            m.onSensorChanged(acc);m.onSensorChanged(gyro);
        }
        assertTrue(m.on);assertTrue(m.score>=0);
        assertEquals(WristMotion.REPEAT,m.motion.state);
        assertTrue(m.off>=15000);assertEquals(m.off,m.good);
        body.values[0]=0;m.onSensorChanged(body);
        assertFalse(m.on);assertTrue(m.buffer.accel.isEmpty());
        m.flush();assertEquals(m.off,m.stats.getLong("off",0));
        ctrl.destroy();assertNull(WatchMonitor.current);
    }
    @Test public void briefVetoAndDuration(){
        Brief.Result e=new Brief.Result();
        e.prob=.6;e.angle=5;e.other=10;e.pos=.54;e.near=.58;
        assertTrue(e.fast(.4));
        e.confuser=.55;
        assertFalse(e.fast(.4));assertFalse(e.allow());
        e.confuser=100;e.angle=14;assertFalse(e.fast(.7));
        Journal.Detector detector=new Journal.Detector(6);
        detector.step(3000,true,null);detector.step(6000,false,null);detector.step(9000,true,null);
        assertEquals(6,detector.seconds);
        for(int i=4;i<9;i++)assertEquals(0,detector.step(i*3000L,false,null));
        assertEquals(6,detector.step(27000,false,null));
    }
    @Test public void shortEpisodeAndSync()throws Exception{
        android.content.SharedPreferences p=WristLink.store(RuntimeEnvironment.getApplication());
        p.edit().clear().apply();
        assertEquals(90000,AutoPipe.interval(p));
        p.edit().putBoolean("screenOff",true).apply();assertEquals(120000,AutoPipe.interval(p));
        p.edit().putBoolean("idle",true).apply();assertEquals(300000,AutoPipe.interval(p));
        Journal.Detector d=new Journal.Detector(9);
        d.step(3000,true,new double[112],true);assertTrue(d.newEvent);d.begin(p);
        assertEquals(3,Journal.events(p).getJSONObject(0).getInt("seconds"));
        for(int i=2;i<=8;i++)d.step(i*3000L,false,null);
        d.step(27000,true,new double[112],true);assertFalse(d.newEvent);
        for(int i=10;i<=17;i++)assertEquals(0,d.step(i*3000L,false,null));
        int seconds=d.step(54000,false,null);assertEquals(6,seconds);d.commit(p,seconds);
        assertEquals(1,Journal.events(p).length());assertEquals(6,Journal.events(p).getJSONObject(0).getInt("seconds"));
        p.edit().clear().apply();
    }
    @Test public void shortFeedbackRevocation()throws Exception{
        android.content.SharedPreferences p=RuntimeEnvironment.getApplication().getSharedPreferences("short15",0);
        p.edit().clear().apply();
        Journal.Detector d=new Journal.Detector(9);
        double[] a=new double[112],b=new double[112];
        java.util.Arrays.fill(b,1);
        d.step(3000,true,a,true);d.shortExample=b;d.begin(p);
        String id=Journal.events(p).getJSONObject(0).getString("id");
        p.edit().putString("fb"+id,"不是 · 托腮").putString("feedbackRev","1").apply();
        assertTrue(d.similar(p,b,null,b));
        p.edit().putString("fb"+id,"不确定").putString("feedbackRev","2").apply();
        assertFalse(d.similar(p,b,null,b));
    }
    @Test public void personalShortNegatives()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        Brief brief=new Brief(new FileInputStream("assets/brief.bin"));
        Brief.Profile profile=brief.new Profile();
        float[] a=new float[900],b=new float[900],c=new float[900];
        for(int i=0;i<900;i+=6){a[i]=1;b[i+1]=1;c[i+2]=1;}
        profile.add(0,new float[][]{a});
        profile.add(8,new float[][]{b,a,a,a});profile.add(15,new float[][]{c,a,a,a});
        assertTrue(profile.compare(WristModel.features(b)).personalReject);
        assertTrue(profile.compare(WristModel.features(c)).personalReject);
        assertFalse(profile.compare(WristModel.features(a)).personalReject);
    }
    @Test public void syncOnlyCounts()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(ctx);
        p.edit().clear().putInt("examples/15",3).apply();
        JSONObject packet=WristLink.payload(ctx);
        p.edit().clear().apply();WristLink.receive(ctx,packet);
        assertEquals(3,Journal.report(p).getJSONArray("sampleCounts").getInt(3));
        packet.getJSONArray("sampleCounts").put(2,60);
        try{WristLink.receive(ctx,packet);fail();}catch(java.io.IOException expected){}
        p.edit().clear().apply();
    }
    @Test public void trailStagesAndGaps(){
        Trail p=new Trail();
        p.observe(1000,40,20);p.observe(2000,8,90);p.observe(3000,6,12);p.observe(4000,55,75);
        assertTrue(p.complete);
        p.reset();p.observe(1000,45,20);p.observe(2000,6,32);p.observe(5000,60,75);
        assertFalse(p.complete);
        p.reset();p.observe(1000,45,20);p.observe(2000,6,100);p.observe(3000,6,0);p.observe(4000,45,70);
        assertFalse(p.complete);
        float[] a=new float[900],b=new float[900];
        for(int i=0;i<900;i++){a[i]=i;b[i]=i+900;}
        for(int n=1;n<=2;n++){
            float[] x=Trail.shifted(a,b,n);
            for(int i=0;i<900;i++)assertEquals(i+300*n,x[i],0);
        }
    }
    @Test public void ackedFeedbackAndTrace()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences p=WristLink.store(ctx);
        p.edit().clear().apply();
        Journal.Detector d=new Journal.Detector(9);d.step(3000,true,new double[112],true);
        d.trace=3;d.begin(p);String id=d.active;
        d.trace=7;d.annotate(p);d.commit(p,3);
        JSONObject packet=WristLink.payload(ctx);
        assertEquals(7,packet.getJSONArray("journal").getJSONObject(0).getInt("trace"));
        p.edit().putString("fb"+id,"不是").putString("feedbackRev","r1").apply();
        assertTrue(AutoPipe.responseFor(p,packet).getJSONObject("answers").has(id));
        packet.put("echoFeedback","r1");
        assertEquals(0,AutoPipe.responseFor(p,packet).getJSONObject("answers").length());
        p.edit().putString("feedbackRev","r2").apply();
        assertTrue(AutoPipe.responseFor(p,packet).getJSONObject("answers").has(id));
        p.edit().clear().apply();
    }
    @Test public void directGate(){
        Brief.Result e=new Brief.Result();e.pos=.5;e.neg=.8;e.near=.51;e.angle=5;e.other=20;e.prob=.64;
        assertTrue(WristModel.Sequence.direct(e,.4,.38,.45,.5,.6,.5));
        assertFalse(WristModel.Sequence.direct(e,.14,.38,.45,.5,.6,.5));
        e.confuser=.38;
        assertFalse(WristModel.Sequence.direct(e,.4,.38,.45,.5,.6,.5));
    }
    @Test public void receiptTimeDoesNotMove()throws Exception{
        Application ctx=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences w=WristLink.store(ctx);w.edit().clear().apply();
        String key=Journal.add(w,"习惯","测试",6,"");
        JSONObject packet=WristLink.payload(ctx);
        WristLink.receive(ctx,packet);
        long first=w.getLong("rx/"+key,0);
        assertTrue(first>0);WristLink.receive(ctx,packet);assertEquals(first,w.getLong("rx/"+key,0));
        assertEquals(first,Journal.report(w).getJSONArray("events").getJSONObject(0).getLong("received"));
        w.edit().clear().apply();
    }
    @Test public void watchUi(){
        try(ActivityController<WatchActivity> c=Robolectric.buildActivity(WatchActivity.class).setup()){
            WatchActivity a=c.get();
            assertTrue(a.start.isEnabled());assertFalse(a.rest.isEnabled());
            c.pause().resume();
        }
    }
    @Test public void personalSamples() throws Exception {
        Application app=RuntimeEnvironment.getApplication();History db=new History(app);db.clear();
        float[][] signal=new float[4][900];
        for(int i=0;i<4;i++){
            signal[1][0]=i;
            Personal.add(db,i,signal,12000*(i+1));
        }
        WristModel model=new WristModel(new FileInputStream("assets/wrist.bin"));
        JSONObject v=Personal.profile(db,model,signal);
        assertTrue(v.getBoolean("ready"));assertTrue(v.has("adjusted"));assertEquals(4,v.getInt("total"));
        try{Personal.add(db,0,signal,49000);fail();}catch(IllegalStateException expected){}
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();Personal.export(db,bytes);
        assertEquals(2401,bytes.toString("UTF-8").split("\n").length);
        db.getWritableDatabase().delete("samples","time=(SELECT max(time) FROM samples)",null);
        assertFalse(Personal.profile(db,model,signal).getBoolean("ready"));
        db.clear();assertEquals(0,Personal.profile(db,null,null).getInt("total"));db.close();
    }
    @Test public void upgradeFrom06(){
        Application app=RuntimeEnvironment.getApplication();app.deleteDatabase("experiments.db");
        android.database.sqlite.SQLiteDatabase old=app.openOrCreateDatabase("experiments.db",0,null);
        old.execSQL("CREATE TABLE outside(token TEXT PRIMARY KEY,clicks INTEGER)");
        old.execSQL("INSERT INTO outside VALUES('x',16)");old.setVersion(4);old.close();
        History h=new History(app);
        assertEquals(5,h.getReadableDatabase().getVersion());
        assertEquals(16,android.database.DatabaseUtils.longForQuery(h.getReadableDatabase(),"SELECT clicks FROM outside",null));
        assertEquals(0,android.database.DatabaseUtils.longForQuery(h.getReadableDatabase(),"SELECT count(*) FROM samples",null));
        h.close();
    }
    @Test public void outsideCounts(){
        InteractionSession s=new InteractionSession("chosen",100,System.currentTimeMillis());
        int tap=android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED;
        int scroll=android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED;
        s.event("other",tap,200);s.event(null,tap,250);s.event("chosen",tap,50);
        s.event("chosen",android.view.accessibility.AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,300);
        s.event("chosen",tap,100+InteractionSession.LIMIT);
        assertEquals(0,s.rawClicks);
        for(long t:new long[]{400,470,550})s.event("chosen",tap,t);
        for(long t:new long[]{500,680,920,1200,1500})s.event("chosen",scroll,t);
        assertEquals(3,s.rawClicks);assertEquals(2,s.clicks);
        assertEquals(5,s.rawScrolls);assertEquals(2,s.scrolls);
        assertFalse(s.snapshot(2000).toString().contains("chosen"));
        assertEquals(InteractionSession.LIMIT,s.snapshot(Long.MAX_VALUE).getAsLong("ms").longValue());
    }
    @Test public void outsideHistory() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        History db=new History(app);
        db.clear();
        long wall=java.time.LocalDate.now().atTime(11,59,30).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        InteractionSession s=new InteractionSession("chosen",0,wall);
        s.event("chosen",1,100);
        db.getWritableDatabase().replaceOrThrow("outside",null,s.snapshot(15000));
        db.getWritableDatabase().replaceOrThrow("outside",null,s.roll(30000));
        s.event("chosen",android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED,31000);
        db.getWritableDatabase().replaceOrThrow("outside",null,s.snapshot(90000));
        for(int days:new int[]{1,7,30}){
            Dashboard d=new Dashboard(days,wall+90000);
            d.collect(db);
            JSONObject o=d.outside;
            assertEquals(90000,o.getLong("ms"));assertEquals(1,o.getInt("clicks"));assertEquals(1,o.getInt("scrolls"));
            assertEquals(0,d.result("未授权").getInt("count"));
            JSONArray series=o.getJSONArray("series");
            if(days==1){
                assertEquals(2,series.getDouble(11),.001);assertEquals(1,series.getDouble(12),.001);
                assertTrue(series.isNull(10));
            }else assertEquals(1.3,series.getDouble(days-1),.001);
        }
        db.clear();Dashboard blank=new Dashboard(1,wall+90000);blank.collect(db);
        assertEquals(0,blank.outside.getLong("ms"));
        db.close();
    }
    @Test public void outsideStopsOnInterruptAndScreenOff() throws Exception {
        org.robolectric.android.controller.ServiceController<InteractionService> ctrl=Robolectric.buildService(InteractionService.class).create();
        InteractionService service=ctrl.get();
        InteractionService.connected=service;
        service.session=new InteractionSession("chosen",SystemClock.uptimeMillis(),System.currentTimeMillis());
        SystemClock.sleep(20);
        service.onInterrupt();assertFalse(InteractionService.running());
        service.session=new InteractionSession("chosen",SystemClock.uptimeMillis(),System.currentTimeMillis());
        service.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF));
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(InteractionService.running());
        ctrl.destroy();assertNull(InteractionService.connected);
    }
    @Test public void upgradeFrom05() throws Exception {
        Application app=RuntimeEnvironment.getApplication();
        app.deleteDatabase("experiments.db");
        android.database.sqlite.SQLiteDatabase old=app.openOrCreateDatabase("experiments.db",0,null);
        old.execSQL("CREATE TABLE monitor(token TEXT PRIMARY KEY,started INTEGER,ms INTEGER,tap INTEGER,swipe INTEGER,peak INTEGER,quiet INTEGER,measured INTEGER)");
        old.execSQL("INSERT INTO monitor VALUES('before',12,55000,7,1,0,0,0)");
        old.setVersion(3);old.close();
        History db=new History(app);
        assertEquals(5,db.getReadableDatabase().getVersion());
        assertEquals(7,android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),"SELECT tap FROM monitor",null));
        assertEquals(0,android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),"SELECT count(*) FROM outside",null));
        db.close();
    }
    @Test public void realDashboard() throws Exception {
        Application ctx=RuntimeEnvironment.getApplication();
        History db=new History(ctx);
        db.clear();
        java.time.ZonedDateTime noon=java.time.LocalDate.now().atTime(12,0).atZone(java.time.ZoneId.systemDefault());
        long wall=noon.toInstant().toEpochMilli();
        Dashboard blank=new Dashboard(1,wall);
        blank.collect(db);
        JSONArray missing=blank.result("未授权").getJSONArray("values");
        for(int i=0;i<4;i++)assertTrue(missing.isNull(i));
        Monitor m=new Monitor(6,wall,0);
        m.observe(Session.Kind.TAP,1000);m.observe(Session.Kind.SWIPE,3000);
        m.observe(Session.Kind.CANCEL,3500);m.observe(Session.Kind.TAP,12000);
        for(int i=0;i<750;i++)m.acceleration(new float[]{0,0,9.8f},i*100);
        for(int i=0;i<2;i++)db.getWritableDatabase().replaceOrThrow("monitor",null,m.snapshot(75000));
        Session lab=new Session(0,wall,20,true);
        lab.covered=true;lab.observe(Session.Kind.TAP,20);lab.stop(5000);
        db.save(lab.id,lab.wall,History.encode(lab));
        Dashboard d=new Dashboard(1,wall+75000);
        d.collect(db);
        d.range(wall-30000,wall+50000);
        JSONObject result=d.result("可用");
        try(Writer out=new OutputStreamWriter(new FileOutputStream("build/dashboard-"+android.os.Build.VERSION.SDK_INT+".json"),"UTF-8")){
            out.write(result.toString());
        }
        JSONArray values=result.getJSONArray("values");
        assertEquals(3,result.getInt("count"));assertEquals(2.4,values.getDouble(0),1e-6);
        assertEquals(2000,values.getLong(1));assertEquals(80000,values.getLong(2));assertEquals(1,values.getInt(3));
        assertEquals(30000,d.screen[11]);assertEquals(50000,d.screen[12]);
        assertEquals(24,result.getJSONArray("series").getJSONArray(0).length());
        for(int days:new int[]{7,30}){
            Dashboard p=new Dashboard(days,wall+75000);p.collect(db);
            assertEquals(3,p.counts[days-1]);assertEquals(days,p.size);
        }
        db.clear();Dashboard empty=new Dashboard(7,wall+75000);empty.collect(db);
        assertEquals(0,empty.result("未授权").getLong("ms"));
        db.close();
    }
    @Test public void lifeCycle() throws Exception {
        try(ActivityController<MobileActivity> c=Robolectric.buildActivity(MobileActivity.class).setup()){
            MobileActivity a=c.get();
            MobileActivity.IO.submit(()->a.db.clear()).get();
            assertTrue(a.startMonitor());
            a.counters.observe(Session.Kind.TAP,a.elapsed());
            SystemClock.sleep(1000);
            a.flush();
            c.pause().resume();
            MobileActivity.IO.submit(()->{}).get();
            assertFalse(a.monitor);assertNull(a.signal);assertNull(a.counters);
            Dashboard d=new Dashboard(1,System.currentTimeMillis());
            d.collect(a.db);
            assertEquals(1,d.result("未授权").getInt("count"));
            a.screenCache.put(1,d);
            a.screens(new Dashboard(1,System.currentTimeMillis()),false);
            assertTrue(a.screenCache.isEmpty());
        }
    }
    @Test public void upgradeFrom04() throws Exception {
        Application ctx=RuntimeEnvironment.getApplication();
        ctx.deleteDatabase("experiments.db");
        android.database.sqlite.SQLiteDatabase v2=ctx.openOrCreateDatabase("experiments.db",0,null);
        v2.execSQL("CREATE TABLE rounds(id TEXT PRIMARY KEY, started INTEGER, body TEXT NOT NULL)");
        v2.execSQL("CREATE TABLE timeline(id INTEGER PRIMARY KEY AUTOINCREMENT,time INTEGER,label TEXT,status TEXT)");
        v2.execSQL("INSERT INTO timeline(time,label,status) VALUES(?,?,?)",new Object[]{System.currentTimeMillis(),"手部放松","已完成"});
        v2.setVersion(2);v2.close();
        History db=new History(ctx);
        assertTrue(new Timeline(db).list(1).toString().contains("手部放松"));
        assertEquals(5,db.getReadableDatabase().getVersion());
        new Dashboard(30,System.currentTimeMillis()).collect(db);
        db.close();
    }
    @Test public void integratedHost() throws Exception {
        try(ActivityController<MobileActivity> c=Robolectric.buildActivity(MobileActivity.class).setup()){
            MobileActivity a=c.get();
            assertEquals(MobileActivity.ORIGIN+"/index.html",a.web.getUrl());
            assertFalse(a.web.getSettings().getAllowFileAccess());
            assertFalse(a.web.getSettings().getAllowContentAccess());
            assertEquals(404,a.resource(android.net.Uri.parse("https://example.com/index.html")).getStatusCode());
            assertEquals(404,a.resource(android.net.Uri.parse(MobileActivity.ORIGIN+"/../habit.bin")).getStatusCode());
            a.dispatch(10,"setPreference",new JSONObject().put("key","goal").put("value",2));
            assertEquals(2,a.prefs.getInt("goal",3));
            assertFalse(a.status().getBoolean("connected"));
            a.dispatch(11,"recordEvent",new JSONObject().put("label","喝水").put("status","已标注"));
            MobileActivity.IO.submit(()->{}).get();
            assertEquals("喝水",a.timeline.list(1).getJSONArray("events").getJSONObject(0).getString("label"));
            a.dispatch(12,"clearLocalData",new JSONObject());
            MobileActivity.IO.submit(()->{}).get();
            assertEquals(0,a.timeline.list(1).getJSONArray("events").length());
            assertEquals(3,a.prefs.getInt("goal",3));
        }
    }
    @Test public void integratedTrial() throws Exception {
        try(ActivityController<MobileActivity> c=Robolectric.buildActivity(MobileActivity.class).setup()){
            MobileActivity a=c.get();
            a.lab.call("lab.settings",new JSONObject().put("limit",5).put("alerts",true));
            String id=a.lab.call("lab.start",new JSONObject().put("mode","FREE")).getString("id");
            a.lab.call("lab.rect",new JSONObject().put("id",id).put("x",0.1).put("r",0.9).put("y",0.4).put("b",1.2));
            for(int i=0;i<=5;i++){
                SystemClock.sleep(100);
                long t=SystemClock.uptimeMillis();
                float x=i==0?12:180;
                MotionEvent down=MotionEvent.obtain(t,t,0,x,300,0);
                MotionEvent up=MotionEvent.obtain(t,t+1,1,i==5?300:x,300,0);
                a.lab.touch(down,400); a.lab.touch(up,400);
                down.recycle(); up.recycle();
            }
            assertEquals(4,a.lab.s.counts[0]); assertEquals(1,a.lab.s.counts[1]);
            a.lab.call("lab.answer",new JSONObject().put("id",id).put("ref","e2").put("response","snooze"));
            c.pause().resume();
            assertNull(a.lab.s);
            MobileActivity.IO.submit(()->{}).get();
            String records=a.timeline.list(7).toString();
            assertTrue(records,records.contains("点击 4 · 滑动 1") && records.contains("延后"));
            JSONObject graph=a.timeline.trend(7);
            assertEquals(4,graph.getInt("taps"));assertEquals(1,graph.getInt("swipes"));
            assertEquals(5,graph.getJSONArray("bars").getInt(6));
            assertEquals(24,a.timeline.trend(1).getJSONArray("bars").length());
            assertEquals(30,a.timeline.trend(30).getJSONArray("bars").length());
        }
    }
    @Test public void upgrade() throws Exception {
        Application context=RuntimeEnvironment.getApplication();
        context.deleteDatabase("experiments.db");
        android.database.sqlite.SQLiteDatabase old=context.openOrCreateDatabase("experiments.db",0,null);
        old.execSQL("CREATE TABLE rounds(id TEXT PRIMARY KEY, started INTEGER, body TEXT NOT NULL)");
        Session s=new Session(0,System.currentTimeMillis(),5,false);
        s.observe(Session.Kind.TAP,50);s.stop(100);
        old.execSQL("INSERT INTO rounds VALUES(?,?,?)",new Object[]{s.id,s.wall,History.encode(s)});
        old.setVersion(1);old.close();
        History h=new History(context);
        Timeline t=new Timeline(h);
        t.record("手部放松","已完成",System.currentTimeMillis());
        assertEquals(2,t.list(1).getJSONArray("events").length());
        assertTrue(t.list(1).toString().contains("点击 1"));
        h.close();
    }
    @Test public void storage() throws Exception {
        Application context=RuntimeEnvironment.getApplication();
        Session s=new Session(0,123,5,true);
        for(int i=1;i<=5;i++) s.observe(Session.Kind.TAP,500*i);
        s.respond(s.pending.id,"snooze",2800);
        History h=new History(context);
        h.clear();
        h.save(s.id,s.wall,History.encode(s));
        s.stop(3000);
        h.save(s.id,s.wall,History.encode(s));
        h.close();
        h=new History(context);
        String report=h.report(0,true);
        assertTrue(report,report.contains("1 轮    点击 5 次"));
        assertTrue(report.contains("延后 1"));
        assertTrue(report.contains("300 毫秒"));
        assertTrue(h.report(124,true).contains("暂无记录"));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        h.export(out);
        JSONArray rounds=new JSONObject(out.toString("UTF-8")).getJSONArray("sessions");
        assertEquals(1,rounds.length());
        JSONArray log=rounds.getJSONObject(0).getJSONArray("events");
        assertEquals("e1",log.getJSONObject(1).getString("ref"));
        assertEquals("e2",log.getJSONObject(2).getString("ref"));
        assertTrue(log.getJSONObject(log.length()-1).getJSONObject("payload").isNull("count"));
        for (Session.Mode mode:Session.Mode.values()) {
            if (mode==Session.Mode.FREE) continue;
            Session trial=new Session(0,200+mode.ordinal(),20,true,mode);
            if (mode==Session.Mode.IDLE60) trial.stop(60000);
            else {
                for (int j=1;j<=20;j++) trial.observe(mode==Session.Mode.TAP20 ?
                    Session.Kind.TAP : Session.Kind.SWIPE,j*200);
                trial.completed=true;
                trial.stop(5000);
            }
            h.save(trial.id,trial.wall,History.encode(trial));
        }
        assertTrue(h.report(0,true).contains("与目标差 0"));
        assertTrue(h.report(0,true).contains("误触 0"));
        h.export(new FileOutputStream("build/test-export-"+android.os.Build.VERSION.SDK_INT+".json"));
        h.clear();
        assertTrue(h.report(0,true).contains("暂无记录"));
        h.close();
    }
    @Test public void usagePermissionDenied() {
        Application context=RuntimeEnvironment.getApplication();
        AppOpsManager ops=context.getSystemService(AppOpsManager.class);
        Shadows.shadowOf(ops).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),context.getPackageName(), AppOpsManager.MODE_IGNORED);
        assertTrue(Usage.read(context).startsWith("不可用"));
    }
    @Test public void usagePermissionGrantedThenRevoked() {
        Application context=RuntimeEnvironment.getApplication();
        AppOpsManager ops=context.getSystemService(AppOpsManager.class);
        Shadows.shadowOf(ops).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),context.getPackageName(),AppOpsManager.MODE_ALLOWED);
        UsageStatsManager usage=context.getSystemService(UsageStatsManager.class);
        long noon=java.time.LocalDate.now().atTime(12,0).atZone(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli();
        SystemClock.setCurrentTimeMillis(noon);
        long end=System.currentTimeMillis();
        Shadows.shadowOf(usage).addEvent("test", end-96000,UsageEvents.Event.SCREEN_INTERACTIVE);
        Shadows.shadowOf(usage).addEvent("test", end-6000,UsageEvents.Event.SCREEN_NON_INTERACTIVE);
        String report=Usage.read(context);
        assertTrue(report,report.startsWith("累计 1 分 30 秒"));
        Shadows.shadowOf(ops).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),context.getPackageName(),AppOpsManager.MODE_IGNORED);
        assertTrue(Usage.read(context).startsWith("不可用"));
    }
    private TextView find(View v,String prefix) {
        if(v instanceof TextView && ((TextView)v).getText().toString().startsWith(prefix)) return (TextView)v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) {
                TextView child=find(group.getChildAt(i),prefix);
                if(child!=null) return child;
            }
        }
        return null;
    }
    private TextView view(Activity a,String prefix) {
        TextView v=find(a.getWindow().getDecorView(),prefix);
        assertNotNull(prefix,v); return v;
    }
    private void touch(View target,int action,int x) {
        long now=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(now,now,action,x,4,0);
        target.dispatchTouchEvent(e); e.recycle();
    }
    @Test public void flow() {
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a=c.get();
            view(a,"改善").performClick();
            view(a,"5 次").performClick();
            view(a,"开始手势实验").performClick();
            View pad=view(a,"在此点击");
            for(int i=0;i<5;i++) {
                SystemClock.sleep(120);
                touch(pad,0,5);
                touch(pad,1,i==4?200:5);
            }
            view(a,"点击 4     滑动 1");
            view(a,"延后 60").performClick();
            view(a,"在此点击");
            c.pause().resume();
            view(a,"今日概览");
            view(a,"行为").performClick();
            view(a,"导出全部");
            view(a,"我的").performClick();
            view(a,"清除本地数据");
        }
    }
    @Test public void trial() {
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a=c.get();
            view(a,"点击 20 次").performClick();
            View pad=view(a,"在此点击");
            for(int i=0;i<20;i++) {
                SystemClock.sleep(120);
                touch(pad,0,5); touch(pad,1,5);
            }
            view(a,"已手动完成").performClick();
            view(a,"行为时间轴");
            view(a,"首页").performClick();
            view(a,"静置 60").performClick();
            view(a,"请勿操作");
            c.pause().resume();
            view(a,"今日概览");
        }
    }
}

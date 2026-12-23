package cn.microsense.lab;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.os.SystemClock;
import android.provider.Settings;
import java.time.*;
import org.json.*;

/** Main-thread reminder state. Digital prompts and watch summaries remain separate. */
public final class Care extends BroadcastReceiver {
    static final String[] LEVELS={"计时中","一级 · 放松握持","二级 · 建议短休","三级 · 建议暂停本轮"};
    static final long MIN=60000;
    static final int ALERT=72;
    static SharedPreferences data(Context c){return c.getSharedPreferences("care07",0);}
    static int boot(Context c){return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,0);}
    static long now(){return SystemClock.elapsedRealtime();}
    static String today(){return LocalDate.now().toString();}
    static int interval(SharedPreferences p){return p.getInt("minutes",15);}
    static long threshold(SharedPreferences p,int level){return (interval(p)+10L*(level-1))*MIN;}
    static int level(SharedPreferences p,long ms){
        for(int i=3;i>=1;i--)if(ms>=threshold(p,i))return i;
        return 0;
    }
    static PendingIntent pending(Context c,String action){
        return PendingIntent.getBroadcast(c,0,new Intent(c,Care.class).setAction(action),PendingIntent.FLAG_IMMUTABLE);
    }
    static NotificationManager manager(Context c){return c.getSystemService(NotificationManager.class);}
    static boolean permitted(Context c){
        NotificationChannel ch=manager(c).getNotificationChannel("breaks");
        return manager(c).areNotificationsEnabled()&&(ch==null||ch.getImportance()>0);
    }
    static Notification.Action button(Context c,String text,String action){
        return new Notification.Action.Builder((android.graphics.drawable.Icon)null,text,pending(c,action)).build();
    }
    static Notification.Builder note(Context c,String channel){
        Intent launch=new Intent(c,MobileActivity.class).setAction("care.open")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(c,channel).setSmallIcon(c.getApplicationInfo().icon)
            .setContentIntent(PendingIntent.getActivity(c,71,launch,PendingIntent.FLAG_IMMUTABLE));
    }
    static void cancel(Context c){
        manager(c).cancel(ALERT);
    }
    static void alert(Context c,int grade,String source){
        SharedPreferences p=data(c);
        SharedPreferences wrist=WristLink.store(c);
        try{
            int scene=Scenes.state(wrist).getInt("id");
            if(scene==1||scene==2||scene==4||wrist.contains("peer")&&System.currentTimeMillis()-wrist.getLong("sample",0)<180000)return;
        }catch(Exception ex){return;}
        if(!p.getBoolean("enabled",true)||p.getLong("mute",0)>now()||p.contains("rest"))return;
        String k="prompt"+today();
        p.edit().putInt(k,p.getInt(k,0)+1).putInt("grade",grade).putString("source",source).putLong("at",now()).apply();
        if(!permitted(c))return;
        manager(c).createNotificationChannel(new NotificationChannel("breaks","分级休息提醒",NotificationManager.IMPORTANCE_DEFAULT));
        manager(c).notify(ALERT,note(c,"breaks").setContentTitle(source+" · "+LEVELS[grade])
            .setContentText("按使用时长或操作次数提醒，可稍后处理").setTimeoutAfter(5*MIN)
            .addAction(button(c,"开始短休","rest")).addAction(button(c,"延后 5 分钟","later"))
            .addAction(button(c,"忽略","dismiss")).build());
    }
    static void check(Context c){
        SharedPreferences p=data(c);
        if(p.getInt("boot",boot(c))!=boot(c)){
            cancel(c);p.edit().putInt("boot",boot(c)).remove("rest")
                .remove("mute").remove("grade").apply();return;
        }
    }
    static void finish(Context c){
        cancel(c);data(c).edit().remove("grade").remove("rest").remove("mute").apply();
    }
    static void act(Context c,String op,int value){
        SharedPreferences p=data(c);
        check(c);
        long t=now();
        SharedPreferences.Editor e=p.edit().putInt("boot",boot(c));
        switch(op){
            case "later":
            case "dismiss":
                if(!p.contains("grade"))return;
                if(op.equals("later"))e.putLong("mute",t+5*MIN);
                else e.putLong("mute",t+2*MIN);
                e.remove("grade");manager(c).cancel(ALERT);break;
            case "rest":
                if(p.contains("rest"))return;
                e.putLong("rest",t).remove("grade");manager(c).cancel(ALERT);break;
            case "abort":e.remove("rest");break;
            case "confirm":{
                if(!p.contains("rest")||t-p.getLong("rest",t)<MIN)return;
                String key="rest/"+today();e.remove("origin").remove("practice");
                e.putInt(key,p.getInt(key,0)+1).remove("rest")
                    .putLong("mute",t+2*MIN);break;
            }
            case "rating":
                if(value<0||value>10)throw new IllegalArgumentException();
                e.putInt("rating"+today(),value);break;
            case "minutes":
                if(value!=5&&value!=15&&value!=25)throw new IllegalArgumentException();
                e.putInt("minutes",value);break;
            case "toggle":
                e.putBoolean("enabled",!p.getBoolean("enabled",true)).remove("grade");
                manager(c).cancel(ALERT);break;
            default:throw new IllegalArgumentException();
        }
        e.apply();
    }
    @Override public void onReceive(Context c,Intent i){
        act(c,i.getAction(),0);
    }
    // Only foreground gestures or coalesced events count. Quiet periods break a run.
    static final class Bout {
        long last=-1,first;
        int count,sent;
        void hit(Context c,long t,String source){
            if(last<0||t-last>=30000||t<last){first=t;count=sent=0;}
            last=t;count++;
            SharedPreferences p=data(c);
            if(p.contains("rest")){count=sent=0;first=t;return;}
            int grade=Math.max(level(p,t-first),Math.min(3,count/60));
            if(grade>sent&&t>=p.getLong("mute",0)&&p.getBoolean("enabled",true)){
                sent=grade;alert(c,grade,source);
            }
        }
    }
    static JSONObject state(Context c)throws JSONException{
        check(c);
        SharedPreferences p=data(c);
        long t=now();
        return new JSONObject().put("practice",p.getString("practice","短休")).put("rest",p.contains("rest")?t-p.getLong("rest",t):-1)
            .put("rating",p.getInt("rating"+today(),-1)).put("enabled",p.getBoolean("enabled",true))
            .put("minutes",interval(p)).put("permission",permitted(c)).put("mute",Math.max(0,p.getLong("mute",0)-t))
            .put("notice",p.contains("grade")&&t-p.getLong("at",0)<5*MIN?p.getString("source","")+" · "+LEVELS[p.getInt("grade",0)]:"");
    }
    static JSONObject progress(Context c,History db)throws JSONException{
        SharedPreferences p=data(c); LocalDate date=LocalDate.now();
        ZoneId zone=ZoneId.systemDefault();
        int[] tasks=new int[30];long[] digital=new long[30];
        long start=date.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli();
        String[] args={Long.toString(start)};
        java.util.Set<String> unique=new java.util.HashSet<>();
        try(Cursor cur=db.getReadableDatabase().rawQuery("SELECT time,label FROM timeline WHERE time>=? AND status='已完成'",args)){
            while(cur.moveToNext()){
                int j=(int)(date.toEpochDay()-Instant.ofEpochMilli(cur.getLong(0)).atZone(zone).toLocalDate().toEpochDay());
                if(j>=0&&j<30&&unique.add(j+"/"+cur.getString(1)))tasks[j]++;
            }
        }
        try(Cursor cur=db.getReadableDatabase().rawQuery("SELECT started,clicks+scrolls FROM outside WHERE started>=?",args)){
            while(cur.moveToNext()){
                int j=(int)(date.toEpochDay()-Instant.ofEpochMilli(cur.getLong(0)).atZone(zone).toLocalDate().toEpochDay());
                if(j>=0&&j<30)digital[j]+=cur.getLong(1);
            }
        }
        int sum=0,streak=0,days=0;
        JSONArray rows=new JSONArray();
        for(int j=0;j<30;j++){
            String key=date.minusDays(j).toString();
            SharedPreferences w=WristLink.store(c);
            long writing=w.getInt("writing"+key,0)*1000L;
            long hand=writing+1000L*(w.getInt("fixed"+key,0)+w.getInt("repeat"+key,0));
            int rests=p.getInt("rest/"+key,0)+w.getInt("breaks"+key,0),points=tasks[j]*5+Math.min(3,rests)*10+(w.getInt("cal"+key,0)>0?5:0)+(w.getInt("review"+key,0)>0?5:0);
            sum+=points;if(points>0){days++;if(streak==j)streak++;}
            rows.put(new JSONObject().put("date",key).put("tasks",tasks[j]).put("rests",rests)
                .put("poseNear",w.getLong("poseNear"+key,0)).put("poseDown",w.getLong("poseDown"+key,0)).put("poseLean",w.getLong("poseLean"+key,0))
                .put("poseMs",w.getLong("poseMs"+key,0)).put("offsetMs",w.getLong("offsetMs"+key,0))
                .put("poseAlerts",w.getInt("poseAlerts"+key,0)).put("poseReturn",w.getInt("poseReturn"+key,0))
                .put("fixedSec",w.getInt("fixed"+key,0)).put("repeatSec",w.getInt("repeat"+key,0))
                .put("points",points).put("hand",hand).put("writing",writing).put("digital",digital[j])
                .put("still",w.getInt("still"+key,0)*1000L).put("rating",p.getInt("rating"+key,-1)).put("prompts",p.getInt("prompt"+key,0)+w.getInt("alerts"+key,0)));
        }
        SharedPreferences w=WristLink.store(c);JSONObject forest=Growth.forest(w,p);
        for(int i=0;i<rows.length();i++){
            JSONObject r=rows.getJSONObject(i);String d=r.getString("date");
            r.put("valid",w.getInt("valid"+d,0)).put("ms",w.getInt("habitMs"+d,0)).put("count",w.getInt("episodes"+d,0))
                .put("linked",w.getInt("linked"+d,0)+forest.getJSONObject("links").optInt(d))
                .put("rests",r.getInt("rests")-w.getInt("dup"+d,0));
        }
        return new JSONObject().put("forest",forest).put("rows",rows).put("points",sum).put("streak",streak).put("days",days);
    }
}

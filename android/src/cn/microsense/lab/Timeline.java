package cn.microsense.lab;

import android.content.ContentValues;
import android.database.Cursor;
import java.time.*;
import java.util.*;
import org.json.*;

/** Maps the app's task records and lab sessions to the original Vue history contract. */
final class Timeline {
    final History db;
    Timeline(History db) { this.db=db; }
    static long since(int days) {
        if(days!=1 && days!=7 && days!=30) throw new IllegalArgumentException();
        return LocalDate.now().minusDays(days-1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
    void record(String label,String status,long time) {
        boolean mark="已标注".equals(status) && Arrays.asList("咬指甲","抠嘴唇","喝水","托腮","扶眼镜").contains(label);
        boolean task=("已完成".equals(status)||"已跳过".equals(status)) &&
            Arrays.asList("手部放松","起身活动","用眼休息","替代动作训练").contains(label);
        if(!mark && !task) throw new IllegalArgumentException();
        ContentValues cv=new ContentValues();
        cv.put("time",time); cv.put("label",label); cv.put("status",status);
        db.getWritableDatabase().insertOrThrow("timeline",null,cv);
    }
    void feedback(String id,String status) {
        if(!"已确认".equals(status) && !"已排除".equals(status)) throw new IllegalArgumentException();
        ContentValues cv=new ContentValues();
        cv.put("status",status);
        if(db.getWritableDatabase().update("timeline",cv,"id=? AND status='疑似'",new String[]{id})!=1)
            throw new IllegalStateException("这条记录已处理或不存在");
    }
    private static JSONObject item(String id,long time,String label,String status) throws JSONException {
        return new JSONObject().put("id",id).put("time",time).put("label",label).put("status",status);
    }
    JSONObject trend(int days) throws JSONException {
        long from=since(days);
        int[] bars=new int[days==1?24:days];
        int rounds=0,taps=0,swipes=0,excluded=0;
        ZoneId zone=ZoneId.systemDefault();
        long first=Instant.ofEpochMilli(from).atZone(zone).toLocalDate().toEpochDay();
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT started,body FROM rounds WHERE started>=?",
                new String[]{String.valueOf(from)})){
            while(c.moveToNext()){
                ZonedDateTime start=Instant.ofEpochMilli(c.getLong(0)).atZone(zone);
                int bin=days==1?start.getHour():(int)(start.toLocalDate().toEpochDay()-first);
                JSONObject r=new JSONObject(c.getString(1));
                if(bin<0 || bin>=bars.length || !r.optBoolean("closed") ||
                    (!"FREE".equals(r.optString("mode","FREE")) && !r.optBoolean("protocol_completed"))){
                    excluded++;continue;
                }
                rounds++;
                JSONArray log=r.getJSONArray("events");
                for(int j=0;j<log.length();j++){
                    JSONObject e=log.getJSONObject(j),p=e.getJSONObject("payload");
                    if(!"interaction_summary".equals(e.getString("type")))continue;
                    int n=p.optInt("count",0);
                    if("tap".equals(p.optString("kind")))taps+=n;
                    else if("swipe".equals(p.optString("kind")))swipes+=n;
                    else continue;
                    bars[bin]+=n;
                }
            }
        }
        return new JSONObject().put("bars",new JSONArray(bars)).put("rounds",rounds)
            .put("taps",taps).put("swipes",swipes).put("excluded",excluded);
    }
    JSONObject list(int days) throws JSONException {
        String[] args={String.valueOf(since(days))};
        List<JSONObject> items=new ArrayList<>();
        try(Cursor c=db.getReadableDatabase().rawQuery(
             "SELECT id,time,label,status FROM timeline WHERE time>=? ORDER BY time DESC,id DESC LIMIT 500",args)){
            while(c.moveToNext()) items.add(item(c.getString(0),c.getLong(1),c.getString(2),c.getString(3)));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
             "SELECT id,started,body FROM rounds WHERE started>=? ORDER BY started DESC LIMIT 500",args)){
            while(c.moveToNext()){
                JSONObject r=new JSONObject(c.getString(2));
                String id=c.getString(0);
                long start=c.getLong(1);
                int taps=0,swipes=0;
                JSONArray events=r.getJSONArray("events");
                for(int j=0;j<events.length();j++){
                    JSONObject e=events.getJSONObject(j), p=e.getJSONObject("payload");
                    long time=start+e.getLong("elapsed_ms");
                    String key=id+"/"+e.getString("id");
                    switch(e.getString("type")){
                        case "interaction_summary":
                            if("tap".equals(p.optString("kind"))) taps=p.getInt("count");
                            if("swipe".equals(p.optString("kind"))) swipes=p.getInt("count");
                            break;
                        case "reminder": items.add(item(key,time,"连续操作","提醒"));break;
                        case "feedback": items.add(item(key,time,"休息反馈",History.response(p.getString("response"))));break;
                        case "timer": items.add(item(key,time,"休息计时","elapsed".equals(p.optString("state"))?"计时结束":"中断"));break;
                    }
                }
                Session.Mode mode=Session.Mode.valueOf(r.optString("mode","FREE"));
                boolean done=r.optBoolean("closed") && (mode==Session.Mode.FREE || r.optBoolean("protocol_completed"));
                items.add(item(id,start+r.getLong("duration_ms"),"点击 "+taps+" · 滑动 "+swipes,done?"实验记录":"未完成"));
            }
        }
        items.sort((a,b)->Long.compare(b.optLong("time"),a.optLong("time")));
        return new JSONObject().put("events",new JSONArray(items.subList(0,Math.min(500,items.size()))));
    }
}

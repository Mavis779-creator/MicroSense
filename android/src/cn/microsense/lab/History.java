package cn.microsense.lab;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** One atomic snapshot per session. All SQLite calls are on the single IO executor. */
final class History extends SQLiteOpenHelper {
    History(Context context) { super(context,"experiments.db",null,5); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE rounds(id TEXT PRIMARY KEY, started INTEGER, body TEXT NOT NULL)");
        db.execSQL("CREATE INDEX recent ON rounds(started DESC)");
        createTimeline(db);
        createMonitor(db);
        createOutside(db);
        createSamples(db);
    }
    private void createSamples(SQLiteDatabase db){
        db.execSQL("CREATE TABLE samples(time INTEGER PRIMARY KEY,label INTEGER NOT NULL,imu BLOB NOT NULL)");
    }
    private void createOutside(SQLiteDatabase db){
        db.execSQL("CREATE TABLE outside(token TEXT PRIMARY KEY,started INTEGER,ms INTEGER,clicks INTEGER,scrolls INTEGER,rawClicks INTEGER,rawScrolls INTEGER)");
        db.execSQL("CREATE INDEX outside_time ON outside(started)");
    }
    private void createMonitor(SQLiteDatabase db){
        db.execSQL("CREATE TABLE monitor(token TEXT PRIMARY KEY,started INTEGER,ms INTEGER,tap INTEGER,swipe INTEGER,peak INTEGER,quiet INTEGER,measured INTEGER)");
        db.execSQL("CREATE INDEX monitor_time ON monitor(started)");
    }
    private void createTimeline(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE timeline(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, label TEXT NOT NULL, status TEXT NOT NULL)");
        db.execSQL("CREATE INDEX by_time ON timeline(time DESC)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to) {
        if(from<2)createTimeline(db);
        if(from<3)createMonitor(db);
        if(from<4)createOutside(db);
        if(from<5)createSamples(db);
    }
    static final String[] KINDS={"tap","swipe","cancel","multi","hold","ui_click_event","ui_scroll_event"};
    static String encode(Session s) {
        try {
            JSONArray events = new JSONArray();
            JSONObject row = new JSONObject().put("session_id",s.id).put("synthetic",false)
                .put("covered",s.covered)
                .put("mode",s.mode.name()).put("protocol_completed",s.completed)
                .put("android_api",android.os.Build.VERSION.SDK_INT)
                .put("duration_ms",s.elapsed).put("longest_ms",s.longest).put("closed",s.closed)
                .put("limit",s.limit).put("alerts",s.alerts).put("events",events);
            for (Session.Event e:s.events) {
                JSONObject p = new JSONObject();
                String source;
                switch(e.type) {
                    case "interaction_summary":
                        source="android";
                        p.put("kind",e.value).put("count",e.count).put("window_ms",e.latency);
                        break;
                    case "reminder":
                        source="policy";
                        p.put("rule_version","lab-v1").put("channel","phone").put("action",e.value);
                        break;
                    case "feedback":
                        source="user";
                        p.put("response",e.value).put("latency_ms",e.latency);
                        break;
                    default:
                        source="policy"; p.put("state",e.value);
                }
                events.put(new JSONObject().put("id",e.id).put("elapsed_ms",e.ms)
                    .put("source",source).put("type",e.type).put("ref",e.ref).put("payload",p));
            }
            long ms=Math.max(1,s.elapsed);
            for (int i=0;i<KINDS.length;i++) {
                JSONObject p=new JSONObject().put("kind",KINDS[i]).put("window_ms",ms);
                if (i<5) p.put("count",s.counts[i]);
                else p.put("count",JSONObject.NULL).put("missing_reason","not_collected");
                events.put(new JSONObject().put("id","s"+i).put("elapsed_ms",ms).put("source","android")
                    .put("type","interaction_summary").put("payload",p));
            }
            return row.toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    void save(String id,long wall,String snapshot) {
        ContentValues cv=new ContentValues();
        cv.put("id",id); cv.put("started",wall); cv.put("body",snapshot);
        if (getWritableDatabase().replaceOrThrow("rounds",null,cv)<0)
            throw new SQLiteException("write failed");
    }
    void clear() {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("rounds",null,null);
            db.delete("timeline",null,null);
            db.delete("monitor",null,null);
            db.delete("outside",null,null);
            db.delete("samples",null,null);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    void export(OutputStream stream) throws IOException {
        try (Writer writer=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8));
             Cursor c=getReadableDatabase().rawQuery("SELECT body FROM rounds ORDER BY started",null)) {
            writer.write("{\"schema\":\"microsense-lab-1\",\"sessions\":[");
            while (c.moveToNext()) {
                if (!c.isFirst()) writer.write(",");
                writer.write(c.getString(0));
            }
            writer.write("]}");
        }
    }

    static String response(String key) {
        switch(key) {
            case "accept": return "接受休息";
            case "snooze": return "延后";
            case "false_positive": return "标记误报";
            default: return "忽略";
        }
    }
    String report(long since, boolean details) throws JSONException {
        long total=0, longest=0, taps=0, swipes=0, latency=0;
        int rounds=0, offers=0, replies=0, accepts=0, later=0, wrong=0;
        StringBuilder lines=new StringBuilder();
        SimpleDateFormat date = new SimpleDateFormat("MM/dd  HH:mm",Locale.CHINA);
        try (Cursor c=getReadableDatabase().rawQuery(
                "SELECT started,body FROM rounds WHERE started>=? ORDER BY started DESC",
                new String[]{Long.toString(since)})) {
            while (c.moveToNext()) {
                rounds++;
                JSONObject r=new JSONObject(c.getString(1));
                total+=r.getLong("duration_ms");
                longest=Math.max(longest,r.getLong("longest_ms"));
                JSONArray events=r.getJSONArray("events");
                int tap=0,swipe=0;
                StringBuilder flow=new StringBuilder();
                for (int i=0;i<events.length();i++) {
                    JSONObject e=events.getJSONObject(i), p=e.getJSONObject("payload");
                    String stamp="\n+"+e.getLong("elapsed_ms")/1000+" 秒    ";
                    switch (e.getString("type")) {
                        case "interaction_summary":
                            if ("tap".equals(p.getString("kind"))) tap=p.getInt("count");
                            if ("swipe".equals(p.getString("kind"))) swipe=p.getInt("count");
                            if ("continuous_gesture".equals(p.getString("kind")))
                                flow.append(stamp).append("连续操作 ").append(p.getInt("count")).append(" 次");
                            break;
                        case "reminder": offers++; flow.append(stamp).append("提示休息"); break;
                        case "feedback":
                            String key=p.getString("response");
                            replies++; latency+=p.getLong("latency_ms");
                            if ("accept".equals(key)) accepts++;
                            if ("snooze".equals(key)) later++;
                            if ("false_positive".equals(key)) wrong++;
                            flow.append(stamp).append(response(key)); break;
                        case "timer":
                            flow.append(stamp).append(p.getString("state").equals("elapsed")
                                ? "计时结束" : "计时中断");
                    }
                }
                taps+=tap; swipes+=swipe;
                Session.Mode mode=Session.Mode.valueOf(r.optString("mode","FREE"));
                if(mode!=Session.Mode.FREE) {
                    String result="未完成";
                    if(r.optBoolean("protocol_completed")) {
                        int delta=mode==Session.Mode.TAP20 ? tap-20 : mode==Session.Mode.SWIPE20 ? swipe-20 : tap+swipe;
                        result=mode==Session.Mode.IDLE60 ? "误触 "+delta : "与目标差 "+(delta>0?"+":"")+delta;
                    }
                    flow.insert(0,"\n"+mode.title+" · "+result);
                }
                if (details && rounds<=30) lines.append("\n\n").append(date.format(new Date(c.getLong(0))))
                    .append("    ").append(Usage.duration(r.getLong("duration_ms")))
                    .append(r.getBoolean("closed")?"":" · 中断快照")
                    .append("\n点击 ").append(tap).append("    滑动 ").append(swipe).append(flow);
            }
        }
        if (rounds==0) return "暂无记录。请在首页开始一轮采集。";
        return rounds+" 轮    点击 "+taps+" 次    滑动 "+swipes+" 次\n测量 "+Usage.duration(total)
            +"    最长连续 "+Usage.duration(longest)+"\n提醒 "+offers+"    接受 "+accepts
            +"    延后 "+later+"    误报 "+wrong+"\n未响应 "+(offers-replies)
            +"    平均响应 "+(replies==0?"—":(latency/replies)+" 毫秒")
            +(details ? "\n\n最近 "+Math.min(30,rounds)+" 轮 · 按开始时间归档"+lines : "");
    }
}

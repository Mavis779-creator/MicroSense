package cn.microsense.lab;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.time.*;
import java.util.*;
import org.json.*;

/** Phone-only daily archive. All entry points share the WristLink lock with sync and erase. */
final class DailyStore extends SQLiteOpenHelper {
    static final String[] MOODS={"愉快","平静","紧张","烦躁","低落","无聊","疲惫","其他"};
    static final String[] SCENES={"学习","工作","会议","休闲","社交","日常","通勤","其他","未记录"};
    DailyStore(Context c){super(c.getApplicationContext(),"daily_insights.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE events(id TEXT PRIMARY KEY,t INTEGER NOT NULL,body TEXT NOT NULL)");
        db.execSQL("CREATE INDEX events_time ON events(t)");
        db.execSQL("CREATE TABLE emotions(id TEXT PRIMARY KEY,t INTEGER NOT NULL,body TEXT NOT NULL)");
        db.execSQL("CREATE INDEX emotions_time ON emotions(t)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to){throw new IllegalStateException("unsupported migration");}
    private static void save(SQLiteDatabase db,String table,JSONObject item)throws JSONException{
        ContentValues cv=new ContentValues();
        cv.put("id",UUID.fromString(item.getString("id")).toString());
        cv.put("t",item.getLong("t"));cv.put("body",item.toString());
        db.replaceOrThrow(table,null,cv);
    }
    private static JSONObject get(SQLiteDatabase db,String table,String id)throws JSONException{
        try(Cursor c=db.query(table,new String[]{"body"},"id=?",new String[]{id},null,null,null)){
            return c.moveToFirst()?new JSONObject(c.getString(0)):null;
        }
    }
    private static JSONArray range(SQLiteDatabase db,String table,long from,long until)throws JSONException{
        JSONArray result=new JSONArray();
        try(Cursor c=db.query(table,new String[]{"body"},"t>=? AND t<?",
            new String[]{Long.toString(from),Long.toString(until)},null,null,"t ASC,id ASC")){
            while(c.moveToNext())result.put(new JSONObject(c.getString(0)));
        }
        return result;
    }
    // Import only event summaries, never sensor samples, camera frames or raw interaction data.
    private static void capture(SQLiteDatabase db,SharedPreferences p)throws JSONException{
        db.beginTransaction();
        try{
            for(String source:new String[]{"watch","phone"}){
                JSONArray events=source.equals("watch")?Journal.events(p):new JSONArray(p.getString("localLog","[]"));
                for(int i=0;i<events.length();i++){
                    JSONObject raw=events.getJSONObject(i);
                    JSONObject event=new JSONObject(raw,new String[]{"id","t","kind","detail","scene","seconds","ref","level","channel"});
                    String id=event.getString("id");
                    event.put("source",source);
                    JSONObject old=get(db,"events",id);
                    if(p.contains("fb"+id))event.put("answer",p.getString("fb"+id,""));
                    else if(old!=null&&old.has("answer"))event.put("answer",old.getString("answer"));
                    if(source.equals("watch")){
                        long received=p.getLong("rx/"+id,old==null?0:old.optLong("received",0));
                        if(received>0)event.put("received",received);
                    }
                    if(old==null||!old.toString().equals(event.toString()))save(db,"events",event);
                }
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    static void archiveLocal(Context c,JSONArray log){
        synchronized(WristLink.class){
            try(DailyStore store=new DailyStore(c)){
                SQLiteDatabase db=store.getWritableDatabase();
                db.beginTransaction();
                try{
                    for(int i=0;i<log.length();i++){
                        JSONObject item=log.getJSONObject(i).put("source","phone");
                        if(get(db,"events",item.getString("id"))==null)save(db,"events",item);
                    }
                    db.setTransactionSuccessful();
                }finally{db.endTransaction();}
            }catch(Exception ex){android.util.Log.w("DailyStore","Local archive deferred");}
        }
    }
    static void capture(Context c)throws JSONException{
        synchronized(WristLink.class){
            try(DailyStore store=new DailyStore(c)){capture(store.getWritableDatabase(),WristLink.store(c));}
        }
    }
    static void feedback(Context c,String id,String answer)throws JSONException{
        synchronized(WristLink.class){
            try(DailyStore store=new DailyStore(c)){
                SQLiteDatabase db=store.getWritableDatabase();
                JSONObject event=get(db,"events",id);
                if(event!=null){event.put("answer",answer);save(db,"events",event);}
            }
        }
    }
    static JSONObject day(Context c,String value)throws JSONException{
        synchronized(WristLink.class){
            LocalDate day=LocalDate.parse(value);
            if(day.isAfter(LocalDate.now()))throw new IllegalArgumentException();
            ZoneId zone=ZoneId.systemDefault();
            long from=day.atStartOfDay(zone).toInstant().toEpochMilli();
            long until=day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            SharedPreferences p=WristLink.store(c);
            try(DailyStore store=new DailyStore(c)){
                SQLiteDatabase db=store.getWritableDatabase();
                capture(db,p);
                return new JSONObject().put("date",day.toString())
                    .put("events",range(db,"events",from,until))
                    .put("emotions",range(db,"emotions",from,until))
                    .put("validSeconds",p.contains("valid"+day)?p.getInt("valid"+day,0):JSONObject.NULL)
                    .put("lastSync",p.getLong("sync",0));
            }
        }
    }
    static JSONObject addEmotion(Context c,JSONObject args)throws JSONException{
        synchronized(WristLink.class){
            String mood=args.getString("mood"),scene=args.getString("scene"),note=args.optString("note","").trim();
            int intensity=args.optInt("intensity",0);
            String eventId=args.optString("eventId","");
            long now=System.currentTimeMillis(),t=args.optLong("t",now);
            if(!Arrays.asList(MOODS).contains(mood)||!Arrays.asList(SCENES).contains(scene)
                ||intensity<0||intensity>5||note.length()>160||t<=0||t>now)throw new IllegalArgumentException();
            try(DailyStore store=new DailyStore(c)){
                SQLiteDatabase db=store.getWritableDatabase();
                capture(db,WristLink.store(c));
                if(!eventId.isEmpty()){
                    JSONObject event=get(db,"events",UUID.fromString(eventId).toString());
                    if(event==null||!"习惯".equals(event.optString("kind")))throw new IllegalArgumentException();
                    t=event.getLong("t");
                    if(t<=0||t>now)throw new IllegalArgumentException();
                }
                JSONObject item=new JSONObject().put("id",UUID.randomUUID().toString()).put("t",t)
                    .put("created",now).put("mood",mood).put("scene",scene).put("intensity",intensity)
                    .put("note",note).put("eventId",eventId);
                // At most one self-report per behavior; later submissions replace the prior link.
                db.beginTransaction();
                try{
                    if(!eventId.isEmpty()){
                        long start=Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()
                            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
                        JSONArray sameDay=range(db,"emotions",start,t+1);
                        for(int i=0;i<sameDay.length();i++){
                            JSONObject old=sameDay.getJSONObject(i);
                            if(eventId.equals(old.optString("eventId")))
                                db.delete("emotions","id=?",new String[]{old.getString("id")});
                        }
                    }
                    save(db,"emotions",item);db.setTransactionSuccessful();
                }finally{db.endTransaction();}
                return item;
            }
        }
    }
    static void removeEmotion(Context c,String id){
        synchronized(WristLink.class){
            try(DailyStore store=new DailyStore(c)){
                store.getWritableDatabase().delete("emotions","id=?",new String[]{UUID.fromString(id).toString()});
            }
        }
    }
    static void clear(Context c){
        synchronized(WristLink.class){
            if(c.getDatabasePath("daily_insights.db").exists()&&!c.deleteDatabase("daily_insights.db"))
                throw new IllegalStateException("Cannot clear daily archive");
        }
    }
}

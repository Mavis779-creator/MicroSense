package cn.microsense.lab;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
import java.util.*;

/** Participant-selected three-second windows, separate from personal templates. */
final class PairedData {
    static final int TTL=180000;
    static final ClipCache cache=new ClipCache();
    static long expires;
    static String peer="",session="";
    static synchronized void end(){
        expires=0;peer=session="";cache.clear();
    }
    static synchronized void begin(String device){
        end();
        if(device.isEmpty())return;
        peer=device;expires=SystemClock.elapsedRealtime()+1800000;
        session=UUID.randomUUID().toString();
    }
    static synchronized int remaining(String device){
        if(expires<=SystemClock.elapsedRealtime()||!peer.equals(device)){end();return 0;}
        return (int)(expires-SystemClock.elapsedRealtime());
    }
    static synchronized void sample(String device,long t,float[] data){
        if(remaining(device)>0)cache.add(t,data.clone());
    }
    static synchronized void gap(){cache.clear();}
    static synchronized void advertise(JSONObject packet,String address)throws JSONException{
        int ttl=remaining(address);
        packet.put("collectMs",ttl).put("collectSession",ttl>0?session:"");
    }
    static synchronized JSONObject match(String address,JSONObject request,long sent,long now)throws Exception{
        JSONObject out=new JSONObject().put("pairId",request.getString("pairId"));
        long age=request.getLong("age"),rtt=now-sent;
        if(remaining(address)<=0||!session.equals(request.getString("session")))return out.put("error","手表采集已关闭");
        if(rtt<0||rtt>500||age<0||age>TTL)return out.put("error","时间对齐超限").put("retry",true);
        long at=sent+rtt/2-age;
        if(!cache.blocks.isEmpty()&&at>cache.blocks.getLast().end)return out.put("error","等待采样完成").put("retry",true);
        float[][] blocks=cache.ending(at);
        if(blocks==null)return out.put("error","缺少连续佩戴数据，请保持采样后重拍");
        JSONArray imu=new JSONArray();
        for(float v:blocks[0])imu.put((double)v);
        return out.put("imu",imu).put("rttMs",rtt);
    }
    static boolean pending(SharedPreferences p){
        long age=System.currentTimeMillis()-p.getLong("pairEnd",0);
        return age>=0&&age<TTL&&p.contains("pairRow");
    }
    static boolean ready(SharedPreferences p){
        return p.contains("peer")&&p.getInt("watchBuild",0)>=19&&p.getBoolean("hardware",false)
            &&!p.getBoolean("low",false)&&p.getLong("grantUntil",0)>System.currentTimeMillis()
            &&p.getString("peer","").equals(p.getString("grantPeer",""))&&!p.getString("grant","").isEmpty();
    }
    static JSONObject request(SharedPreferences p,JSONObject packet)throws JSONException{
        if(!pending(p)||packet.optInt("watchBuild",0)<19||!p.contains("peer")
            ||!p.getString("peer","").equals(p.getString("pairPeer",""))
            ||!p.getString("pairGrant","").equals(packet.optString("collectSession","")))return null;
        return new JSONObject().put("pairId",p.getString("pairId","")).put("session",packet.optString("collectSession"))
            .put("age",System.currentTimeMillis()-p.getLong("pairEnd",0));
    }
    static String subject(SharedPreferences p){
        if(!p.contains("participant"))p.edit().putString("participant",UUID.randomUUID().toString()).apply();
        return p.getString("participant","");
    }
    static void cancel(SharedPreferences p,String status){
        p.edit().remove("pairRow").remove("pairId").remove("pairPeer").remove("pairEnd")
            .remove("pairGrant").putString("pairStatus",status).apply();
    }
    static final class Records extends SQLiteOpenHelper {
        Records(Context c){super(c,"paired19.db",null,1);}
        public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE clips(id TEXT PRIMARY KEY, participant TEXT, label INTEGER, body TEXT NOT NULL)");}
        public void onUpgrade(SQLiteDatabase db,int a,int b){throw new IllegalStateException();}
    }
    static synchronized void receive(Context c,String address,JSONObject result)throws Exception{
        SharedPreferences p=WristLink.store(c);
        if(!pending(p)||!address.equals(p.getString("pairPeer",""))||!address.equals(p.getString("peer",""))
            ||!result.getString("pairId").equals(p.getString("pairId","")))return;
        if(result.has("error")){
            if(!result.optBoolean("retry"))cancel(p,result.getString("error"));
            else p.edit().putString("pairStatus","重试中 · "+result.getString("error")).apply();
            return;
        }
        int rtt=result.getInt("rttMs");
        JSONArray a=result.getJSONArray("imu");
        if(rtt<0||rtt>500||a.length()!=900)throw new IOException();
        for(int i=0;i<900;i++)if(!Double.isFinite(a.getDouble(i)))throw new IOException();
        JSONObject row=new JSONObject(p.getString("pairRow","")).put("imu",a).put("rttMs",rtt);
        if(!row.getString("id").equals(result.getString("pairId")))throw new IOException();
        ContentValues cv=new ContentValues();cv.put("id",row.getString("id"));cv.put("participant",row.getString("participant"));
        cv.put("label",row.getInt("label"));cv.put("body",row.toString());
        try(Records db=new Records(c)){
            db.getWritableDatabase().insertWithOnConflict("clips",null,cv,SQLiteDatabase.CONFLICT_IGNORE);
            if(android.database.DatabaseUtils.queryNumEntries(db.getReadableDatabase(),"clips","id=?",new String[]{row.getString("id")})!=1)throw new IOException();
        }
        cancel(p,"已保存配对样本 · "+Personal.LABELS[row.getInt("label")]);
    }
    static synchronized JSONObject summary(Context c)throws Exception{
        SharedPreferences p=WristLink.store(c);
        if(!pending(p)&&p.contains("pairRow"))cancel(p,"已过期，请重拍");
        JSONObject counts=new JSONObject();int total=0;
        try(Records db=new Records(c);Cursor cur=db.getReadableDatabase().rawQuery("SELECT label,COUNT(*),SUM(CASE WHEN participant=? THEN 1 ELSE 0 END) FROM clips GROUP BY label",new String[]{subject(p)})){
            while(cur.moveToNext()){counts.put(cur.getString(0),cur.getInt(2));total+=cur.getInt(1);}
        }
        return new JSONObject().put("participant",subject(p).substring(0,8)).put("counts",counts).put("total",total)
            .put("pending",pending(p)).put("ready",ready(p)).put("status",p.getString("pairStatus",""));
    }
    static synchronized void clear(Context c){
        try(Records db=new Records(c)){db.getWritableDatabase().delete("clips",null,null);}
        SharedPreferences p=WristLink.store(c);cancel(p,"");p.edit().remove("participant").apply();
    }
    static synchronized void export(Context c,OutputStream out)throws Exception{
        try(Records db=new Records(c);Cursor rows=db.getReadableDatabase().rawQuery("SELECT body FROM clips ORDER BY rowid",null)){
            while(rows.moveToNext())out.write((rows.getString(0)+"\n").getBytes("UTF-8"));
        }
    }
}

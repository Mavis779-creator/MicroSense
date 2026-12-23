package cn.microsense.lab;

import android.database.Cursor;
import java.time.*;
import java.util.*;
import org.json.*;

final class Dashboard {
    final long from,now;
    final int days,size;
    final ZoneId zone=ZoneId.systemDefault();
    final long[] ms,counts,peak,screen,quiet;
    final boolean[] acceleration;
    boolean partial;
    final JSONObject outside=new JSONObject();
    Dashboard(int days,long end){
        if(days!=1 && days!=7 && days!=30)throw new IllegalArgumentException();
        this.days=days;now=end;size=days==1?24:days;
        from=Instant.ofEpochMilli(end).atZone(zone).toLocalDate().minusDays(days-1)
            .atStartOfDay(zone).toInstant().toEpochMilli();
        ms=new long[size];counts=new long[size];peak=new long[size];screen=new long[size];
        quiet=new long[size];acceleration=new boolean[size];
    }
    int index(long time){
        if(time<from||time>now)return -1;
        ZonedDateTime t=Instant.ofEpochMilli(time).atZone(zone);
        if(days==1)return t.getHour();
        return (int)(t.toLocalDate().toEpochDay()-Instant.ofEpochMilli(from).atZone(zone).toLocalDate().toEpochDay());
    }
    void range(long start,long end){
        long t=Math.max(start,from);
        end=Math.min(end,now);
        while(t<end){
            int i=index(t);
            ZonedDateTime dt=Instant.ofEpochMilli(t).atZone(zone);
            long next=days==1?dt.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli():
                dt.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            if(next<=t || i<0 || i>=size)break;
            screen[i]+=Math.min(next,end)-t;
            t=next;
        }
    }
    void collect(History db) throws JSONException {
        String[] args={Long.toString(from)};
        try(Cursor c=db.getReadableDatabase().rawQuery(
            "SELECT started,ms,tap+swipe,peak,quiet,measured FROM monitor WHERE started>=?",args)){
            while(c.moveToNext()){
                int i=index(c.getLong(0));if(i<0)continue;
                ms[i]+=c.getLong(1);counts[i]+=c.getLong(2);peak[i]=Math.max(peak[i],c.getLong(3));
                quiet[i]+=c.getLong(4);acceleration[i]|=c.getInt(5)>0;
            }
        }
        long[] observed=new long[size],interactions=new long[size];
        long duration=0,clicks=0,scrolls=0,raw=0;
        try(Cursor c=db.getReadableDatabase().rawQuery(
            "SELECT started,ms,clicks,scrolls,rawClicks+rawScrolls FROM outside WHERE started>=?",args)){
            while(c.moveToNext()){
                int i=index(c.getLong(0));if(i<0)continue;
                observed[i]+=c.getLong(1);interactions[i]+=c.getLong(2)+c.getLong(3);
                duration+=c.getLong(1);clicks+=c.getLong(2);scrolls+=c.getLong(3);raw+=c.getLong(4);
            }
        }
        JSONArray series=new JSONArray();
        for(int i=0;i<size;i++)series.put(rate(interactions[i],observed[i]));
        outside.put("ms",duration).put("clicks",clicks).put("scrolls",scrolls).put("raw",raw).put("series",series);
        // Disjoint lab rounds only. A lab session observed by the foreground monitor
        // is already included in the touch totals above.
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT started,body FROM rounds WHERE started>=?",args)){
            while(c.moveToNext()){
                int i=index(c.getLong(0));if(i<0)continue;
                JSONObject r=new JSONObject(c.getString(1));
                if(r.optBoolean("covered") || !r.optBoolean("closed") ||
                    (!"FREE".equals(r.optString("mode","FREE")) && !r.optBoolean("protocol_completed")))continue;
                ms[i]+=r.getLong("duration_ms");peak[i]=Math.max(peak[i],r.getLong("longest_ms"));
                JSONArray events=r.getJSONArray("events");
                for(int j=0;j<events.length();j++){
                    JSONObject p=events.getJSONObject(j).getJSONObject("payload");
                    if("tap".equals(p.optString("kind")) || "swipe".equals(p.optString("kind")))counts[i]+=p.optLong("count");
                }
            }
        }
    }
    static Object rate(long n,long duration){
        return duration<=0?JSONObject.NULL:Math.round(n*600000.0/duration)/10.0;
    }
    JSONObject result(String access) throws JSONException{
        long total=0,n=0,longest=0,usage=0,low=0;
        boolean measured=false;
        int screenDays=0;
        JSONArray rates=new JSONArray(),peaks=new JSONArray(),screens=new JSONArray(),lows=new JSONArray(),labels=new JSONArray();
        for(int i=0;i<size;i++){
            total+=ms[i];n+=counts[i];longest=Math.max(longest,peak[i]);usage+=screen[i];low+=quiet[i];measured|=acceleration[i];
            rates.put(rate(counts[i],ms[i]));
            peaks.put(ms[i]>0?peak[i]:JSONObject.NULL);
            screens.put(screen[i]>0?screen[i]:JSONObject.NULL);
            lows.put(acceleration[i]?quiet[i]:JSONObject.NULL);
            if(screen[i]>0)screenDays++;
            LocalDate d=Instant.ofEpochMilli(from).atZone(zone).toLocalDate().plusDays(i);
            labels.put(days==1?String.format(Locale.ROOT,"%02d:00",i):d.getMonthValue()+"/"+d.getDayOfMonth());
        }
        return new JSONObject().put("days",days).put("outside",outside).put("ms",total).put("count",n).put("labels",labels)
            .put("access",access).put("partial",partial||(days>1&&screenDays<days)).put("screenBins",screenDays)
            .put("values",new JSONArray().put(rate(n,total)).put(total>0?longest:JSONObject.NULL)
                .put(usage>0?usage:JSONObject.NULL).put(measured?low:JSONObject.NULL))
            .put("series",new JSONArray().put(rates).put(peaks).put(screens).put(lows));
    }
}

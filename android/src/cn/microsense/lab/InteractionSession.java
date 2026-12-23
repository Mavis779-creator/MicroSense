package cn.microsense.lab;

import android.content.ContentValues;
import android.view.accessibility.AccessibilityEvent;
import java.util.UUID;
import java.time.*;

// Explicit, in-memory package choices. Never write a package or an event to disk.
final class InteractionSession {
    static final long LIMIT=30*60*1000L;
    final java.util.List<String> targets;
    final Care.Bout bout=new Care.Bout();
    private final long[] lastClicks,lastScrolls;
    final long start,wall;
    int clicks,scrolls,rawClicks,rawScrolls;
    private int baseClicks,baseScrolls,baseRawClicks,baseRawScrolls;
    private long bucket,end;
    private String key;
    InteractionSession(String target,long now,long wall){
        this(new String[]{target},now,wall);
    }
    InteractionSession(String[] packages,long now,long wall){
        targets=java.util.Arrays.asList(packages.clone());start=now;this.wall=wall;
        lastClicks=new long[packages.length];lastScrolls=new long[packages.length];
        java.util.Arrays.fill(lastClicks,-1);java.util.Arrays.fill(lastScrolls,-1);
        next(now);
    }
    private void next(long now){
        bucket=now;key=UUID.randomUUID().toString();
        baseClicks=clicks;baseScrolls=scrolls;baseRawClicks=rawClicks;baseRawScrolls=rawScrolls;
        ZonedDateTime local=Instant.ofEpochMilli(wall+now-start).atZone(ZoneId.systemDefault());
        end=start+local.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli()-wall;
    }
    void event(CharSequence name,int type,long time){
        int i=name==null?-1:targets.indexOf(name.toString());
        if(i<0||time<start||time>=start+LIMIT)return;
        long lastClick=lastClicks[i],lastScroll=lastScrolls[i];
        if(type==AccessibilityEvent.TYPE_VIEW_CLICKED && time>=lastClick){
            rawClicks++;
            if(lastClick<0||time-lastClick>=100){clicks++;lastClicks[i]=time;}
        }else if(type==AccessibilityEvent.TYPE_VIEW_SCROLLED && time>=lastScroll){
            rawScrolls++;
            if(lastScroll<0||time-lastScroll>=300)scrolls++;
            lastScrolls[i]=time;
        }
    }
    ContentValues roll(long now){
        if(now<end||end>=start+LIMIT)return null;
        ContentValues row=snapshot(end);
        next(end);
        return row;
    }
    ContentValues snapshot(long now){
        long ms=Math.min(now,start+LIMIT)-bucket;
        if(ms<=0)return null;
        ContentValues v=new ContentValues();
        v.put("token",key);v.put("started",wall+bucket-start);v.put("ms",ms);
        v.put("clicks",clicks-baseClicks);v.put("scrolls",scrolls-baseScrolls);
        v.put("rawClicks",rawClicks-baseRawClicks);v.put("rawScrolls",rawScrolls-baseRawScrolls);
        return v;
    }
}

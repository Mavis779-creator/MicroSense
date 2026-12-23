package cn.microsense.lab;

import android.content.ContentValues;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.time.*;
import java.util.UUID;

/** All mutable counters belong to the main thread. Only hourly totals go to SQLite. */
final class Monitor {
    private final Session.Gesture gesture;
    private final String key=UUID.randomUUID().toString();
    private long hour,begin,last=-1,first,peak,still=-1,previous=-1;
    private int taps,swipes,quiet;
    private float x,y,z;
    private boolean measured,tracking;
    Monitor(int slop,long wall,long now){
        gesture=new Session.Gesture(slop,ViewConfiguration.getLongPressTimeout());
        hour=hourOf(wall); begin=now;
    }
    static long hourOf(long wall){
        return Instant.ofEpochMilli(wall).atZone(ZoneId.systemDefault()).withMinute(0).withSecond(0)
            .withNano(0).toInstant().toEpochMilli();
    }
    int events(){return taps+swipes;}
    void touch(MotionEvent e,long now){
        int act=e.getActionMasked();
        if(act==MotionEvent.ACTION_DOWN){
            tracking=true;
            gesture.begin(e.getX(),e.getY(),e.getEventTime());
        }
        if(!tracking)return;
        for(int i=0;i<e.getHistorySize();i++)gesture.move(e.getHistoricalX(i),e.getHistoricalY(i),e.getPointerCount());
        gesture.move(e.getX(),e.getY(),e.getPointerCount());
        if(act==MotionEvent.ACTION_UP || act==MotionEvent.ACTION_CANCEL){
            tracking=false;
            observe(gesture.finish(e.getEventTime(),act==MotionEvent.ACTION_CANCEL),now);
        }
    }
    void observe(Session.Kind kind,long now){
        if(kind==Session.Kind.TAP)taps++;
        else if(kind==Session.Kind.SWIPE)swipes++;
        else return;
        if(last<0 || now-last>=Session.GAP)first=now;
        peak=Math.max(peak,now-first);last=now;
    }
    void acceleration(float[] v,long now){
        // The first observation never establishes a stationary interval.
        if(!Float.isFinite(v[0]+v[1]+v[2])){previous=still=-1;return;}
        if(previous>=0 && now-previous<80)return;
        double dx=v[0]-x,dy=v[1]-y,dz=v[2]-z;
        boolean gap=previous<0 || now-previous>500;
        if(!gap)measured=true;
        if(gap || dx*dx+dy*dy+dz*dz>0.35*0.35)still=now;
        else if(still>=0 && now-still>=60000){ quiet++;still=-1; }
        x=v[0];y=v[1];z=v[2];previous=now;
    }
    ContentValues snapshot(long now){
        ContentValues row=new ContentValues();
        row.put("token",key+":"+hour);row.put("started",hour);
        row.put("ms",Math.max(0,now-begin));row.put("tap",taps);row.put("swipe",swipes);
        row.put("peak",peak);row.put("quiet",quiet);row.put("measured",measured?1:0);
        return row;
    }
    ContentValues split(long wall,long now){
        long bucket=hourOf(wall);
        if(bucket==hour)return null;
        long cut=Math.max(begin,now-(wall-bucket));
        ContentValues prev=snapshot(cut);
        begin=cut;hour=bucket;
        taps=swipes=quiet=0;measured=false;peak=0;
        return prev;
    }
}

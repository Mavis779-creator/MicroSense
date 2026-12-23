package cn.microsense.lab;

import android.view.*;
import org.json.*;

/** Native MotionEvent capture is enabled only inside the measured browser rectangle. */
final class LabController {
    final MobileActivity a;
    final Session.Gesture gesture;
    Session s;
    double left,right,top,bottom;
    boolean tracking;

    LabController(MobileActivity a){
        this.a=a;
        gesture=new Session.Gesture(ViewConfiguration.get(a).getScaledTouchSlop(),ViewConfiguration.getLongPressTimeout());
    }
    JSONObject call(String method,JSONObject p) throws JSONException {
        switch(method){
            case "lab.options":break;
            case "lab.settings":
                int limit=p.getInt("limit");
                if(s!=null || (limit!=5 && limit!=20 && limit!=40))throw new IllegalArgumentException();
                a.prefs.edit().putInt("limit",limit).putBoolean("alerts",p.getBoolean("alerts")).apply();
                break;
            case "lab.start":
                if(!a.foreground || s!=null)throw new IllegalStateException();
                Session.Mode mode=Session.Mode.valueOf(p.getString("mode"));
                s=new Session(a.elapsed(),System.currentTimeMillis(),a.prefs.getInt("limit",20),a.prefs.getBoolean("alerts",true),mode);
                s.covered=a.monitor;
                right=0;tracking=false;
                a.web.setKeepScreenOn(true);
                a.main.postDelayed(ticker,400);
                break;
            case "lab.rect":
                if(s!=null && s.id.equals(p.getString("id"))){
                    left=p.getDouble("x");right=p.getDouble("r");top=p.getDouble("y");bottom=p.getDouble("b");
                }
                break;
            case "lab.answer":
                if(s==null || !s.id.equals(p.getString("id")) ||
                    !s.respond(p.getString("ref"),p.getString("response"),a.elapsed()))throw new IllegalStateException();
                save();break;
            case "lab.stop":
                if(s!=null && s.id.equals(p.getString("id"))){
                    if(s.mode==Session.Mode.TAP20 || s.mode==Session.Mode.SWIPE20)s.completed=p.optBoolean("complete");
                    return exit(true);
                }
                break;
            default:throw new IllegalArgumentException();
        }
        return state();
    }
    private JSONObject state() throws JSONException {
        JSONObject v=new JSONObject().put("limit",a.prefs.getInt("limit",20)).put("alerts",a.prefs.getBoolean("alerts",true));
        if(s!=null)v.put("id",s.id).put("mode",s.mode.name()).put("taps",s.counts[0]).put("swipes",s.counts[1])
            .put("other",s.counts[2]+s.counts[3]+s.counts[4]).put("streak",s.streak)
            .put("seconds",s.elapsed/1000).put("remaining",(s.remaining()+999)/1000)
            .put("pending",s.pending==null?"":s.pending.id).put("rest",s.restUntil>0)
            .put("closed",s.closed).put("completed",s.completed);
        return v;
    }
    void touch(MotionEvent e,int width){
        if(s==null || s.pending!=null || s.restUntil!=0 || width<=0)return;
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            double x=e.getX()/width,y=e.getY()/width;
            tracking=right>left && x>=left && x<=right && y>=top && y<=bottom;
            if(tracking)gesture.begin(e.getX(),e.getY(),e.getEventTime());
        }
        if(!tracking)return;
        for(int i=0;i<e.getHistorySize();i++)gesture.move(e.getHistoricalX(i),e.getHistoricalY(i),e.getPointerCount());
        gesture.move(e.getX(),e.getY(),e.getPointerCount());
        if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP){
            tracking=false;
            Session.Kind kind=gesture.finish(e.getEventTime(),action==MotionEvent.ACTION_CANCEL);
            if(kind!=null){
                boolean triggered=s.observe(kind,a.elapsed());
                if(triggered)right=0;
                if(triggered||s.total()%5==0)save();
                notifyUI();
            }
        }
    }
    private void notifyUI(){
        try{a.emit("experiment",state());}catch(JSONException ignored){}
    }
    final Runnable ticker=new Runnable(){
        @Override public void run(){
            if(s==null)return;
            boolean resting=s.restUntil>0;
            s.tick(a.elapsed());
            if(s.completed){exit(true);return;}
            if(resting && s.restUntil==0)save();
            notifyUI();
            a.main.postDelayed(this,400);
        }
    };
    void save(){
        String key=s.id, body=History.encode(s);
        long time=s.wall;
        MobileActivity.IO.execute(()->{
            try{a.db.save(key,time,body);}catch(RuntimeException e){a.toast("实验保存失败，请检查本机存储");}
        });
    }
    JSONObject exit(boolean notify){
        a.main.removeCallbacks(ticker);
        a.web.setKeepScreenOn(false);
        JSONObject result=new JSONObject();
        if(s!=null){
            s.stop(a.elapsed());save();
            try{result=state();}catch(JSONException ignored){}
            s=null; tracking=false;
            if(notify)a.emit("experiment",result);
        }
        return result;
    }
}

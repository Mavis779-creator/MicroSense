package cn.microsense.lab;
import android.app.*;
import android.content.*;
import android.os.IBinder;
public final class SyncService extends android.app.Service {
    static SyncService current;
    AutoPipe pipe;
    static String card(org.json.JSONArray events,long now,long seen) throws org.json.JSONException{
        for(int i=events.length()-1;i>=0;i--){
            org.json.JSONObject event=events.getJSONObject(i);
            String kind=event.getString("kind");
            if(kind.equals("休息")||kind.equals("延后")||kind.equals("佩戴")||kind.equals("监测"))return "";
            if(!kind.equals("提醒"))continue;
            long t=event.getLong("t");
            String text=event.getString("detail");
            return t>seen&&t<=now&&now-t<=120000&&text.contains("手机卡片")?text:"";
        }
        return "";
    }
    static void updateCard(Context c,SharedPreferences p){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        try{
            if(!p.contains("peer")||p.getInt("goal",1)==2||
                p.getBoolean("muted",false)||!p.getBoolean("hardware",false)||p.getString("status","").matches(".*(离腕|短休|停止|等待|未知).*")){
                nm.cancel(83);return;
            }
            long now=System.currentTimeMillis();
            String detail=card(Journal.events(p),now,p.getLong("cardSeen",0));
            if(detail.isEmpty()||!nm.areNotificationsEnabled())return;
            org.json.JSONArray list=Journal.events(p);
            int mode=0;
            for(int i=list.length()-1;i>=0;i--){
                org.json.JSONObject event=list.getJSONObject(i);
                if(!"提醒".equals(event.optString("kind")))continue;
                mode=Scenes.action(p,event.optInt("level",1));
                if((mode&7)<4||event.optString("id").equals(Scenes.read(p,"response").optString("id")))return;
                break;
            }
            NotificationChannel ch=new NotificationChannel("posture","腕部休息卡片",NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null,null);ch.enableVibration(false);nm.createNotificationChannel(ch);
            PendingIntent open=PendingIntent.getActivity(c,83,new Intent(c,MobileActivity.class)
                .setAction("care.open").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
            nm.notify(83,new Notification.Builder(c,"posture").setSmallIcon(c.getApplicationInfo().icon)
                .setContentTitle("知微 · 腕部活动").setContentText(detail).setContentIntent(open)
                .setAutoCancel(true).setTimeoutAfter(120000).setOnlyAlertOnce(true).build());
            p.edit().putLong("cardSeen",now).apply();
            if((mode&8)!=0){
                android.media.Ringtone tone=android.media.RingtoneManager.getRingtone(c,android.media.RingtoneManager.getDefaultUri(2));
                if(tone!=null)tone.play();
            }
        }catch(Exception ignored){}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||"stop".equals(intent.getAction())){
            WristLink.store(this).edit().remove("peer").apply();stopSelf();return START_NOT_STICKY;
        }
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("wire","腕表自动同步",NotificationManager.IMPORTANCE_LOW));
        PendingIntent cancel=PendingIntent.getService(this,82,new Intent(this,SyncService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(82,new Notification.Builder(this,"wire").setSmallIcon(getApplicationInfo().icon)
            .setContentTitle("知微 · 腕表自动同步").setContentText("仅接收已选择的配对手表，断开后自动重试")
            .setOngoing(true).addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止",cancel).build()).build());
        current=this;if(pipe!=null)pipe.stop();
        pipe=new AutoPipe(this,false);pipe.received=()->updateCard(this,WristLink.store(this));pipe.start();return START_NOT_STICKY;
    }
    @Override public void onDestroy(){if(pipe!=null)pipe.stop();getSystemService(NotificationManager.class).cancel(83);current=null;super.onDestroy();}
}

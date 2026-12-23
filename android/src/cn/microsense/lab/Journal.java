package cn.microsense.lab;

import android.content.*;
import org.json.*;
import java.time.*;
import java.util.UUID;

final class Journal {
    static final String[] DAILY={"habitMs","episodes","duration","rapid","linked","cal","review"};
    static JSONArray events(SharedPreferences p){
        try{return new JSONArray(p.getString("journal","[]"));}catch(Exception e){return new JSONArray();}
    }
    static String day(long t){return Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate().toString();}
    static void plus(SharedPreferences p,String k,long t,int value){
        String key=k+day(t);p.edit().putInt(key,p.getInt(key,0)+value).apply();
    }
    static String add(SharedPreferences p,String type,String reason,int duration,String ref){
        return add(p,type,reason,duration,ref,"",currentScene(p),0,"");
    }
    static String currentScene(SharedPreferences p){
        try{return Scenes.state(p).getString("name");}catch(Exception ex){return "";}
    }
    static String add(SharedPreferences p,String type,String reason,int duration,String ref,String group,String scene,int level,String channel){
        try{
            JSONArray list=events(p);
            while(list.length()>=220){
                String key=list.getJSONObject(0).getString("id");
                p.edit().remove("recent/"+key).remove("z"+key).remove("fb"+key).apply();list.remove(0);
            }
            String id=UUID.randomUUID().toString();
            list.put(new JSONObject().put("id",id).put("t",System.currentTimeMillis()).put("kind",type)
                .put("detail",reason).put("seconds",duration).put("ref",ref).put("group",group).put("scene",scene).put("level",level).put("channel",channel));
            p.edit().putString("journal",list.toString()).apply();return id;
        }catch(JSONException e){return "";}
    }
    static JSONObject settings(SharedPreferences p)throws JSONException{
        JSONObject j=new JSONObject();
        for(String key:new String[]{"goal","delivery","focus","sound","first"})
            if(p.contains(key))j.put(key,p.getInt(key,0));
        return j;
    }
    static boolean confirmed(SharedPreferences p)throws JSONException{
        JSONObject want=settings(p),actual=new JSONObject(p.getString("echo","{}"));
        if(!want.has("goal"))return false;
        for(java.util.Iterator<String> it=want.keys();it.hasNext();){
            String k=it.next();if(actual.optInt(k,-1)!=want.getInt(k))return false;
        }
        return true;
    }
    static JSONObject response(SharedPreferences p)throws JSONException{
        JSONObject j=settings(p),answers=new JSONObject();
        JSONArray a=events(p);
        for(int i=0;i<a.length();i++){
            String id=a.getJSONObject(i).getString("id");
            if(p.contains("fb"+id))answers.put(id,p.getString("fb"+id,""));
        }
        Scenes.reply(p,j);j.put("feedbackRev",p.getString("feedbackRev",""));return j.put("answers",answers);
    }
    static void accept(SharedPreferences p,JSONObject j)throws Exception{
        SharedPreferences.Editor e=p.edit();
        for(String k:new String[]{"goal","delivery","focus","sound","first"})if(j.has(k)){
            int n=j.getInt(k);
            if(k.equals("first")?(n!=5&&n!=15&&n!=25):n<0||n>3)throw new JSONException("setting");
            e.putInt(k,n);
        }
        if(j.has("clipId")){
            long age=j.optLong("clipAge",-1),sent=j.optLong("accepted",0),now=System.currentTimeMillis();
            int type=j.optInt("clipLabel",-1);
            String id=j.optString("clipId","");
            if(age>=0&&age<180000&&sent>0&&sent<=now&&now-sent<2400&&id.length()==36
                &&!id.equals(p.getString("cameraAck",""))&&(type==0||type==7||type==8||type==15)){
                e.putString("cameraId",id).putLong("cameraEnd",sent+(now-sent)/2-age).putInt("cameraLabel",type).putInt("cameraNearMs",j.optInt("clipNearMs",-1));
            }
        }
        Scenes.accept(e,j);e.putString("feedbackRev",j.optString("feedbackRev",""));JSONObject answers=j.getJSONObject("answers");
        JSONArray a=events(p);
        for(int i=0;i<a.length();i++){
            String id=a.getJSONObject(i).getString("id");
            if(answers.has(id))e.putString("fb"+id,answers.getString(id));
        }
        e.apply();
    }
    static JSONObject report(SharedPreferences p)throws JSONException{
        JSONArray list=events(p);
        for(int i=0;i<list.length();i++){
            JSONObject event=list.getJSONObject(i);
            event.put("received",p.getLong("rx/"+event.getString("id"),0));
            event.put("answer",p.getString("fb"+event.getString("id"),""));
        }
        JSONObject r=response(p).put("events",list).put("status",p.getString("status","待同步"))
            .put("sync",p.getLong("sync",0)).put("auto",p.contains("peer"));
        long baseMs=0,ms=0,activity=0;int count=0,duration=0,rapid=0,base=0,alerts=0,linked=0,rests=0;
        JSONArray rewards=new JSONArray();
        for(int i=0;i<30;i++){
            String d=LocalDate.now().minusDays(i).toString();
            int elapsed=p.getInt("habitMs"+d,0),n=p.getInt("episodes"+d,0);
            rewards.put((p.getInt("cal"+d,0)>0?5:0)+(p.getInt("review"+d,0)>0?5:0));
            if(i<7){
                ms+=elapsed;count+=n;duration+=p.getInt("duration"+d,0);rapid+=p.getInt("rapid"+d,0);
                activity+=p.getInt("valid"+d,0);
                alerts+=p.getInt("alerts"+d,0);linked+=p.getInt("linked"+d,0);rests+=p.getInt("breaks"+d,0);
            }else if(i<14){base+=n;baseMs+=elapsed;}
        }
        JSONArray week=new JSONArray();
        for(int i=6;i>=0;i--){
            String d=LocalDate.now().minusDays(i).toString();
            week.put(new JSONObject().put("date",d).put("valid",p.getInt("valid"+d,0))
                .put("ms",p.getInt("habitMs"+d,0)).put("count",p.getInt("episodes"+d,0))
                .put("rests",p.getInt("breaks"+d,0)).put("linked",p.getInt("linked"+d,0)));
        }
        JSONArray counts=new JSONArray();
        for(int k:WristLink.CAL)counts.put(p.getInt("examples/"+k,0));
        r.put("sampleCounts",counts).put("week",week).put("confirmed",confirmed(p)).put("peerName",p.getString("peerName",""))
            .put("sample",p.getLong("sample",0)).put("low",p.getBoolean("low",false))
            .put("ready",p.getBoolean("ready",false)).put("watchBuild",p.getInt("watchBuild",0)).put("echoFeedback",p.getString("echoFeedback","")).put("feedbackRev",p.getString("feedbackRev","")).put("hardware",p.getBoolean("hardware",false))
            .put("batch",p.getBoolean("batch",false)).put("off",p.getLong("off",0)).put("good",p.getLong("good",0))
            .put("muted",p.getBoolean("muted",false)).put("gaps",p.getInt("gaps",0))
            .put("battery",p.getInt("after",-1)).put("retryAt",p.getLong("retryAt",0));
        if(ms>=3600000&&baseMs>=3600000&&base>0){
            double f=Math.min(1,count*(double)baseMs/(2*base*ms));
            double d=Math.min(1,1000.0*duration/ms),repeat=count==0?0:rapid/(double)count;
            r.put("index",Math.round(100*(.5*f+.3*d+.2*repeat)));
        }
        String today=LocalDate.now().toString();
        long clip=p.getLong("clipTime",0);
        r.put("clipStatus",clip>0&&System.currentTimeMillis()-clip>=180000?"已过期，请重新校准":p.getString("clipStatus",""));
        return r.put("todayMs",p.getInt("habitMs"+today,0)).put("seconds",activity).put("ms",ms).put("count",count).put("alerts",alerts).put("linked",linked)
            .put("rests",rests).put("today",p.getInt("breaks"+today,0)).put("reward",rewards)
            .put("daily",p.getInt("episodes"+today,0));
    }
    static final class Detector {
        int run,empty,seconds;
        boolean confirmed,newEvent;
        final int gap;
        Detector(){this(2);}
        Detector(int gap){this.gap=gap;}
        long last,first,lastHit;
        double[] exemplar,shortExample;
        void reset(){trace=savedTrace=0;confirmed=newEvent=false;run=empty=seconds=0;last=first=0;exemplar=shortExample=null;}
        int step(long t,boolean hit,double[] z){return step(t,hit,z,false);}
        int step(long t,boolean hit,double[] z,boolean instant){
            newEvent=false;
            if(last>0&&(t-last>4000||t<=last))reset();
            last=t;
            if(hit){
                lastHit=t;
                if(run==0){first=t;exemplar=z;shortExample=null;}
                run++;
                if(!confirmed&&(instant||run>=2)){confirmed=true;newEvent=true;}
                empty=0;seconds=gap>=6?run*3:(int)((t-first)/1000)+3;
            }else if(++empty>=(confirmed?gap:2)){
                int result=confirmed?seconds:0;confirmed=false;
                run=empty=seconds=0;return result;
            }
            return 0;
        }
        String lastRevision=null,lastHistory=null;
        final java.util.ArrayList<double[]> rejected=new java.util.ArrayList<>();
        final java.util.ArrayList<double[]> rejectedShort=new java.util.ArrayList<>();
        boolean rejectsShort(double[] single){
            for(double[] v:rejectedShort)if(Personal.distance(v,single)<.40)return true;
            return false;
        }
        boolean similar(SharedPreferences p,double[] z,double[][] refs){return similar(p,z,refs,null);}
        boolean similar(SharedPreferences p,double[] z,double[][] refs,double[] single){
            if(refs!=null)for(int i:new int[]{1,2,3,7,8,9,10,11,12,13,14,15}){
                if(i<refs.length&&refs[i]!=null&&Personal.distance(z,refs[i])<.30)return true;
            }
            String rev=p.getString("feedbackRev",""),history=p.getString("journal","[]");
            if(!rev.equals(lastRevision)||!history.equals(lastHistory)||!p.contains("feedbackRev"))try{
                rejected.clear();rejectedShort.clear();
                JSONArray list=events(p);
                for(int i=list.length()-1;i>=0;i--){
                    String id=list.getJSONObject(i).getString("id");
                    if(!p.getString("fb"+id,"").startsWith("不是")||!p.contains("z"+id))continue;
                    JSONArray arr=new JSONArray(p.getString("z"+id,"[]"));
                    double[] negative=new double[112];for(int j=0;j<112;j++)negative[j]=arr.getDouble(j);
                    rejected.add(negative);
                    if(p.contains("recent/"+id)){
                        JSONArray raw=new JSONArray(p.getString("recent/"+id,"[]"));
                        if(raw.length()!=112)continue;
                        double[] v=new double[112];for(int i2=0;i2<112;i2++)v[i2]=raw.getDouble(i2);
                        rejectedShort.add(v);
                    }
                }
                lastRevision=rev;lastHistory=history;
            }catch(Exception ignored){}
            if(single!=null&&rejectsShort(single))return true;
            for(double[] negative:rejected)if(Personal.distance(negative,z)<.40)return true;
            return false;
        }
        String active="";
        int recorded,trace,savedTrace;
        void annotate(SharedPreferences p){
            if(active.isEmpty()||trace==savedTrace)return;
            try{
                JSONArray rows=events(p);
                for(int i=rows.length()-1;i>=0;i--){
                    JSONObject row=rows.getJSONObject(i);
                    if(!active.equals(row.optString("id")))continue;
                    row.put("trace",trace);savedTrace=trace;
                    p.edit().putString("journal",rows.toString()).apply();break;
                }
            }catch(JSONException ignored){}
        }
        long recordedAt;
        void begin(SharedPreferences p){
            if(active.isEmpty()&&confirmed)write(p,seconds);
        }
        void commit(SharedPreferences p,int sec){
            if(active.isEmpty())write(p,sec);
            else if(sec>recorded)try{
                JSONArray rows=events(p);
                for(int i=rows.length()-1;i>=0;i--){
                    JSONObject row=rows.getJSONObject(i);
                    if(!active.equals(row.optString("id")))continue;
                    row.put("seconds",sec);
                    p.edit().putString("journal",rows.toString()).putLong("prev",Math.max(recordedAt,System.currentTimeMillis()-Math.max(0,last-lastHit))).apply();
                    plus(p,"duration",recordedAt,sec-recorded);break;
                }
            }catch(JSONException ignored){}
            active="";trace=savedTrace=0;
        }
        private void write(SharedPreferences p,int sec){
            if(sec<3||exemplar==null)return;
            long t=System.currentTimeMillis(),prior=p.getLong("prev",0);
            String id=add(p,"习惯","疑似咬指甲",sec,"");
            active=id;recorded=sec;recordedAt=t;savedTrace=0;annotate(p);
            plus(p,"episodes",t,1);plus(p,"duration",t,sec);
            if(prior>0&&t-prior-sec*1000L<120000&&t>prior)plus(p,"rapid",t,1);
            try{
                SharedPreferences.Editor e=p.edit().putLong("prev",t).putString("z"+id,new JSONArray(exemplar).toString());
                if(shortExample!=null)e.putString("recent/"+id,new JSONArray(shortExample).toString());
                e.apply();
            }catch(Exception ignored){}
        }
    }
}

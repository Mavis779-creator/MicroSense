package cn.microsense.lab;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.util.*;
import org.json.*;

final class Growth {
    static JSONArray local(SharedPreferences p){
        try{return new JSONArray(p.getString("localLog","[]"));}catch(Exception ex){return new JSONArray();}
    }
    static void record(SharedPreferences p,String op,String ref,String title)throws JSONException{
        long now=System.currentTimeMillis();
        JSONArray log=local(p);
        if(log.length()>=220)log.remove(0);
        boolean done=op.equals("confirm");
        JSONObject event=new JSONObject().put("id",UUID.randomUUID().toString()).put("t",now)
            .put("kind",done?"休息":op.equals("later")?"延后":"忽略").put("ref",ref)
            .put("scene",Journal.currentScene(p)).put("detail",done?title:op.equals("later")?"延后 5 分钟":"本次忽略").put("seconds",done?60:0);
        SharedPreferences.Editor e=p.edit().putString("localLog",log.put(event).toString());
        if(!ref.isEmpty()){
            e.putString("response",new JSONObject().put("id",ref).put("op",op).put("t",now).toString());
            if(done)e.putString("done/"+ref,Journal.day(now));
        }
        e.apply();
    }
    static synchronized JSONObject forest(SharedPreferences p,SharedPreferences care)throws JSONException{
        SortedSet<String> dates=new TreeSet<>();
        Map<String,Integer> linked=new HashMap<>();
        for(String k:p.getAll().keySet()){
            if(k.matches("(breaks|review|cal|tree)[0-9]{4}-[0-9]{2}-[0-9]{2}"))dates.add(k.substring(k.length()-10));
            if(k.startsWith("done/")&&!p.contains("same/"+k.substring(5))){
                String day=p.getString(k,"");linked.put(day,linked.getOrDefault(day,0)+1);
            }
        }
        for(String k:care.getAll().keySet())if(k.startsWith("rest/"))dates.add(k.substring(5));
        SharedPreferences.Editor e=p.edit();
        String start="";int score=0,days=0,total=0;
        JSONArray trees=new JSONArray();
        JSONObject earned=new JSONObject(),links=new JSONObject();
        for(String d:dates){
            int n=p.getInt("breaks"+d,0)+care.getInt("rest/"+d,0)-p.getInt("dup"+d,0)
                +Math.min(1,p.getInt("review"+d,0))+Math.min(1,p.getInt("cal"+d,0));
            int value=Math.max(p.getInt("tree"+d,0),n<=0?0:Math.min(20,5+5*n));
            links.put(d,linked.getOrDefault(d,0));
            if(value==0)continue;
            if(days==0)start=d;
            if(value!=p.getInt("tree"+d,0))e.putInt("tree"+d,value);
            earned.put(d,value);score+=value;total+=value;days++;
            if(score>=100&&days>=7){
                trees.put(new JSONObject().put("start",start).put("end",d).put("days",days).put("value",score));
                score=days=0;
            }
        }
        e.apply();
        return new JSONObject().put("links",links).put("trees",trees).put("earned",earned)
            .put("score",score).put("days",days).put("total",total);
    }
}

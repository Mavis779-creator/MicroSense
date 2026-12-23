package cn.microsense.lab;
import android.content.SharedPreferences;
import org.json.*;
import java.time.*;
import java.util.UUID;

/** Phone owns schedules. Each endpoint owns one override, citing the last override it saw. */
final class Scenes {
    static final String[] NAME={"日常","学习","会议","休闲","勿扰"};
    static final int[][] DEFAULT={{1,3,5},{1,2,3},{0,0,1},{1,4,5},{0,0,0}};
    static final String[] LABEL={"静默记录","轻震一次","轻震两次","手表短休卡","手机卡片","手机训练"};
    static JSONObject read(SharedPreferences p,String k){
        try{return new JSONObject(p.getString(k,"{}"));}catch(Exception e){return new JSONObject();}
    }
    static JSONObject config(SharedPreferences p)throws JSONException{
        JSONObject cfg=read(p,"plan");
        if(!cfg.has("rules")){
            JSONArray rules=new JSONArray();
            for(int i=0;i<5;i++){
                JSONArray row=new JSONArray();
                for(int n:DEFAULT[i])row.put(n);
                rules.put(row);
            }
            cfg.put("rules",rules).put("slots",new JSONArray()).put("rev","base");
        }
        return cfg;
    }
    static void validate(JSONObject cfg)throws JSONException{
        JSONArray rules=cfg.getJSONArray("rules"),slots=cfg.getJSONArray("slots");
        if(rules.length()!=5||slots.length()>24)throw new JSONException("rules");
        for(int i=0;i<5;i++)for(int k=0;k<3;k++){
            int v=rules.getJSONArray(i).getInt(k);
            if(v<0||v>13||(v&7)>5||v==8)throw new JSONException("mode");
        }
        for(int i=0;i<slots.length();i++){
            JSONObject a=slots.getJSONObject(i);
            int s=a.getInt("start"),e=a.getInt("end"),d=a.getInt("days"),id=a.getInt("id");
            if(d<1||d>127||s<0||s>=1440||e<0||e>=1440||s==e||id<0||id>4)throw new JSONException("slot");
        }
    }
    static int scheduled(JSONArray slots,LocalDateTime t,int fallback){
        int min=t.getHour()*60+t.getMinute(),day=t.getDayOfWeek().getValue()-1;
        for(int i=slots.length()-1;i>=0;i--){
            JSONObject a=slots.optJSONObject(i);
            int s=a.optInt("start"),e=a.optInt("end");
            if(s<e?(min<s||min>=e):(min<s&&min>=e))continue;
            int index=s>e&&min<e?(day+6)%7:day;
            if((a.optInt("days")&(1<<index))!=0)return a.optInt("id");
        }
        return fallback;
    }
    static synchronized void select(SharedPreferences p,boolean watch,int id,int minutes){
        if(id< -1||id>4||minutes<0||minutes>1440)throw new IllegalArgumentException();
        try{
            String own=watch?"watchMode":"phoneMode",other=watch?"phoneMode":"watchMode";
            JSONObject a=new JSONObject().put("uid",UUID.randomUUID().toString()).put("seen",read(p,other).optString("uid"))
                .put("id",id).put("until",minutes==0?0:System.currentTimeMillis()+60000L*minutes);
            p.edit().putString(own,a.toString()).apply();
        }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    }
    static int combine(int a,int b){
        int x=a&7,y=b&7;
        if(x==0||y==0)return 0;
        int mode=x==y?x:x<=2&&y<=2?1:x>=4&&y>=4?4:0;
        return mode==0?0:mode|(a&b&8);
    }
    static int resolve(JSONObject a,long now,int schedule){
        long end=a.optLong("until");
        int id=a.optInt("id",-1);
        return id<0||id>4||end>0&&now>=end?schedule:id;
    }
    static JSONObject state(SharedPreferences p)throws JSONException{
        JSONObject cfg=config(p),a=read(p,"phoneMode"),b=read(p,"watchMode");
        long now=System.currentTimeMillis();
        boolean legacy=a.length()==0&&b.length()==0&&"base".equals(cfg.optString("rev"));
        int base=scheduled(cfg.getJSONArray("slots"),LocalDateTime.now(),legacy?Math.min(2,Math.max(0,p.getInt("focus",0))):0);
        boolean watch=b.length()>0&&(a.length()==0||b.optString("seen").equals(a.optString("uid")));
        boolean clash=!watch&&b.length()>0&&!a.optString("seen").equals(b.optString("uid"));
        JSONObject chosen=watch?b:a;
        int id=resolve(chosen,now,base),other=resolve(b,now,base);
        JSONArray action=new JSONArray(),rows=cfg.getJSONArray("rules");
        for(int i=0;i<3;i++){
            int v=rows.getJSONArray(id).getInt(i);
            if(clash)v=combine(v,rows.getJSONArray(other).getInt(i));
            if(legacy&&id==2)v=0;
            if(legacy&&p.contains("delivery")&&p.getInt("delivery",1)!=1&&v!=0)v=p.getInt("delivery",1)==2?4:0;
            action.put(v);
        }
        long end=chosen.optLong("until");
        return new JSONObject().put("id",id).put("base",base).put("name",NAME[id]).put("action",action)
            .put("clash",clash&&id!=other).put("until",end>now?end:0)
            .put("manual",chosen.optInt("id",-1)>=0&&(end==0||end>now)).put("config",cfg)
            .put("pending",p.contains("peer")&&(!a.optString("uid").equals(p.getString("echoPhone",""))||
                !cfg.optString("rev").equals(p.getString("echoPlan",""))));
    }
    static int action(SharedPreferences p,int grade){
        try{return state(p).getJSONArray("action").getInt(grade-1);}catch(Exception e){return 0;}
    }
    static JSONObject command(SharedPreferences p,JSONObject a)throws JSONException{
        if(a.has("cfg")){
            JSONObject cfg=a.getJSONObject("cfg");validate(cfg);
            cfg.put("rev",UUID.randomUUID().toString());p.edit().putString("plan",cfg.toString()).apply();
        }
        if(a.has("scene"))select(p,false,a.getInt("scene"),a.optInt("minutes"));
        return state(p);
    }
    static void incoming(SharedPreferences.Editor e,JSONObject obj){
        if(obj.has("watchMode"))e.putString("watchMode",obj.optJSONObject("watchMode").toString())
            .putString("echoPhone",obj.optString("echoPhone")).putString("echoPlan",obj.optString("echoPlan"));
    }
    static void reply(SharedPreferences p,JSONObject j)throws JSONException{
        j.put("phoneMode",read(p,"phoneMode")).put("plan",config(p)).put("response",read(p,"response"))
            .put("echoWatch",read(p,"watchMode").optString("uid"));
    }
    static void accept(SharedPreferences.Editor e,JSONObject j)throws JSONException{
        if(!j.has("plan"))return;
        validate(j.getJSONObject("plan"));
        for(String k:new String[]{"phoneMode","plan","response"})e.putString(k,j.getJSONObject(k).toString());
        e.putString("echoWatch",j.optString("echoWatch"));
    }
}

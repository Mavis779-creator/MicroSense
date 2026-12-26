package cn.microsense.lab;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.time.LocalDate;
import java.util.*;

/** One foreground transfer to a mutually chosen, OS-bonded peer. Study transfer is separately authorized in AutoPipe. */
final class WristLink {
    static final UUID CHANNEL=UUID.fromString("ae843163-b455-4359-8735-4eddb1487307");
    static final String[] KEYS={"still","fixed","repeat","free","writing","breaks","alerts","screenOff","valid"};
    static SharedPreferences store(Context c){return c.getSharedPreferences("wrist07",0);}
    static JSONObject payload(Context c)throws JSONException{
        SharedPreferences p=store(c);JSONArray rows=new JSONArray();
        for(int i=0;i<30;i++){
            String date=LocalDate.now().minusDays(i).toString();
            JSONArray row=new JSONArray().put(date);
            for(String k:KEYS)row.put(p.getInt(k+date,0));
            for(String k:Journal.DAILY)row.put(p.getInt(k+date,0));
            rows.put(row);
        }
        JSONArray counts=new JSONArray();
        for(int k:CAL)counts.put(p.getInt("examples/"+k,0));
        return new JSONObject().put("sampleCounts",counts).put("watchBuild",20).put("cameraAck",p.getString("cameraAck","")).put("cameraNote",p.getString("cameraNote","")).put("echoFeedback",p.getString("feedbackRev","")).put("watchMode",Scenes.read(p,"watchMode")).put("echoPhone",Scenes.read(p,"phoneMode").optString("uid"))
            .put("echoPlan",Scenes.read(p,"plan").optString("rev")).put("version",2).put("journal",Journal.events(p)).put("status",p.getString("status","待采样")).put("at",System.currentTimeMillis()).put("rows",rows)
            .put("before",p.getInt("before",-1)).put("after",p.getInt("after",-1))
            .put("runtime",p.getLong("runtime",0)).put("gaps",p.getInt("gaps",0))
            .put("off",p.getLong("off",0)).put("good",p.getLong("good",0))
            .put("hardware",p.getBoolean("hardware",false)).put("batch",p.getBoolean("batch",false))
            .put("low",p.getBoolean("low",false)).put("settings",Journal.settings(p))
            .put("muted",!p.getBoolean("alertsOn",true)).put("ready",p.getBoolean("ready",false))
            .put("sample",p.getLong("sample",0));
    }
    static final int[] CAL={0,7,8,15};
    static void receive(Context c,JSONObject obj)throws Exception{
        if(obj.getInt("version")!=2)throw new IOException();
        if(obj.getLong("at")<store(c).getLong("at",0))throw new IOException("stale");
        JSONArray rows=obj.getJSONArray("rows");
        if(rows.length()!=30)throw new IOException();
        SharedPreferences.Editor e=store(c).edit();
        LocalDate first=LocalDate.parse(rows.getJSONArray(0).getString(0));
        if(Math.abs(first.toEpochDay()-LocalDate.now().toEpochDay())>1)throw new IOException();
        for(int i=0;i<30;i++){
            JSONArray row=rows.getJSONArray(i);
            String date=first.minusDays(i).toString();
            if(!row.getString(0).equals(date)||row.length()!=KEYS.length+1+Journal.DAILY.length)throw new IOException();
            for(int j=0;j<Journal.DAILY.length;j++){
                int n=row.getInt(KEYS.length+1+j);
                if(n<0||n>90000000)throw new IOException();
                if(!"review".equals(Journal.DAILY[j]))e.putInt(Journal.DAILY[j]+date,n);
            }
            for(int j=0;j<KEYS.length;j++){
                int n=row.getInt(j+1);
                if(n<0||n>100000)throw new IOException();
                e.putInt(KEYS[j]+date,n);
            }
        }
        for(String key:new String[]{"before","after","gaps"}){
            int v=obj.getInt(key);
            if(v< -1||v>(key.equals("gaps")?100000:100))throw new IOException();
            e.putInt(key,v);
        }
        for(String key:new String[]{"runtime","off","good"}){
            long v=obj.getLong(key);
            if(v<0||v>86400000)throw new IOException();
            e.putLong(key,v);
        }
        for(String key:new String[]{"hardware","batch","low"})e.putBoolean(key,obj.getBoolean(key));
        JSONArray events=obj.getJSONArray("journal");
        if(events.length()>220)throw new IOException();
        Set<String> incoming=new HashSet<>();
        long received=System.currentTimeMillis();
        for(int i=0;i<events.length();i++){
            JSONObject v=events.getJSONObject(i);
            String ref=v.optString("ref");
            String key=v.getString("id");incoming.add(key);
            if("习惯".equals(v.optString("kind"))&&!store(c).contains("rx/"+key))e.putLong("rx/"+key,received);
            SharedPreferences local=store(c);
            if("休息".equals(v.optString("kind"))&&local.contains("done/"+ref)&&!local.contains("same/"+ref)){
                String day=local.getString("done/"+ref,"");
                e.putBoolean("same/"+ref,true).putInt("dup"+day,local.getInt("dup"+day,0)+1);
            }
            UUID.fromString(v.getString("id"));v.getLong("t");v.getString("kind");v.getString("detail");
        }
        JSONArray old=Journal.events(store(c));
        for(int i=0;i<old.length();i++){
            String key=old.getJSONObject(i).optString("id");
            if(!incoming.contains(key))e.remove("rx/"+key);
        }
        e.putString("journal",events.toString()).putString("status",obj.getString("status")).putLong("at",obj.getLong("at"));
        JSONObject settings=obj.optJSONObject("settings");
        e.putString("echo",settings==null?"{}":settings.toString())
            .putLong("sample",obj.optLong("sample",0)).putBoolean("ready",obj.optBoolean("ready"))
            .putBoolean("muted",obj.optBoolean("muted"));
        JSONArray counts=obj.optJSONArray("sampleCounts");
        if(counts!=null&&counts.length()!=CAL.length)throw new IOException("sample categories");
        int sum=0;
        for(int i=0;i<CAL.length;i++){
            int n=counts==null?0:counts.getInt(i);
            if(n<0||n>Personal.MAX||(sum+=n)>Personal.MAX)throw new IOException("sample count");
            e.putInt("examples/"+CAL[i],n);
        }
        if(!obj.optString("cameraAck","").isEmpty()&&obj.optString("cameraAck").equals(store(c).getString("clipId",""))){
            e.putString("clipStatus",obj.optString("cameraNote","已处理")).remove("clipTime").remove("clipPeer");
        }
        long grant=Math.max(0,Math.min(1800000,obj.optLong("collectMs")));
        e.putLong("grantUntil",System.currentTimeMillis()+grant).putString("grant",obj.optString("collectSession",""))
            .putString("grantPeer",store(c).getString("peer",""));
        Scenes.incoming(e,obj);e.putInt("watchBuild",obj.optInt("watchBuild",0)).putString("echoFeedback",obj.optString("echoFeedback",""));
        DailyStore.capture(c); // preserve the previous window before replacement
        if(!e.putLong("sync",System.currentTimeMillis()).commit())throw new IOException();
        DailyStore.capture(c); // archive validated, newly received events
    }
    final Activity a;
    final boolean send;
    volatile String state="未连接";
    volatile BluetoothServerSocket server;
    volatile BluetoothSocket socket;
    volatile int generation;
    final Handler ui=new Handler(Looper.getMainLooper());
    WristLink(Activity a,boolean send){this.a=a;this.send=send;}
    void pick(){
        if(Build.VERSION.SDK_INT>=31&&a.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=0){
            a.requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"},72);return;
        }
        try{
            BluetoothAdapter bt=BluetoothAdapter.getDefaultAdapter();
            if(bt==null||!bt.isEnabled()){show("请先打开系统蓝牙");return;}
            List<BluetoothDevice> peers=new ArrayList<>(bt.getBondedDevices());
            if(peers.isEmpty()){show("请先通过系统完成手表与手机配对");return;}
            String[] names=new String[peers.size()];
            for(int i=0;i<names.length;i++)names[i]=peers.get(i).getName()+" · "+peers.get(i).getAddress().substring(12);
            new AlertDialog.Builder(a).setTitle(send?"授权自动发送腕部汇总与事件到手机":"授权自动接收腕部汇总与事件，回传设置和反馈")
                .setItems(names,(d,i)->start(bt,peers.get(i))).setNegativeButton("取消",null).show();
        }catch(RuntimeException ex){show("蓝牙不可用，请检查附近设备权限");}
    }
    void show(String s){
        state=s;
        if(!a.isDestroyed())Toast.makeText(a,s,Toast.LENGTH_SHORT).show();
    }
    Runnable selected;
    void close(){state="未连接";}
    void start(BluetoothAdapter bt,BluetoothDevice peer){
        SharedPreferences p=store(a);
        String address=peer.getAddress();
        String previous=p.getString("source",p.getString("peer",""));
        if(!previous.isEmpty()&&!previous.equals(address)&&p.getLong("sync",0)>0){
            new AlertDialog.Builder(a).setTitle("切换设备？")
                .setMessage(send?"最近 30 天汇总和腕表事件会发往新手机。":"新表的汇总将覆盖原表同期汇总；已保存的每日事件仍保留。")
                .setNegativeButton("取消",null).setPositiveButton("切换",(d,i)->select(peer,true)).show();
        }else select(peer,false);
    }
    void select(BluetoothDevice peer,boolean changed){
        SharedPreferences.Editor e=store(a).edit();
        if(changed)e.remove("sync").remove("lastAck").remove("at").remove("echo");
        e.putString("peer",peer.getAddress()).putString("source",peer.getAddress())
            .putString("peerName",peer.getName()==null?"已配对设备":peer.getName())
            .putLong("retryAt",0).putString("radio","等待同步").apply();
        if(selected!=null)selected.run();
    }
}

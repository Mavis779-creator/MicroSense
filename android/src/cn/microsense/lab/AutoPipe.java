package cn.microsense.lab;

import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.io.*;
import org.json.*;
import java.util.zip.*;

final class AutoPipe {
    final Context c;
    final boolean send;
    final Handler handler=new Handler(Looper.getMainLooper());
    volatile BluetoothServerSocket server;
    volatile BluetoothSocket socket;
    volatile boolean stopped;
    Runnable received;
    boolean once;
    volatile int failures;
    AutoPipe(Context c,boolean send){this.c=c;this.send=send;}
    static void write(OutputStream stream,JSONObject json)throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(GZIPOutputStream zip=new GZIPOutputStream(buf)){zip.write(json.toString().getBytes("UTF-8"));}
        DataOutputStream out=new DataOutputStream(stream);out.writeInt(buf.size());buf.writeTo(out);out.flush();
    }
    static JSONObject read(InputStream stream)throws Exception{
        DataInputStream in=new DataInputStream(stream);
        int size=in.readInt();if(size<=0||size>131072)throw new IOException();
        byte[] block=new byte[size];in.readFully(block);
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(GZIPInputStream zip=new GZIPInputStream(new ByteArrayInputStream(block))){
            byte[] tmp=new byte[4096];int n;
            while((n=zip.read(tmp))!=-1){if(buf.size()+n>262144)throw new IOException();buf.write(tmp,0,n);}
        }
        return new JSONObject(buf.toString("UTF-8"));
    }
    // A compact request is only used after the selected peer acknowledged this exact history.
    static String digest(JSONArray journal)throws Exception{
        return android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256")
            .digest(journal.toString().getBytes("UTF-8")),android.util.Base64.NO_WRAP);
    }
    static boolean compact(JSONObject packet,String ack)throws Exception{
        String hash=digest(packet.getJSONArray("journal"));
        packet.put("historyHash",hash);
        if(!hash.equals(ack))return false;
        packet.remove("journal");return true;
    }
    static boolean expand(JSONObject packet,SharedPreferences p)throws Exception{
        if(!packet.has("historyHash"))return packet.has("journal");
        JSONArray events=packet.has("journal")?packet.getJSONArray("journal"):Journal.events(p);
        if(!digest(events).equals(packet.getString("historyHash")))return false;
        packet.put("journal",events);return true;
    }
    void abort(){
        try{if(socket!=null)socket.close();}catch(Exception ignored){}
        try{if(server!=null)server.close();}catch(Exception ignored){}
    }
    final BroadcastReceiver listener=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(stopped)return;
            if(BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction())){
                try{
                    BluetoothDevice device=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if(device!=null&&device.getAddress().equals(WristLink.store(c).getString("peer",""))&&failures>0){
                        failures=0;handler.removeCallbacks(retryTask);handler.postDelayed(retryTask,1200);
                    }
                }catch(SecurityException ignored){}
                return;
            }
            if(!BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction()))return;
            int state=intent.getIntExtra(BluetoothAdapter.EXTRA_STATE,-1);
            if(state==BluetoothAdapter.STATE_ON){
                failures=0;handler.removeCallbacks(retryTask);start();
            }else if(state==BluetoothAdapter.STATE_OFF)abort();
        }
    };
    boolean listening;
    final Runnable retryTask=this::start;
    final java.util.concurrent.atomic.AtomicBoolean active=new java.util.concurrent.atomic.AtomicBoolean();
    void stop(){stopped=true;
        if(listening){try{c.unregisterReceiver(listener);}catch(RuntimeException ignored){}listening=false;}
        handler.removeCallbacksAndMessages(null);abort();}
    volatile boolean expedite;
    void request(){
        if(stopped||once)return;
        if(active.get()){expedite=true;return;}
        handler.removeCallbacks(retryTask);start();
    }
    static JSONObject responseFor(SharedPreferences p,JSONObject packet)throws JSONException{
        JSONObject response=Journal.response(p);
        String revision=response.optString("feedbackRev","");
        // Phone keeps the full answers until this specific watch confirms that revision.
        if(packet.optInt("watchBuild",0)>=16&&!revision.isEmpty()&&revision.equals(packet.optString("echoFeedback","")))
            response.put("answers",new JSONObject());
        long now=System.currentTimeMillis(),end=p.getLong("clipTime",0);
        if(p.getInt("goal",1)>=2&&end>0&&now>=end&&now-end<180000&&packet.optInt("watchBuild",0)>=17
            &&p.contains("peer")&&p.getString("peer","").equals(p.getString("clipPeer",""))){
            response.put("clipId",p.getString("clipId","")).put("clipLabel",p.getInt("clipLabel",-1))
                .put("clipNearMs",p.getInt("clipNearMs",0)).put("clipAge",now-end);
        }
        return response;
    }
    static long interval(SharedPreferences p){
        if(p.getBoolean("low",false)||p.getBoolean("idle",false))return 300000;
        return p.getBoolean("screenOff",false)?120000:90000;
    }
    static long retry(int n){return Math.min(300000,5000L<<Math.min(6,n));}
    void start(){
        if(stopped||!active.compareAndSet(false,true))return;
        if(!once&&!listening)try{
            IntentFilter f=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
            f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
            if(Build.VERSION.SDK_INT>=33)c.registerReceiver(listener,f,Context.RECEIVER_EXPORTED);
            else c.registerReceiver(listener,f);
            listening=true;
        }catch(RuntimeException ignored){}
        new Thread(this::transfer,"MicroSenseSync").start();
    }
    void transfer(){
        SharedPreferences p=WristLink.store(c);
        String address=p.getString("peer","");
        boolean ok=false,radioOff=false;
        String reason="连接中断";
        Runnable timeout=this::abort;
        try{
            BluetoothAdapter bt=BluetoothAdapter.getDefaultAdapter();
            if(bt==null||!bt.isEnabled()||address.isEmpty()){radioOff=bt==null||!bt.isEnabled();reason="请打开蓝牙";throw new IOException();}
            BluetoothDevice device=bt.getRemoteDevice(address);
            if(device.getBondState()!=BluetoothDevice.BOND_BONDED){reason="请重新配对";throw new IOException();}
            if(send){
                socket=device.createRfcommSocketToServiceRecord(WristLink.CHANNEL);
                if(stopped)return;
                handler.postDelayed(timeout,25000);socket.connect();
            }else{
                server=bt.listenUsingRfcommWithServiceRecord("MicroSense",WristLink.CHANNEL);
                if(stopped)return;
                socket=server.accept();server.close();
                handler.postDelayed(timeout,25000);
            }
            if(stopped||!device.equals(socket.getRemoteDevice()))throw new IOException();
            if(send){
                JSONObject packet=WristLink.payload(c);
                PairedData.advertise(packet,address);compact(packet,p.getString("ack/"+address,""));
                write(socket.getOutputStream(),packet);
                JSONObject reply=read(socket.getInputStream());
                if(stopped||!address.equals(p.getString("peer","")))return;
                if(reply.optBoolean("full")){
                    p.edit().remove("ack/"+address).apply();
                    packet=WristLink.payload(c);PairedData.advertise(packet,address);compact(packet,"");
                    write(socket.getOutputStream(),packet);
                    reply=read(socket.getInputStream());
                }
                if(stopped||!address.equals(p.getString("peer","")))return;
                if(reply.has("accepted")&&reply.getLong("accepted")!=packet.getLong("at"))throw new IOException();
                if(reply.has("study")&&reply.optLong("accepted",-1)==packet.getLong("at")){
                    JSONObject segment=PairedData.match(address,reply.getJSONObject("study"),packet.getLong("at"),System.currentTimeMillis());
                    if(stopped||!address.equals(p.getString("peer","")))return;
                    write(socket.getOutputStream(),segment);
                }
                if(packet.getLong("at")>=p.getLong("lastAck",0)){
                    boolean changed=reply.has("plan")&&reply.has("phoneMode")&&(
                        reply.optInt("goal",0)!=p.getInt("goal",0)&&reply.has("goal")||
                        reply.optInt("first",0)!=p.getInt("first",0)&&reply.has("first")||!reply.optString("feedbackRev","").equals(p.getString("feedbackRev",""))||
                        !reply.optJSONObject("plan").optString("rev").equals(Scenes.read(p,"plan").optString("rev"))||
                        !reply.optJSONObject("phoneMode").optString("uid").equals(Scenes.read(p,"phoneMode").optString("uid")));
                    Journal.accept(p,reply);
                    if(changed)expedite=true;
                    // Retry a slow label exchange once before the short sensor cache expires.
                    String clip=reply.optString("clipId","");
                    if(!clip.isEmpty()&&!clip.equals(p.getString("cameraAck",""))
                        &&!clip.equals(p.getString("cameraId",""))&&!clip.equals(p.getString("retriedClip",""))){
                        p.edit().putString("retriedClip",clip).apply();expedite=true;
                    }
                    p.edit().putString("ack/"+address,reply.optString("ack",""))
                        .putLong("lastAck",packet.getLong("at")).putLong("sync",System.currentTimeMillis()).apply();
                }
            }else{
                JSONObject packet=read(socket.getInputStream());
                if(!expand(packet,p)){
                    write(socket.getOutputStream(),new JSONObject().put("full",true));
                    packet=read(socket.getInputStream());
                    if(!expand(packet,p))throw new IOException();
                }
                synchronized(WristLink.class){
                    if(stopped||!address.equals(p.getString("peer","")))return;
                    WristLink.receive(c,packet);
                    if(received!=null)received.run();
                }
                JSONObject study=PairedData.request(p,packet);
                JSONObject reply=responseFor(p,packet).put("accepted",packet.getLong("at"))
                    .put("ack",digest(packet.getJSONArray("journal")));
                if(study!=null)reply.put("study",study);
                write(socket.getOutputStream(),reply);
                if(study!=null){
                    JSONObject segment=read(socket.getInputStream());
                    if(!stopped)PairedData.receive(c,address,segment);
                    if(received!=null)received.run();
                }
            }
            ok=true;
        }catch(SecurityException denied){reason="请授权附近设备";}catch(Exception ignored){}finally{
            handler.removeCallbacks(timeout);abort();
            active.set(false);
            if(!stopped&&address.equals(p.getString("peer",""))){
                long delay=ok?(send?(interval(p)):150):retry(failures++);
                if(ok)failures=0;
                if(radioOff&&listening)delay=300000;
                // Short acknowledgement window only after a phone-directed prompt.
                if(ok&&send&&!p.getBoolean("idle",false)){
                    org.json.JSONArray history=Journal.events(p);
                    org.json.JSONObject last=history.optJSONObject(history.length()-1);
                    if(last!=null&&last.optString("channel").startsWith("手机")&&
                        System.currentTimeMillis()-last.optLong("t")<120000&&
                        !last.optString("id").equals(Scenes.read(p,"response").optString("id")))delay=30000;
                }
                p.edit().putString("radio",ok?(send?"已同步":"已接收，等待下次同步"):reason+(once?" · 请手动重试":""))
                    .putLong("retryAt",ok||once?0:System.currentTimeMillis()+delay).apply();
                if(ok&&send&&PairedData.remaining(address)>0)delay=12000;
                if(ok&&expedite&&send)delay=2500;
                expedite=false;
                if(!once&&!active.get()){handler.removeCallbacks(retryTask);handler.postDelayed(retryTask,delay);}
            }
        }
    }
}

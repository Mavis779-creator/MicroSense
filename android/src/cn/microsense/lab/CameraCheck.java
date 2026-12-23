package cn.microsense.lab;

import android.app.*;
import org.json.*;
import android.content.*;
import android.graphics.*;
import android.hardware.Camera;
import java.util.concurrent.*;
import java.time.LocalDate;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

@SuppressWarnings("deprecation")
public final class CameraCheck extends Activity {
    final Handler handler=new Handler(Looper.getMainLooper());
    final ArrayList<Bitmap> frames=new ArrayList<>();
    final ArrayList<Long> times=new ArrayList<>();
    boolean habit,active,study;
    int minutes;
    String grant;
    long offset;
    Spinner side;
    Camera camera;
    TextureView preview;
    ImageView still;
    LinearLayout column,review;
    TextView note,stamp;
    Button start,resetPose;
    SeekBar seek;
    long begin,last;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final ArrayList<Landmarks.Reading> reads=new ArrayList<>();
    Landmarks detector;
    BodySession body;
    int session;
    View overlay;
    Landmarks.Reading current;
    ScrollView page;
    Button confirm;
    void mark(Landmarks.Reading r){current=r;overlay.invalidate();}
    void drawPoints(Canvas c){
        if(current==null||!habit)return;
        Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);ink.setStyle(Paint.Style.STROKE);
        c.scale(c.getWidth()/240f,c.getHeight()/320f);
        for(int k=0;k<2;k++){
            ink.setColor(k==0?Color.BLACK:Color.WHITE);ink.setStrokeWidth(k==0?4:1.6f);
            c.drawCircle(current.mouthX,current.mouthY,7,ink);
            if(current.hand){
                c.drawLine(current.mouthX,current.mouthY,current.tipX,current.tipY,ink);
                c.drawCircle(current.tipX,current.tipY,4,ink);
            }
        }
    }
    SharedPreferences prefs;
    String peer;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView line(LinearLayout box,String s,int size){
        TextView t=new TextView(this);t.setTextSize(size);t.setText(s);t.setTextColor(Color.BLACK);
        t.setPadding(0,dp(6),0,dp(6));box.addView(t);return t;
    }
    Button button(LinearLayout box,String s,View.OnClickListener l){
        Button b=new Button(this);b.setText(s);b.setOnClickListener(l);
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        shape.setCornerRadius(dp(24));shape.setStroke(dp(1),Color.DKGRAY);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x18000000),shape,null));
        b.setTextColor(Color.BLACK);b.setTextSize(16);b.setAllCaps(false);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(48));
        params.setMargins(0,dp(6),0,dp(6));box.addView(b,params);return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        study=getIntent().getBooleanExtra("study",false);
        minutes=getIntent().getIntExtra("minutes",1)==5?5:1;
        habit=study||getIntent().getBooleanExtra("habit",false);
        prefs=WristLink.store(this);
        page=new ScrollView(this);page.setBackgroundColor(Color.WHITE);
        column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20),dp(38),dp(20),dp(46));page.addView(column);
        button(column,"‹  返回",v->finish());
        line(column,study?"配对采集":habit?"手指与嘴部定位":"坐姿提醒",24);
        if(study){
            side=new Spinner(this);
            side.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"左腕佩戴","右腕佩戴"}));
            column.addView(side,-1,dp(46));
        }
        line(column,study?"请核对佩戴侧。选取 3 秒动作，确认后保存视觉关键点和腕部六轴，不保存视频。":habit?"请只让戴表的手入镜，保持脸部可见。12 秒内自动选择指尖靠近嘴部的片段。":"固定手机，与眼睛平齐。以舒适坐姿看向镜头，保持片刻。检测时会提示距离、高度及倾斜变化。",15);
        FrameLayout box=new FrameLayout(this);
        int w=Math.min(dp(216),Math.max(dp(138),getResources().getDisplayMetrics().heightPixels*28/100));
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(w,w*4/3);
        layout.gravity=Gravity.CENTER_HORIZONTAL;column.addView(box,layout);
        box.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(20));}});
        box.setClipToOutline(true);
        preview=new TextureView(this);preview.setAlpha(0);still=new ImageView(this);
        box.addView(preview);box.addView(still);
        overlay=new View(this){protected void onDraw(Canvas c){drawPoints(c);}};box.addView(overlay);
        note=line(column,habit&&!ready()?"可先试拍。同步校准需要开启习惯觉察，连接新版手表并用标准档连续采样。":"画面仅在本页处理，退出即清除。",16);
        start=button(column,habit?"开始定位 · 12 秒":"开始检测 · "+minutes+" 分钟",v->{
            if(camera!=null){stop(true);return;}
            if(checkSelfPermission("android.permission.CAMERA")!=0)requestPermissions(new String[]{"android.permission.CAMERA"},23);
            else open();
        });
        if(!habit){
            resetPose=button(column,"重新设定舒适位置",v->{
                if(body!=null&&camera!=null){body.recalibrate();note.setText("正对镜头，保持舒适位置");}
            });
            resetPose.setVisibility(View.GONE);
        }
        review=new LinearLayout(this);review.setOrientation(LinearLayout.VERTICAL);column.addView(review,-1,-2);
        review.setVisibility(View.GONE);
        stamp=line(review,"",15);seek=new SeekBar(this);review.addView(seek,-1,dp(48));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
            public void onProgressChanged(SeekBar s,int i,boolean user){show(i);}
        });
        confirm=button(review,"确认这段动作",v->choose());
        line(column,study?"只采集本人自愿提供的自然动作，不要刻意咬指甲。选段不会写入个人模板。":habit?"连线表示指尖与嘴部的平面距离，靠近不代表咬指甲。确认后仅同步时间、类别和靠近时长。画面不保存。":"仅作相对位置参照，无法判断脊柱姿态或身体损伤。",14);
        setContentView(page);
    }
    boolean ready(){if(study)return PairedData.ready(prefs);return prefs.contains("peer")&&prefs.getInt("watchBuild",0)>=18&&prefs.getInt("goal",1)>=2&&prefs.getBoolean("hardware",false)&&!prefs.getBoolean("low",false);}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code!=23)return;
        if(results.length>0&&results[0]==0)preview.post(()->{if(active)open();});
        else note.setText("未授权相机，仍可使用日常记录和手表留样。");
    }
    void open(){
        if(!active||camera!=null||!preview.isAvailable())return;
        wipe();
        if(study&&(!ready()||PairedData.pending(prefs))){note.setText("请检查手表采集授权及上一段同步状态");return;}
        grant=prefs.getString("grant","");
        offset=System.currentTimeMillis()-SystemClock.elapsedRealtime();
        peer=ready()?prefs.getString("peer",""):"";
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();int n=Camera.getNumberOfCameras(),i=0;
            for(;i<n;i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT)break;}
            if(i==n)throw new IllegalStateException();
            camera=Camera.open(i);
            Camera.Parameters params=camera.getParameters();
            for(Camera.Size size:params.getSupportedPreviewSizes())if(size.width==640&&size.height==480){
                params.setPreviewSize(640,480);camera.setParameters(params);break;
            }
            camera.setDisplayOrientation((360-(info.orientation+90*getWindowManager().getDefaultDisplay().getRotation())%360)%360);
            camera.setPreviewTexture(preview.getSurfaceTexture());camera.startPreview();preview.setAlpha(1);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            body=new BodySession();last=-1;session++;begin=SystemClock.elapsedRealtime();
            if(!habit)resetPose.setVisibility(View.VISIBLE);
            start.setText(habit?"提前结束并回看":"结束参照");
            note.setText("正在加载离线模型…");
            int token=session;
            worker.execute(()->{
                try{
                    if(detector==null)detector=new Landmarks(name->getAssets().open(name),habit);
                    handler.post(()->{if(token==session&&active){begin=SystemClock.elapsedRealtime();handler.post(tick);}});
                }catch(Exception|LinkageError err){fail(token);}
            });
        }catch(Exception e){stop(false);note.setText("前置镜头不可用，请检查权限或关闭其他相机应用。");}
    }
    void fail(int token){
        handler.post(()->{if(token==session){stop(false);note.setText("离线模型不可用，请重试或使用手表留样。");}});
    }
    final Runnable tick=new Runnable(){public void run(){
        if(camera==null||!active)return;
        long now=SystemClock.elapsedRealtime();
        long remain=(habit?12000:minutes*60000)-(now-begin);
        if(remain<=0){stop(true);return;}
        try{
            long ts=preview.getSurfaceTexture().getTimestamp();
            if(ts<=0||ts==last){handler.postDelayed(this,100);return;}
            last=ts;
            long time=offset+now;
            Bitmap b=preview.getBitmap(240,320);
            if(b==null){handler.postDelayed(this,100);return;}
            int token=session;
            worker.execute(()->{
                try{
                    Landmarks.Reading r=detector.read(b);
                    handler.post(()->{
                        if(token!=session||!active){b.recycle();return;}
                        mark(r);
                        String state;
                        if(habit){
                            frames.add(b);times.add(time);reads.add(r);
                            state=r==null?"请将脸放入画面":!r.hand?"请让戴表的手入镜":r.near()?"指尖靠近嘴部":"已定位指尖和嘴部";
                        }else{
                            b.recycle();int before=body.alerts;
                            state=body.update(now,r);
                            if(body.alerts>before)note.announceForAccessibility(state);
                        }
                        note.setText(state+" · "+((remain+999)/1000)+" 秒");
                        handler.postDelayed(tick,Math.max(10,(habit?220:600)-(SystemClock.elapsedRealtime()-now)));
                    });
                }catch(Exception|LinkageError err){b.recycle();fail(token);}
            });
        }catch(RuntimeException e){stop(false);note.setText("读取中断，请重试。");}
    }};
    void recordBody(){
        if(habit||body==null||body.validMs<1000)return;
        String key=LocalDate.now().toString();
        prefs.edit().putLong("poseMs"+key,prefs.getLong("poseMs"+key,0)+body.validMs)
          .putLong("poseNear"+key,prefs.getLong("poseNear"+key,0)+body.nearMs)
          .putLong("poseDown"+key,prefs.getLong("poseDown"+key,0)+body.downMs)
          .putLong("poseLean"+key,prefs.getLong("poseLean"+key,0)+body.leanMs)
          .putLong("offsetMs"+key,prefs.getLong("offsetMs"+key,0)+body.offsetMs)
          .putInt("poseAlerts"+key,prefs.getInt("poseAlerts"+key,0)+body.alerts)
          .putInt("poseReturn"+key,prefs.getInt("poseReturn"+key,0)+body.recovered).apply();
        body.validMs=0;
    }
    void stop(boolean done){
        session++;handler.removeCallbacks(tick);mark(null);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);recordBody();
        if(camera!=null){try{camera.stopPreview();}catch(RuntimeException ignored){}camera.release();camera=null;}
        if(!habit)resetPose.setVisibility(View.GONE);
        preview.setAlpha(0);start.setText("重新开始");
        if(!done)return;
        if(habit&&times.size()>1&&times.get(times.size()-1)-times.get(0)>=3000){
            int best=BodySession.suggest(times,reads);
            int index=best>=0?best:times.size()-1;
            review.setVisibility(View.VISIBLE);seek.setMax(times.size()-1);seek.setProgress(index);show(index);
            note.setText(best>=0?"已定位靠近片段，请核对动作。":"未发现持续靠近。可回看并标记对照动作。");
            page.post(()->page.smoothScrollTo(0,Math.max(0,review.getBottom()-page.getHeight()+dp(58))));
        }else note.setText(habit?"画面不足 3 秒，请重试。":body.stable>=3?"偏离 "+Math.round(body.offsetMs/1000f)+" 秒 · 提醒 "+body.alerts+" 次，回到参照 "+body.recovered+" 次。":"未能建立参照，请调整光线和角度。");
    }
    void show(int i){
        if(i>=frames.size())return;
        mark(reads.get(i));still.setImageBitmap(frames.get(i));
        int ms=BodySession.contact(times,reads,i);
        confirm.setText(study?"选择这 3 秒的动作":ms>=600?"核对靠近动作":"标记对照动作");float t=(times.get(i)-times.get(0))/1000f;
        stamp.setText(t<3?"向右拖动，至少保留 3 秒":String.format(Locale.CHINA,"最后 3 秒    %.1f – %.1f 秒",t-3,t));
    }
    void choose(){
        if(times.isEmpty())return;
        int i=seek.getProgress();long end=times.get(i);
        if(end-times.get(0)<3000){note.setText("请选择第 3 秒之后的画面。");return;}
        for(int k=i;k>0&&times.get(k)>end-3000;k--)if(times.get(k)-times.get(k-1)>750){note.setText("画面有中断，请重新采样。");return;}
        if(!ready()||!peer.equals(prefs.getString("peer",""))){note.setText("仅供预览。请连接手表并开启标准档习惯觉察后重拍。");return;}
        int ms=BodySession.contact(times,reads,i);
        if(study){submit(i,ms);return;}
        String[] labels=ms>=600?new String[]{"确认是咬指甲","喝水","托腮","摸脸"}:new String[]{"喝水","托腮","摸脸"};
        int[] codes=ms>=600?new int[]{0,7,8,15}:new int[]{7,8,15};
        new AlertDialog.Builder(this).setTitle("确认并同步给手表").setItems(labels,(d,k)->{
            if(!active||times.isEmpty()||!ready()||!peer.equals(prefs.getString("peer","")))return;
            long now=System.currentTimeMillis();
            if(now-end>=180000||now<end){note.setText("已过期，请重拍。");return;}
            if(now-prefs.getLong("clipTime",0)<180000){note.setText("上一段仍在等待同步。");return;}
            prefs.edit().putLong("clipTime",end).putString("clipPeer",peer).putInt("clipLabel",codes[k]).putInt("clipNearMs",ms)
                .putString("clipId",UUID.randomUUID().toString()).putString("clipStatus","等待手表核对 · "+labels[k]).apply();
            finish();
        }).setNegativeButton("取消",null).show();
    }
    void submit(int i,int near){
        final int[] codes={0,7,8,15,4,11};
        String[] labels={"咬指甲","喝水","托腮","摸脸","静坐","其他动作"};
        new AlertDialog.Builder(this).setTitle("仅记录自己确认的动作").setItems(labels,(d,k)->{
            if(!active||times.size()<=i||!grant.equals(prefs.getString("grant",""))||!ready()
                ||!peer.equals(prefs.getString("peer",""))||PairedData.pending(prefs)){
                note.setText("采集授权或同步状态已变化，请重新检查");return;
            }
            long end=times.get(i),now=System.currentTimeMillis();
            if(now-end>=PairedData.TTL||now<end||Math.abs(now-SystemClock.elapsedRealtime()-offset)>120){
                note.setText("时间已变化，请重新采集");return;
            }
            try{
                String id=UUID.randomUUID().toString();
                JSONArray seq=new JSONArray();int faces=0,hands=0;
                for(int kf=0;kf<=i;kf++){
                    long delta=times.get(kf)-end;
                    if(delta< -3000)continue;
                    Landmarks.Reading r=reads.get(kf);
                    JSONArray f=new JSONArray().put(delta);
                    if(r!=null){
                        faces++;
                        f.put(r.eyes).put(r.tilt).put(r.mouthX).put(r.mouthY);
                        if(r.hand){hands++;f.put(r.tipX).put(r.tipY).put(r.distance);}
                    }
                    seq.put(f);
                }
                if(seq.length()<6||seq.getJSONArray(0).getLong(0)>-2400||faces*2<seq.length()){
                    note.setText("清晰正脸或连续画面不足，请重拍");return;
                }
                JSONObject row=new JSONObject().put("schema",1).put("participant",PairedData.subject(prefs))
                    .put("id",id).put("label",codes[k]).put("side",side.getSelectedItemPosition()==0?"L":"R")
                    .put("nearMs",near).put("faceFrames",faces).put("handFrames",hands)
                    .put("suggested",BodySession.suggest(times,reads)==i).put("frames",seq);
                prefs.edit().putString("pairId",id).putString("pairGrant",grant).putString("pairPeer",peer)
                    .putLong("pairEnd",end).putString("pairRow",row.toString())
                    .putString("pairStatus","等待手表回传 · "+labels[k]).apply();
                finish();
            }catch(JSONException error){note.setText("画面无效，请重新采集");}
        }).setNegativeButton("不确定，取消",null).show();
    }
    void wipe(){still.setImageDrawable(null);frames.clear();times.clear();reads.clear();review.setVisibility(View.GONE);
        }
    @Override protected void onDestroy(){
        worker.execute(()->{if(detector!=null)detector.close();});worker.shutdown();super.onDestroy();
    }
    @Override protected void onResume(){super.onResume();active=true;}
    @Override protected void onPause(){active=false;stop(false);wipe();note.setText("已暂停，请重新开启。");super.onPause();}
}

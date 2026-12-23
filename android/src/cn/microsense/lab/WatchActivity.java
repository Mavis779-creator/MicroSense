package cn.microsense.lab;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.util.Locale;

public final class WatchActivity extends Activity {
    final Handler handler=new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    WristLink link;
    TextView status,summary;
    Button start,rest,later,cancel,sceneButton,collect;
    LinearLayout list;
    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    TextView text(String s){
        TextView v=new TextView(this);v.setGravity(Gravity.CENTER);v.setTextColor(0xffffffff);
        v.setText(s);v.setTextSize(14);v.setPadding(0,dp(6),0,dp(6));list.addView(v);return v;
    }
    void changeScene(int i,int min){
        Scenes.select(prefs,true,i,min);
        WatchMonitor m=WatchMonitor.current;if(m!=null){m.flush();if(m.pipe!=null)m.pipe.request();else m.connect();}
    }
    Button add(String title,Runnable click){
        Button b=new Button(this);b.setText(title);b.setTextSize(13);b.setAllCaps(false);
        b.setTextColor(0xffffffff);android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        boolean main=title.equals("开始监测");
        bg.setColors(main?new int[]{0xff307a6b,0xff165a54}:new int[]{0xff263331,0xff182320});
        bg.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.TL_BR);
        bg.setStroke(dp(1),main?0xff519688:0xff364541);bg.setCornerRadius(dp(26));
        b.setPadding(dp(8),dp(7),dp(8),dp(7));b.setTextSize(main?16:14);
        b.setOnTouchListener((v,event)->{
            boolean down=event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN;
            if(down||event.getActionMasked()==android.view.MotionEvent.ACTION_UP||event.getActionMasked()==android.view.MotionEvent.ACTION_CANCEL){
                float scale=down?.972f:1f;
                v.animate().cancel();
                v.animate().scaleX(scale).scaleY(scale).setDuration(down?75:180)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            }
            return false;
        });
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x45ffffff),bg,null));b.setMinHeight(dp(main?52:48));
        b.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);list.addView(b,lp);return b;
    }
    void say(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=WristLink.store(this);link=new WristLink(this,true);
        link.selected=()->{
            if(WatchMonitor.current!=null)WatchMonitor.current.connect();
            else{AutoPipe one=new AutoPipe(getApplicationContext(),true);one.once=true;one.start();}
        };
        ScrollView scroll=new ScrollView(this);
        list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);
        int edge=dp(getResources().getConfiguration().isScreenRound()?28:12);
        list.setPadding(edge,edge,edge,edge);
        scroll.setBackgroundColor(0xff0b1110);scroll.addView(list);setContentView(scroll);
        text("知微 · 腕部监测").setTextSize(16);
        status=text("");
        start=add("开始监测",()->{
            if(WatchMonitor.current!=null){WatchMonitor.message="已停止";stopService(new Intent(this,WatchMonitor.class));return;}
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0){
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},71);return;
            }
            if(prefs.getBoolean("save",false)&&prefs.getInt("goal",1)==2){
                new AlertDialog.Builder(this).setMessage("习惯觉察需要标准档。切换后再开始？")
                    .setPositiveButton("切换到标准档",(d,i)->{prefs.edit().putBoolean("save",false).apply();start.performClick();})
                    .setNegativeButton("取消",null).show();return;
            }
            new AlertDialog.Builder(this).setMessage("请戴在常用手。息屏继续采集腕部六轴，最长两小时。没有离腕信号时佩戴未核实。只存统计，标注才保存片段。")
                .setPositiveButton("已佩戴，开始",(d,i)->startForegroundService(new Intent(this,WatchMonitor.class)))
                .setNegativeButton("取消",null).show();
        });
        sceneButton=add("切换场景",()->new AlertDialog.Builder(this).setItems(new String[]{"日常","学习","会议","休闲","勿扰","恢复日程"},(d,i)->{
            if(i==5){changeScene(-1,0);return;}
            new AlertDialog.Builder(this).setItems(new String[]{"30 分钟","1 小时","2 小时","直到手动恢复"},(a,k)->changeScene(i,new int[]{30,60,120,0}[k])).show();
        }).show());
        rest=add("开始短休",()->{WatchMonitor m=WatchMonitor.current;if(m!=null)m.takeBreak();});
        cancel=add("取消短休，继续监测",()->{if(WatchMonitor.current!=null)WatchMonitor.current.cancelBreak();});
        later=add("延后 5 分钟",()->{WatchMonitor m=WatchMonitor.current;if(m!=null)m.defer();});
        collect=add("配对采集",()->{
            WatchMonitor m=WatchMonitor.current;
            String addr=prefs.getString("peer","");
            if(PairedData.remaining(addr)>0){
                PairedData.end();say("已停止配对采集");if(m!=null&&m.pipe!=null)m.pipe.request();return;
            }
            if(addr.isEmpty()||m==null||m.saver||!m.verified||!m.on||m.rest>=0){
                say("请先连接手机，佩戴手表并开始标准档监测");return;
            }
            new AlertDialog.Builder(this).setTitle("开启配对采集？")
                .setMessage("30 分钟内，允许已配对手机取回选中的 3 秒腕部六轴数据。仅用于自愿采集，可随时停止。")
                .setPositiveButton("同意开启",(d,i)->{
                    if(WatchMonitor.current!=m||!addr.equals(prefs.getString("peer",""))||!m.on)return;
                    PairedData.begin(addr);
                    if(m.pipe!=null)m.pipe.request();else m.connect();
                    say("已开启，请等待 15 秒再拍摄");
                }).setNegativeButton("取消",null).show();
        });
        add("个人校准 · 留样",()->{
            WatchMonitor m=WatchMonitor.current;
            if(m==null||m.saver||!m.on||m.motion.state==0){say("请佩戴并开启标准监测，连续活动 12 秒");return;}
            if(m.buffer.accel.isEmpty()||m.buffer.gyro.isEmpty()){say("等待六轴信号");return;}
            long ns=Math.min(m.buffer.accel.getLast().ns,m.buffer.gyro.getLast().ns);
            if(SystemClock.elapsedRealtimeNanos()-ns>2500000000L){say("数据已过期");return;}
            float[][] window=m.buffer.windows(ns);
            if(window==null||window.length<4){say("连续读数不足 12 秒");return;}
            long end=System.currentTimeMillis()-(m.now()-ns/1000000);
            int[] order={0,15,8,7,9,10,1,2,3,4,5,6,11,12,13,14};
            String[] items=new String[order.length];
            for(int i=0;i<order.length;i++){
                int k=order[i];
                items[i]=Personal.LABELS[k]+(i<4?"  ·  "+prefs.getInt("examples/"+k,0)+" 段":"");
            }
            new AlertDialog.Builder(this).setTitle("刚才 12 秒 · 以末尾 3 秒为准")
                .setItems(items,(d,index)->{int label=order[index];new AlertDialog.Builder(this)
                    .setMessage("仅保存自然发生的动作，请勿刻意咬指甲。保存腕部六轴与标签「"+Personal.LABELS[label]+"」到本表？")
                    .setPositiveButton("保存",(dlg,x)->{
                        if(WatchMonitor.current!=m||!m.on)return;
                        WatchMonitor.io.execute(()->{
                            try{
                                Personal.add(m.db,label,window,end);m.reload();
                                prefs.edit().putInt("cal"+LocalDate.now(),1).apply();
                                runOnUiThread(()->say("已保存，正在更新个人模型"));
                            }catch(Exception ex){runOnUiThread(()->say("请间隔 12 秒，最多 60 段"));}
                        });
                    }).setNegativeButton("取消",null).show();}).show();
        });
        summary=text("");summary.setVisibility(View.GONE);
        Button detail=add("查看今日详情",()->{});
        detail.setOnClickListener(v->{
            boolean show=summary.getVisibility()!=View.VISIBLE;
            summary.setVisibility(show?View.VISIBLE:View.GONE);
            detail.setText(show?"收起今日详情":"查看今日详情");
        });
        text("手机与同步").setTextColor(0xffabd5c9);
        add("授权蓝牙自动同步",()->{
            WatchMonitor m=WatchMonitor.current;if(m!=null)m.flush();link.pick();
        });
        add("立即同步",()->{
            if(!prefs.contains("peer")){link.pick();return;}
            if(WatchMonitor.current!=null){WatchMonitor.current.flush();WatchMonitor.current.connect();}
            else{AutoPipe one=new AutoPipe(getApplicationContext(),true);one.once=true;one.start();}
        });
        add("关闭自动同步",()->{
            prefs.edit().remove("peer").putString("radio","自动同步关闭").apply();
            if(WatchMonitor.current!=null)WatchMonitor.current.connect();
        });
        add("提醒与省电设置",()->{
            String[] options={"5 / 15 / 25 分钟","15 / 25 / 35 分钟","25 / 35 / 45 分钟",
                prefs.getBoolean("alertsOn",true)?"关闭提醒":"开启提醒",prefs.getBoolean("save",false)?"切到标准模式":"切到省电模式"};
            new AlertDialog.Builder(this).setItems(options,(d,i)->{
                if(i<3)prefs.edit().putInt("first",5+i*10).apply();
                if(i==3)prefs.edit().putBoolean("alertsOn",!prefs.getBoolean("alertsOn",true)).apply();
                if(i==4)prefs.edit().putBoolean("save",!prefs.getBoolean("save",false)).apply();
                say(i==4?"下次开始生效":"已保存");
            }).show();
        });
        add("监测目标",this::goal);
        if(!prefs.contains("goal"))prefs.edit().putInt("goal",1).apply();
        text("省电档降低采样率，可能缺测，暂停个性化分类。固定朝向指表体方向稳定，不能测量腕关节受力。");
        add("清除表端记录",()->{
            if(WatchMonitor.current!=null){say("请先停止监测");return;}
            new AlertDialog.Builder(this).setMessage("删除本表统计、样本和设置？手机已接收的副本需另外删除。")
                .setPositiveButton("清除",(d,i)->{
                    link.close();prefs.edit().clear().apply();
                    WatchMonitor.io.execute(()->{
                        try(History db=new History(this)){db.clear();}
                        runOnUiThread(()->say("记录已清除"));
                    });
                }).setNegativeButton("取消",null).show();
        });
    }
    void goal(){
        new AlertDialog.Builder(this).setTitle("监测设置")
            .setItems(new String[]{"腕部持续活动","仅习惯觉察 · 只记录","腕部活动与习惯觉察"},(d,i)->prefs.edit().putInt("goal",i+1).apply()).show();
    }
    final Runnable render=new Runnable(){
        @Override public void run(){
            WatchMonitor m=WatchMonitor.current;
            String day=LocalDate.now().toString();
            start.setText(m==null?"开始监测":"停止监测");
            later.setVisibility(m!=null&&!m.alert.isEmpty()&&m.rest<0?View.VISIBLE:View.GONE);
            cancel.setVisibility(m!=null&&m.rest>=0?View.VISIBLE:View.GONE);
            rest.setEnabled(m!=null&&m.on&&(m.rest<0||m.now()-m.rest>=60000));
            rest.setAlpha(rest.isEnabled()?1f:.55f);
            rest.setText(m==null||m.rest<0?"开始短休":m.now()-m.rest>=60000?"确认已休息":"短休剩余 "+(60-(m.now()-m.rest)/1000)+" 秒");
            int n=0;if(m!=null&&m.refs!=null)for(double[] ref:m.refs)if(ref!=null)n++;
            status.setText(m==null?WatchMonitor.message:(m.rest>=0?"短休中":WatchMonitor.message)+"\n"+
                (m.verified?(m.on?"已佩戴":"离腕或等待中"):"佩戴未核实")+" · "+m.motion.span/60+" 分 "+m.motion.span%60+" 秒"+
                (m.alert.isEmpty()?"":"\n"+m.alert));
            int before=m==null?prefs.getInt("before",-1):m.batteryStart,after=m==null?prefs.getInt("after",-1):m.battery();
            int left=PairedData.remaining(prefs.getString("peer",""));
            collect.setText(left>0?"停止采集 · "+((left+59999)/60000)+" 分":"配对采集");
            StringBuilder desc=new StringBuilder("今日");
            for(int i=0;i<5;i++)desc.append("\n").append(WristMotion.LABEL[i+1]).append(" ").append((prefs.getInt(WristLink.KEYS[i]+day,0)+(m==null?0:m.pending[i]))/60).append(" 分");
            desc.append("\n息屏有效 ").append((prefs.getInt("screenOff"+day,0)+(m==null?0:m.pending[7]))/60).append(" 分");
            desc.append("\n").append(m==null?prefs.getString("power",""):m.mode);
            desc.append("\n本轮 ").append((m==null?prefs.getLong("runtime",0):m.now()-m.start)/60000).append(" 分 · 断采 ").append(m==null?prefs.getInt("gaps",0):m.missed);
            try{
                org.json.JSONObject scene=Scenes.state(prefs);
                sceneButton.setText(scene.getString("name")+"  ·  切换场景");
                desc.insert(0,scene.getString("name")+(scene.optBoolean("clash")?" · 减少打扰":"")+
                    (Scenes.read(prefs,"watchMode").optString("uid").equals(prefs.getString("echoWatch",""))?"":" · 待同步")+"\n");
            }catch(Exception ignored){}
            if(before>=0&&after>=0)desc.append("\n电量 ").append(before).append("% → ").append(after).append("%");
            int goal=prefs.getInt("goal",1);
            desc.append("\n").append(goal==1?"腕部活动":goal==2?"习惯觉察":"腕部与习惯");
            if(m!=null){
                desc.append("\n已校准 ").append(n).append(" 类");
                if(goal>=2)desc.append("\n").append(!m.verified?"佩戴未核实，习惯暂停":m.saver?"省电档暂停习惯识别":m.ready()?"个人模型已就绪":"需目标和三类对照");
                if(m.rest<0&&m.lastSample>0)desc.append("\n最近有效采样 ").append(Math.max(0,(System.currentTimeMillis()-m.lastSample)/1000)).append(" 秒前");
            }
            if(prefs.contains("peer"))desc.append("\n").append(prefs.getString("peerName","已配对设备"));
            desc.append("\n").append(prefs.getString("radio","未授权同步"));
            long retry=prefs.getLong("retryAt",0)-System.currentTimeMillis();
            if(prefs.contains("peer")&&retry>0&&m!=null)desc.append(" · ").append((retry+999)/1000).append(" 秒后重试");
            if(prefs.getLong("sync",0)>0)desc.append("\n上次同步 ").append(android.text.format.DateUtils.getRelativeTimeSpanString(prefs.getLong("sync",0)));
            summary.setText(desc.toString());
            handler.postDelayed(this,getSystemService(android.os.PowerManager.class).isInteractive()?1000:15000);
        }
    };
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] result){
        super.onRequestPermissionsResult(code,names,result);
        if(result.length==0||result[0]!=0){say("未授权，功能未启用");return;}
        if(code==72)link.pick();else if(code==71)start.performClick();
    }
    @Override public void onResume(){super.onResume();render.run();}
    @Override public void onPause(){handler.removeCallbacks(render);super.onPause();}
    @Override public void onDestroy(){link.close();super.onDestroy();}
}

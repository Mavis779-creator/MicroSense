package cn.microsense.lab;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.util.Locale;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String[] TABS={"首页","行为","改善","我的"};
    private final Handler main=new Handler(Looper.getMainLooper());
    private History db;
    private SharedPreferences prefs;
    private LinearLayout root,body;
    private TextView status, totals, system;
    private Session session;
    private int page, days=1, version;
    private boolean foreground;

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density*v); }
    private long now() { return SystemClock.elapsedRealtime(); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("options",MODE_PRIVATE);
        db=new History(getApplicationContext());
        root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);
            return i;
        });
        setContentView(root);
        if (state!=null) page=state.getInt("page",0);
    }
    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page",page);
    }
    @Override public void onResume() {
        super.onResume();
        foreground=true;
        show(page);
    }
    @Override public void onPause() {
        foreground=false;
        stop();
        version++;
        if (system!=null) system.setText("已暂停");
        super.onPause();
    }
    @Override public void onDestroy() {
        IO.execute(db::close);
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        if (session!=null) { stop(); show(1); }
        else if (page!=0) show(0);
        else super.onBackPressed();
    }

    private TextView label(String text,int size,boolean bold) {
        TextView v=new TextView(this);
        v.setText(text); v.setTextSize(size); v.setTextColor(Color.BLACK);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(dp(3),1);
        v.setPadding(0,dp(6),0,dp(6));
        body.addView(v,new LinearLayout.LayoutParams(-1,-2));
        return v;
    }
    private void section(String name) {
        View line=new View(this); line.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,1);
        lp.setMargins(0,dp(18),0,dp(8)); body.addView(line,lp);
        label(name,18,true);
    }
    private void outline(TextView v,int width) {
        GradientDrawable d=new GradientDrawable();
        d.setStroke(dp(width),Color.BLACK); d.setCornerRadius(dp(10));
        v.setBackground(d); v.setGravity(Gravity.CENTER);
        v.setPadding(dp(6),dp(12),dp(6),dp(12));
    }
    private TextView action(String title,Runnable run) {
        TextView v=label(title,16,true);
        v.setMinHeight(dp(49)); v.setFocusable(true); outline(v,1);
        ((LinearLayout.LayoutParams)v.getLayoutParams()).topMargin=dp(10);
        v.setOnClickListener(x->run.run());
        return v;
    }
    private void choices(String[] names,int selected,java.util.function.IntConsumer onClick) {
        LinearLayout row=new LinearLayout(this);
        body.addView(row,new LinearLayout.LayoutParams(-1,-2));
        for (int i=0;i<names.length;i++) {
            final int n=i;
            TextView v=new TextView(this);
            v.setText(names[i]); v.setGravity(Gravity.CENTER); v.setTextColor(Color.BLACK);
            v.setTextSize(16); v.setMinHeight(dp(54)); v.setFocusable(true);
            if (i==selected) {
                v.setTypeface(Typeface.DEFAULT_BOLD);
                v.setPaintFlags(v.getPaintFlags()|Paint.UNDERLINE_TEXT_FLAG);
                v.setSelected(true);
            }
            v.setOnClickListener(x->onClick.accept(n));
            row.addView(v,new LinearLayout.LayoutParams(0,-2,1));
        }
    }
    private void toast(String text) {
        main.post(()->{ if (!isDestroyed()) Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); });
    }
    private void show(int tab) {
        page=tab; version++; root.removeAllViews();
        ScrollView scroll=new ScrollView(this);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22),dp(14),dp(22),dp(24));
        scroll.addView(body);
        label("知微    /    MICROSENSE     ·     0.3",12,true);
        if (session!=null) { measurePage(); return; }
        label(new String[]{"今日概览","行为时间轴","休息与提醒","设备与隐私"}[page],28,true);
        if (tab==0) home();
        if (tab==1) timeline();
        if (tab==2) policy();
        if (tab==3) options();
        body=root;
        choices(TABS,page,this::show);
    }
    private int limit() { return prefs.getInt("limit",20); }
    private boolean alerts() { return prefs.getBoolean("alerts",true); }

    private void read(TextView target,Callable<String> task) {
        int v=version;
        IO.execute(()->{
            try {
                String text=task.call();
                main.post(()->{if (v==version && foreground) target.setText(text);});
            } catch (Exception e) {
                main.post(()->{if (v==version && foreground) target.setText("读取失败，请稍后再试。");});
            }
        });
    }
    private void stats(int span,boolean details) {
        long since=LocalDate.now().minusDays(span-1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        read(label("读取中…",16,false),()->db.report(since,details));
    }

    private void home() {
        label("采集已停止   /   仅记录下方实验区内的手势",14,false);
        action("开始手势实验   →",this::start);
        label(alerts()?"连续 "+limit()+" 次操作后提示休息，可在「改善」中调整。":"提醒已关闭，仅统计手势。",14,false);
        section("对照实验");
        label("每组独立计时，关闭提醒。请自行数满 20 次再确认，避免按识别结果补做。",14,false);
        for (Session.Mode mode:Session.Mode.values()) {
            if (mode!=Session.Mode.FREE) action(mode.title,()->start(mode));
        }
        section("今日实验");
        stats(1,false);
        section("屏幕可交互时长");
        system=label("读取中…",16,false);
        if (prefs.getBoolean("usage",false)) read(system,()->Usage.read(this));
        else system.setText("未开启 · 可在「我的」中选择授权");
        label("来自 Android 屏幕事件，含锁屏亮屏时间。无法推断注视时间或全局点击次数。",14,false);
        action("设备与权限",()->show(3));
    }
    private void timeline() {
        choices(new String[]{"今日","近 7 天","近 30 天"},days==1?0:days==7?1:2,
            i->{days=new int[]{1,7,30}[i];show(1);});
        stats(days,true);
        action("导出全部实验汇总",this::export);
        label("导出不含绝对时间、轨迹或应用名称。已导出的文件由你自行保管。",14,false);
    }
    private void policy() {
        label("连续手势提醒",20,true);
        label("间隔达到 8 秒即重新计数。只在实验区内提醒，所有参数均为测试设置。",15,false);
        action(alerts()?"关闭休息提醒":"开启休息提醒",()->{
            prefs.edit().putBoolean("alerts",!alerts()).apply(); show(2);
        });
        section("每轮连续操作阈值");
        choices(new String[]{"5 次","20 次","40 次"},limit()==5?0:limit()==20?1:2,
            i->{prefs.edit().putInt("limit",new int[]{5,20,40}[i]).apply();show(2);});
        section("如何响应");
        label("接受后进入 20 秒休息计时，期间停止计数。延后会静默 60 秒。忽略、误报和接受均从响应起冷却 30 秒。新一轮实验独立计时。",15,false);
        label("接受和计时结束仅表示响应状态，实际休息效果未知。",14,false);
        action("开始手势实验   →",this::start);
    }
    private void options() {
        label("Android "+Build.VERSION.RELEASE+"   /   手机本地存储\n手表未接入 · 无摄像头和联网权限",15,false);
        section("系统使用情况");
        boolean use=prefs.getBoolean("usage",false);
        label("系统授权"+(Usage.allowed(this)?"已开启":"未开启")+"。只在首页读取屏幕开关事件，汇总不写入数据库。",15,false);
        action(use?"停止读取屏幕事件":"允许读取屏幕事件",()->{
            prefs.edit().putBoolean("usage",!use).apply();
            show(3);
            if (!use && !Usage.allowed(this)) settings();
        });
        action("打开系统授权与撤销设置",this::settings);
        section("端侧模型自检");
        label("附件模型由合成波形训练。仅运行固定测试输入，不参与提醒，也不代表真实动作识别。",14,false);
        TextView result=label("尚未运行",15,false);
        action("运行离线推理",()->{
            result.setText("推理中…");
            read(result,()->{
                HabitNet net=new HabitNet(getAssets().open("habit.bin"));
                float[] sample=new float[900];
                for(int i=2;i<900;i+=6) sample[i]=1;
                net.predict(sample);
                long t=System.nanoTime();
                float[] p=net.predict(sample);
                double ms=(System.nanoTime()-t)/1e6;
                return String.format(Locale.CHINA,"合成测试 · 150 × 6\n耗时 %.2f 毫秒    门控概率 %.4f",ms,p[7]);
            });
        });
        section("数据管理");
        label("仅在实验区采集，离开应用自动结束本轮。清除会删除本机记录和偏好，系统授权与导出文件不受影响。",14,false);
        action("清除本地数据",()->new AlertDialog.Builder(this).setTitle("清除全部实验与偏好？")
            .setMessage("清除后无法恢复。").setNegativeButton("取消",null)
            .setPositiveButton("确认清除",(d,w)->IO.execute(()->{
                try {
                    db.clear(); prefs.edit().clear().commit();
                    main.post(()->{if(foreground && session==null) show(0);}); toast("已清除");
                } catch (RuntimeException e) { toast("清除失败"); }
            })).show());
    }
    private void settings() {
        try { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        catch (ActivityNotFoundException e) { toast("请在系统设置中搜索使用情况访问权限"); }
    }

    private void start() {
        start(Session.Mode.FREE);
    }
    private void start(Session.Mode mode) {
        if (session!=null) return;
        session=new Session(now(),System.currentTimeMillis(),limit(),alerts(),mode);
        if (mode==Session.Mode.IDLE60) root.setKeepScreenOn(true);
        show(0); main.post(clock);
    }
    private final Runnable clock=new Runnable() {
        @Override public void run() {
            if (session==null) return;
            boolean resting=session.restUntil>0;
            session.tick(now());
            if (session.completed) { stop(); show(1); return; }
            if (resting && session.restUntil==0) { save(); show(0); }
            refresh();
            main.postDelayed(this,250);
        }
    };
    private void save() {
        Session s=session;
        String snapshot=History.encode(s);
        IO.execute(()->{
            try { db.save(s.id,s.wall,snapshot); }
            catch (RuntimeException e) { toast("本轮保存失败，请检查存储空间"); }
        });
    }
    private void stop() {
        main.removeCallbacks(clock);
        root.setKeepScreenOn(false);
        if (session==null) return;
        session.stop(now()); save(); session=null;
    }

    private void measurePage() {
        Session s=session;
        label(s.pending!=null?"休息提醒":s.restUntil>0?"暂停操作":s.mode.title,26,true);
        totals=label("",18,true);
        status=label("",14,false);
        if (s.pending!=null) {
            label("已连续操作 "+s.streak+" 次，愿意放下手机休息片刻吗？",17,false);
            String id=s.pending.id;
            answer("开始休息 20 秒",id,"accept");
            answer("延后 60 秒",id,"snooze");
            answer("这次忽略",id,"ignore");
            answer("标记为误报",id,"false_positive");
        } else if (s.restUntil>0) {
            label("放下手机，放松双手。计时结束后实验区自动恢复。",18,false);
        } else {
            TextView pad=label(s.mode==Session.Mode.IDLE60?"请勿操作\n\n计时结束后自动保存":
                "在此点击或单指滑动\n\n仅统计框内手势",18,true);
            outline(pad,2); pad.setMinHeight(dp(230));
            Session.Gesture g=new Session.Gesture(ViewConfiguration.get(this).getScaledTouchSlop(),
                    ViewConfiguration.getLongPressTimeout());
            pad.setOnTouchListener((v,e)->{
                if (s!=session || s.closed || s.pending!=null) return false;
                int a=e.getActionMasked();
                if (a==MotionEvent.ACTION_DOWN) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    g.begin(e.getX(),e.getY(),e.getEventTime());
                }
                for(int i=0;i<e.getHistorySize();i++)
                    g.move(e.getHistoricalX(i),e.getHistoricalY(i),e.getPointerCount());
                g.move(e.getX(),e.getY(),e.getPointerCount());
                if (a==MotionEvent.ACTION_CANCEL || a==MotionEvent.ACTION_UP) {
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    Session.Kind kind=g.finish(e.getEventTime(),a==MotionEvent.ACTION_CANCEL);
                    if (kind!=null) {
                        boolean offer=s.observe(kind,now());
                        if (offer || s.total()%5==0) save();
                        if (offer) show(0); else refresh();
                    }
                }
                return true;
            });
        }
        if (s.mode==Session.Mode.TAP20 || s.mode==Session.Mode.SWIPE20)
            action("已手动完成 20 次",()->{s.completed=true;stop();show(1);});
        action(s.mode==Session.Mode.FREE?"结束并查看记录":"提前结束 · 标记未完成",()->{stop();show(1);});
        label("退出或切到后台会结束本轮。未回答的提醒保留为未知。",14,false);
        refresh();
    }
    private void answer(String title,String id,String response) {
        Session round=session;
        action(title,()->{
            if(session==round && round.respond(id,response,now())) {save();show(0);}
        });
    }
    private void refresh() {
        Session s=session;
        if (s.mode!=Session.Mode.FREE) {
            totals.setText(s.mode==Session.Mode.IDLE60 ? "剩余 "+(60-s.elapsed/1000)+" 秒" :
                "计时 "+s.elapsed/1000+" 秒");
            status.setText("本轮静默记录，结束后查看统计");
            return;
        }
        totals.setText("点击 "+s.counts[0]+"     滑动 "+s.counts[1]+"     "+s.elapsed/1000+" 秒");
        String line="多指 "+s.counts[3]+"    取消 "+s.counts[2]+"    长按 "+s.counts[4]+"\n";
        if (s.restUntil>0) line+="休息剩余 "+(s.remaining()+999)/1000+" 秒";
        else if (s.pending!=null) line+="等待响应 · 已暂停计数";
        else if (s.remaining()>0) line+="静默剩余 "+(s.remaining()+999)/1000+" 秒";
        else line+=s.alerts?"连续 "+s.streak+" / "+s.limit+" 次提示休息":"休息提醒已关闭";
        status.setText(line);
    }
    private void export() {
        Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"MicroSense.json");
        try { startActivityForResult(pick,9); }
        catch (ActivityNotFoundException e) { toast("系统未安装文件选择器"); }
    }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code==9 && result==RESULT_OK && data!=null && data.getData()!=null) {
            IO.execute(()->{
                try (OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")) {
                    if (out==null) throw new IOException();
                    db.export(out); toast("已导出汇总");
                } catch (Exception e) { toast("导出失败，请检查所选位置"); }
            });
        }
    }
}

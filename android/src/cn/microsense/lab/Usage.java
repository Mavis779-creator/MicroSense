package cn.microsense.lab;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.Process;
import java.time.LocalDate;
import java.time.ZoneId;

final class Usage {
    static boolean allowed(Context ctx) {
        AppOpsManager ops = ctx.getSystemService(AppOpsManager.class);
        return ops != null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), ctx.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    static String read(Context ctx) {
        if (!allowed(ctx)) return "不可用 · 未授权使用情况访问";
        ScreenIntervals state=query(ctx);
        if (state==null) return "不可用 · 缺少完整屏幕事件";
        return "累计 " + duration(state.total) + "   最长 " + duration(state.longest)
                + "\n当前 " + duration(state.current) + (state.partial ? " · 部分时段缺失" : "");
    }

    static ScreenIntervals query(Context ctx) {
        return query(ctx,null);
    }
    static ScreenIntervals query(Context ctx,Dashboard series) {
        try {
            if (!allowed(ctx)) return null;
            long end = series==null?System.currentTimeMillis():series.now;
            long day = series==null?LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli():series.from;
            UsageEvents events = ctx.getSystemService(UsageStatsManager.class)
                    .queryEvents(day-86400000L, end);
            if (events == null) return null;
            ScreenIntervals state = new ScreenIntervals(day);
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                int type = event.getEventType();
                if (type == UsageEvents.Event.SCREEN_INTERACTIVE) state.change(event.getTimeStamp(),true);
                if (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                    if(series!=null&&state.since>=0)series.range(state.since,event.getTimeStamp());
                    state.change(event.getTimeStamp(),false);
                }
                if (android.os.Build.VERSION.SDK_INT >= 29 &&
                        (type == UsageEvents.Event.DEVICE_SHUTDOWN || type == UsageEvents.Event.DEVICE_STARTUP)) {
                    state.since = -1;
                    if (event.getTimeStamp() >= day) state.partial = true;
                }
            }
            boolean on=ctx.getSystemService(PowerManager.class).isInteractive();
            if(series!=null&&state.since>=0&&on)series.range(state.since,end);
            state.finish(end,on);
            if(series!=null)series.partial=state.partial;
            return allowed(ctx) && state.intervals>0 ? state : null;
        } catch (RuntimeException e) { return null; }
    }

    static String duration(long ms) {
        return (ms/60000)+" 分 "+(ms/1000%60)+" 秒";
    }
}

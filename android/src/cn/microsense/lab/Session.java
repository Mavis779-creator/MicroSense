package cn.microsense.lab;

import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

/** One foreground observation interval. All policy times use elapsedRealtime. */
final class Session {
    static final long GAP = 8000, REST = 20000, SNOOZE = 60000, COOLDOWN = 30000;
    enum Kind { TAP, SWIPE, CANCEL, MULTI, HOLD }
    enum Mode {
        FREE("自由实验"), TAP20("点击 20 次"), SWIPE20("滑动 20 次"), IDLE60("静置 60 秒");
        final String title;
        Mode(String title) { this.title=title; }
    }
    final Mode mode;
    boolean completed,covered;
    static final class Event {
        final String id, type, value, ref;
        final long ms, latency;
        final int count;
        Event(int index, long ms, String type, String value, int count, String ref, long latency) {
            this.id = "e" + index;
            this.ms = ms;
            this.type = type;
            this.value = value;
            this.count = count;
            this.ref = ref;
            this.latency = latency;
        }
    }
    final String id = UUID.randomUUID().toString();
    final List<Event> events = new ArrayList<>();
    final int[] counts = new int[Kind.values().length];
    final long start, wall;
    final int limit;
    final boolean alerts;
    long elapsed, longest, restUntil, quietUntil, last = -1, first;
    int streak;
    boolean closed;
    Event pending;

    Session(long start, long wall, int limit, boolean alerts) {
        this(start, wall, limit, alerts, Mode.FREE);
    }
    Session(long start, long wall, int limit, boolean alerts, Mode mode) {
        this.mode = mode;
        this.start = start;
        this.wall = wall;
        this.limit = limit;
        this.alerts = alerts && mode == Mode.FREE;
    }

    private Event add(String type, String value, int count, String ref, long latency) {
        Event item = new Event(events.size()+1, elapsed, type, value, count, ref, latency);
        events.add(item);
        return item;
    }

    void tick(long now) {
        if (closed) return;
        elapsed = Math.max(elapsed, now - start);
        if (mode==Mode.IDLE60 && elapsed>=60000) {
            elapsed=60000;
            completed=true;
        }
        if (pending==null && last >= 0 && elapsed - last >= GAP) streak = 0;
        if (restUntil > 0 && elapsed >= restUntil) {
            restUntil = 0;
            add("timer", "elapsed", 0, null, 0);
        }
    }

    boolean observe(Kind kind, long now) {
        tick(now);
        if (closed || completed || pending != null || restUntil != 0) return false;
        counts[kind.ordinal()]++;
        if (kind != Kind.TAP && kind != Kind.SWIPE) return false;
        if (streak == 0) first = elapsed;
        last = elapsed;
        longest = Math.max(longest, elapsed - first);
        streak++;
        if (!alerts || elapsed < quietUntil || streak < limit || elapsed < 1) return false;
        Event reason = add("interaction_summary", "continuous_gesture", streak, null, Math.max(1,elapsed-first));
        pending = add("reminder", "offer_break", 0, reason.id, 0);
        return true;
    }

    boolean respond(String id, String response, long now) {
        tick(now);
        if (closed || pending == null || !pending.id.equals(id)) return false;
        if (!response.equals("accept") && !response.equals("snooze")
                && !response.equals("ignore") && !response.equals("false_positive")) return false;
        add("feedback", response, 0, id, elapsed-pending.ms);
        pending = null;
        streak = 0;
        quietUntil = elapsed + (response.equals("snooze") ? SNOOZE : COOLDOWN);
        if (response.equals("accept")) restUntil = elapsed + REST;
        return true;
    }

    void stop(long now) {
        if (closed) return;
        tick(now);
        if (restUntil > 0) add("timer", "interrupted", 0, null, 0);
        pending = null;
        restUntil = 0;
        closed = true;
    }

    int total() { return counts[0]+counts[1]; }
    long remaining() { return Math.max(0, (restUntil > 0 ? restUntil : quietUntil)-elapsed); }

    static final class Gesture {
        private final int slop, hold;
        private float x,y;
        private long down;
        private boolean active, multi, moved;
        Gesture(int slop, int hold) { this.slop = slop; this.hold = hold; }
        void begin(float x, float y, long t) {
            active = true;
            this.x = x; this.y = y; down = t;
            multi = moved = false;
        }
        void move(float x, float y, int fingers) {
            multi |= fingers > 1;
            moved |= (x-this.x)*(x-this.x)+(y-this.y)*(y-this.y) > slop*slop;
        }
        Kind finish(long t, boolean canceled) {
            if (!active) return null;
            active = false;
            if (canceled) return Kind.CANCEL;
            if (multi) return Kind.MULTI;
            if (moved) return Kind.SWIPE;
            return t-down >= hold ? Kind.HOLD : Kind.TAP;
        }
    }
}

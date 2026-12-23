package cn.microsense.lab;

/** Aggregate only observed interactive intervals. No app identifiers are retained. */
final class ScreenIntervals {
    final long midnight;
    long since = -1, total, longest, current;
    int intervals;
    boolean partial;
    ScreenIntervals(long midnight) { this.midnight = midnight; }

    void change(long time, boolean on) {
        if (on) {
            if (since < 0) since = Math.max(midnight, time);
        } else {
            if (since < 0 && time > midnight) partial = true;
            if (since >= 0 && time > since) {
                long duration = time - since;
                total += duration;
                longest = Math.max(longest,duration);
                intervals++;
            }
            since = -1;
        }
    }
    void finish(long now, boolean interactive) {
        if (since >= 0 && interactive) {
            current = Math.max(0, now - since);
            change(now,false);
        } else if (interactive || since >= 0) partial = true;
    }
}

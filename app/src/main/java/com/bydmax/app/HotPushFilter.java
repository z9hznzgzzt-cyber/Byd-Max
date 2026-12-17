package com.bydmax.app;

import java.util.HashMap;
import java.util.Map;

/** Coalescing e deadband pré-fila para os 3 pushes de alta taxa no Song Pro. */
final class HotPushFilter {
    static final long MIN_INTERVAL_NS = 100_000_000L; // 10 Hz (100 ms)
    static final int TIMESTAMP_FEATURE_ID = -1728052840;

    private static final class Entry {
        double value;
        long acceptedNs;
        Entry(double value, long acceptedNs) {
            this.value = value;
            this.acceptedNs = acceptedNs;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();

    static double deadband(String group, int id) {
        if ("bodywork".equals(group)) {
            if (id == 300941320) return 1.0;
            if (id == 300941336) return 4.0;
        } else if ("charging".equals(group) && id == 1145045016) {
            return 1.0;
        }
        return -1.0;
    }

    static double deadbandForKey(String key) {
        String base = EngineeringLabels.base(key);
        switch (base) {
            case "bodywork.push.300941320":
            case "bodywork.legacy.1001.300941320":
                return 1.0;
            case "bodywork.push.300941336":
            case "bodywork.legacy.1001.300941336":
                return 4.0;
            case "charging.push.1145045016":
            case "charging.legacy.1009.1145045016":
                return 1.0;
            default:
                return -1.0;
        }
    }

    synchronized boolean shouldEnqueue(String key, double value, long nowNs) {
        double step = deadbandForKey(key);
        if (step < 0 || !Double.isFinite(value)) return true;
        Entry prev = entries.get(key);
        if (prev == null) {
            entries.put(key, new Entry(value, nowNs));
            return true;
        }
        if (Math.abs(value - prev.value) < step) return false;
        if (nowNs >= prev.acceptedNs && nowNs - prev.acceptedNs < MIN_INTERVAL_NS) return false;
        prev.value = value;
        prev.acceptedNs = nowNs;
        return true;
    }

    boolean shouldEnqueue(String key, String raw, long nowNs) {
        double step = deadbandForKey(key);
        if (step < 0 || raw == null) return true;
        try {
            return shouldEnqueue(key, Double.parseDouble(raw), nowNs);
        } catch (NumberFormatException ignored) {
            return true;
        }
    }

    synchronized void clear() {
        entries.clear();
    }
}

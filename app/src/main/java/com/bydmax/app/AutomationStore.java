package com.bydmax.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.List;

/** Armazenamento SQLite v6 para safe_zones, automation_rules e automation_log. */
final class AutomationStore {
    static final int MIN_COOLDOWN_SEC = 60;
    private static final String PREFS = "bydmax_automation";
    private static final String KEY_MASTER = "master_enabled";

    static final class SafeZone {
        final long id;
        final String name;
        final double lat;
        final double lng;
        final double radiusM;
        final boolean enabled;
        final long createdAt;

        SafeZone(long id, String name, double lat, double lng, double radiusM, boolean enabled, long createdAt) {
            this.id = id;
            this.name = name;
            this.lat = lat;
            this.lng = lng;
            this.radiusM = radiusM;
            this.enabled = enabled;
            this.createdAt = createdAt;
        }
    }

    static final class AutomationRule {
        final long id;
        final String name;
        final String triggerType;
        final Long zoneId;
        final String actionType;
        final int actionValue;
        final boolean dryRun;
        final boolean enabled;
        final int cooldownSec;
        final long lastTriggeredAt;
        final String triggerJson, conditionsJson, conditionLogic, actionsJson;
        final boolean askBeforeRun, allowInValet;

        AutomationRule(long id, String name, String triggerType, Long zoneId, String actionType,
                       int actionValue, boolean dryRun, boolean enabled, int cooldownSec, long lastTriggeredAt) {
            this(id, name, triggerType, zoneId, actionType, actionValue, dryRun, enabled,
                    cooldownSec, lastTriggeredAt, null, "[]", "AND", null, false, false);
        }

        AutomationRule(long id, String name, String triggerType, Long zoneId, String actionType,
                       int actionValue, boolean dryRun, boolean enabled, int cooldownSec, long lastTriggeredAt,
                       String triggerJson, String conditionsJson, String logic, String actionsJson, boolean ask, boolean allowInValet) {
            this.allowInValet = allowInValet;
            this.triggerJson = triggerJson;
            this.conditionsJson = conditionsJson;
            this.conditionLogic = logic;
            this.actionsJson = actionsJson;
            this.askBeforeRun = ask;
            this.id = id;
            this.name = name;
            this.triggerType = triggerType;
            this.zoneId = zoneId;
            this.actionType = actionType;
            this.actionValue = actionValue;
            this.dryRun = dryRun;
            this.enabled = enabled;
            this.cooldownSec = Math.max(MIN_COOLDOWN_SEC, cooldownSec);
            this.lastTriggeredAt = lastTriggeredAt;
        }
    }

    static final class AutomationLogEntry {
        final long id;
        final long ts;
        final Long ruleId;
        final String triggerSummary;
        final String actionSummary;
        final String result;

        AutomationLogEntry(long id, long ts, Long ruleId, String triggerSummary, String actionSummary, String result) {
            this.id = id;
            this.ts = ts;
            this.ruleId = ruleId;
            this.triggerSummary = triggerSummary;
            this.actionSummary = actionSummary;
            this.result = result;
        }
    }

    final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();
    private final BydMaxDatabase database;
    private final SharedPreferences prefs;

    AutomationStore(Context context) {
        this(context, new BydMaxDatabase(context));
    }

    AutomationStore(Context context, BydMaxDatabase database) {
        this.database = database;
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    BydMaxDatabase database() {
        return database;
    }

    boolean isMasterEnabled() {
        return prefs.getBoolean(KEY_MASTER, false);
    }

    void setMasterEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_MASTER, enabled).apply();
    }

    long saveZone(SafeZone zone) {
        if (zone.name == null || zone.name.trim().isEmpty()) throw new IllegalArgumentException("Nome obrigatório");
        if (!Double.isFinite(zone.lat) || zone.lat < -90 || zone.lat > 90) throw new IllegalArgumentException("Latitude inválida");
        if (!Double.isFinite(zone.lng) || zone.lng < -180 || zone.lng > 180) throw new IllegalArgumentException("Longitude inválida");
        if (!Double.isFinite(zone.radiusM) || zone.radiusM <= 0) throw new IllegalArgumentException("Raio inválido");
        ContentValues cv = new ContentValues();
        cv.put("name", zone.name.trim());
        cv.put("lat", zone.lat);
        cv.put("lng", zone.lng);
        cv.put("radius_m", zone.radiusM);
        cv.put("enabled", zone.enabled ? 1 : 0);
        SQLiteDatabase db = database.getWritableDatabase();
        if (zone.id > 0) {
            db.update("safe_zones", cv, "id = ?", new String[]{Long.toString(zone.id)});
            return zone.id;
        }
        cv.put("created_at", zone.createdAt > 0 ? zone.createdAt : System.currentTimeMillis());
        return db.insertOrThrow("safe_zones", null, cv);
    }

    void deleteZone(long id) {
        database.getWritableDatabase().delete("safe_zones", "id = ?", new String[]{Long.toString(id)});
        revision.incrementAndGet();
    }

    List<SafeZone> listZones() {
        List<SafeZone> out = new ArrayList<>();
        try (Cursor c = database.getReadableDatabase().rawQuery(
                "SELECT id,name,lat,lng,radius_m,enabled,created_at FROM safe_zones ORDER BY id ASC", null)) {
            while (c.moveToNext()) {
                out.add(new SafeZone(c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3),
                        c.getDouble(4), c.getInt(5) != 0, c.getLong(6)));
            }
        }
        return out;
    }

    List<SafeZone> activeZones() {
        List<SafeZone> out = new ArrayList<>();
        for (SafeZone z : listZones()) if (z.enabled) out.add(z);
        return out;
    }

    long saveRule(AutomationRule rule) {
        if (rule.name == null || rule.name.trim().isEmpty()) throw new IllegalArgumentException("Nome obrigatório");
        ContentValues cv = new ContentValues();
        cv.put("name", rule.name.trim());
        cv.put("trigger_json", rule.triggerJson);
        cv.put("conditions_json", rule.conditionsJson);
        cv.put("condition_logic", rule.conditionLogic);
        cv.put("actions_json", rule.actionsJson);
        cv.put("allow_in_valet", rule.allowInValet ? 1 : 0);
        cv.put("ask_before_run", rule.askBeforeRun ? 1 : 0);
        cv.put("trigger_type", rule.triggerType);
        if (rule.zoneId == null) cv.putNull("zone_id"); else cv.put("zone_id", rule.zoneId);
        cv.put("action_type", rule.actionType);
        cv.put("action_value", rule.actionValue);
        cv.put("dry_run", rule.dryRun ? 1 : 0);
        cv.put("enabled", rule.enabled ? 1 : 0);
        cv.put("cooldown_sec", Math.max(MIN_COOLDOWN_SEC, rule.cooldownSec));
        cv.put("last_triggered_at", Math.max(0L, rule.lastTriggeredAt));
        SQLiteDatabase db = database.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor c = db.rawQuery("SELECT 1 FROM automation_rules WHERE LOWER(TRIM(name)) = "
                    + "LOWER(TRIM(?)) AND id <> ? LIMIT 1", new String[]{rule.name.trim(), Long.toString(rule.id)})) {
                if (c.moveToFirst()) throw new IllegalArgumentException("Já existe uma automação com esse nome.");
            }
            long id = rule.id;
            if (id > 0) {
                if (rule.triggerJson != null) cv.remove("last_triggered_at");
                if (db.update("automation_rules", cv, "id = ?", new String[]{Long.toString(id)}) != 1)
                    throw new IllegalArgumentException("Automação removida");
            } else {
                id = db.insertOrThrow("automation_rules", null, cv);
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
            revision.incrementAndGet();
        }
    }

    void setEnabled(long id, boolean enabled) {
        ContentValues cv = new ContentValues();
        cv.put("enabled", enabled ? 1 : 0);
        database.getWritableDatabase().update("automation_rules", cv, "id = ?", new String[]{Long.toString(id)});
        revision.incrementAndGet();
    }

    void updateRuleLastTriggered(long ruleId, long tsMs) {
        ContentValues cv = new ContentValues();
        cv.put("last_triggered_at", tsMs);
        database.getWritableDatabase().update("automation_rules", cv, "id = ?", new String[]{Long.toString(ruleId)});
        revision.incrementAndGet();
    }

    void deleteRule(long id) {
        database.getWritableDatabase().delete("automation_rules", "id = ?", new String[]{Long.toString(id)});
        revision.incrementAndGet();
    }

    int valetCount() {
        return (int) android.database.DatabaseUtils.queryNumEntries(database.getReadableDatabase(),
                "automation_rules", "enabled = 1 AND allow_in_valet = 1");
    }

    List<AutomationRule> listRules() {
        List<AutomationRule> out = new ArrayList<>();
        try (Cursor c = database.getReadableDatabase().rawQuery(
                "SELECT id,name,trigger_type,zone_id,action_type,action_value,dry_run,enabled,cooldown_sec,last_triggered_at,"
                        + "trigger_json,conditions_json,condition_logic,actions_json,ask_before_run,allow_in_valet "
                        + "FROM automation_rules ORDER BY id ASC", null)) {
            while (c.moveToNext()) {
                Long zoneId = c.isNull(3) ? null : c.getLong(3);
                out.add(new AutomationRule(c.getLong(0), c.getString(1), c.getString(2), zoneId,
                        c.getString(4), c.getInt(5), c.getInt(6) != 0, c.getInt(7) != 0,
                        c.getInt(8), c.getLong(9), c.getString(10), c.getString(11),
                        c.getString(12), c.getString(13), c.getInt(14) != 0, c.getInt(15) != 0));
            }
        }
        return out;
    }

    long appendLog(long ts, Long ruleId, String triggerSummary, String actionSummary, String result) {
        ContentValues cv = new ContentValues();
        cv.put("ts", ts);
        if (ruleId == null) cv.putNull("rule_id"); else cv.put("rule_id", ruleId);
        cv.put("trigger_summary", triggerSummary == null ? "" : triggerSummary);
        cv.put("action_summary", actionSummary == null ? "" : actionSummary);
        cv.put("result", result == null ? "" : result);
        SQLiteDatabase db = database.getWritableDatabase();
        try {
            return db.insertOrThrow("automation_log", null, cv);
        } catch (android.database.sqlite.SQLiteConstraintException deleted) {
            // A regra pode ter sido removida durante a confirmação ou entre efeitos.
            if (ruleId == null) throw deleted;
            cv.putNull("rule_id");
            return db.insertOrThrow("automation_log", null, cv);
        }
    }

    List<AutomationLogEntry> listLogs(int limit) {
        List<AutomationLogEntry> out = new ArrayList<>();
        int cap = Math.max(1, limit);
        try (Cursor c = database.getReadableDatabase().rawQuery(
                "SELECT id,ts,rule_id,trigger_summary,action_summary,result FROM automation_log "
                        + "ORDER BY ts DESC, id DESC LIMIT ?", new String[]{Integer.toString(cap)})) {
            while (c.moveToNext()) {
                Long ruleId = c.isNull(2) ? null : c.getLong(2);
                out.add(new AutomationLogEntry(c.getLong(0), c.getLong(1), ruleId,
                        c.getString(3), c.getString(4), c.getString(5)));
            }
        }
        return out;
    }

    void close() {
        database.close();
    }
}

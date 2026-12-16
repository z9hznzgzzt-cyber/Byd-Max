package com.bydmax.app;

import android.content.Context;
import android.os.SystemClock;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Motor de automação local 100% offline e subordinado ao SafetyGate. */
final class LocalAutomationEngine {
    enum TriggerType {
        ENTER_PARK("Entrada em P (0 km/h)", false),
        ENTER_SAFE_ZONE("Entrada em zona segura", true),
        EXIT_SAFE_ZONE("Saída de zona segura", true),
        SESSION_START_PARK("Início de sessão em P", false);

        final String label;
        final boolean usesZone;

        TriggerType(String label, boolean usesZone) {
            this.label = label;
            this.usesZone = usesZone;
        }

        static TriggerType parse(String name) {
            for (TriggerType t : values()) if (t.name().equals(name)) return t;
            return null;
        }
    }

    enum ActionType {
        WINDOWS_CLOSE_ALL("Fechar todos os vidros", 2, 2, true),
        WINDOWS_HALF_ALL("Meio vidro em todos", 4, 4, true),
        ROTATION("Girar tela (1=Horiz, 2=Vert)", 1, 2, true),
        REGEN("Regeneração (2=Padrão, 3=Alta)", 2, 3, true),
        SOC_TARGET("Meta de SOC (%)", 25, 70, true),
        ADB_BRIGHTNESS("Brilho via ADB local", 1, 255, false);

        final String label;
        final int min;
        final int max;
        final boolean requiresPark;

        ActionType(String label, int min, int max, boolean requiresPark) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.requiresPark = requiresPark;
        }

        static ActionType parse(String name) {
            for (ActionType a : values()) if (a.name().equals(name)) return a;
            return null;
        }

        String describe(int value) {
            switch (this) {
                case WINDOWS_CLOSE_ALL: return "Fechar todos os vidros (2)";
                case WINDOWS_HALF_ALL: return "Meio vidro em todos (4)";
                case ROTATION: return "Girar tela · " + (value == 1 ? "Horizontal (1)" : "Vertical (2)");
                case REGEN: return "Regeneração · " + (value == 2 ? "Padrão (2)" : "Alta (3)");
                case SOC_TARGET: return "Meta SOC " + value + "%";
                case ADB_BRIGHTNESS: return "Brilho ADB " + value;
                default: return label + " (" + value + ")";
            }
        }
    }

    interface ActionExecutor {
        String execute(ActionType action, int value) throws Exception;
    }

    static final class TelemetryState {
        final boolean demo;
        final Double gear;
        final Double speed;
        final long ageNs;

        TelemetryState(boolean demo, Double gear, Double speed, long ageNs) {
            this.demo = demo;
            this.gear = gear;
            this.speed = speed;
            this.ageNs = ageNs;
        }
    }

    private static volatile LocalAutomationEngine sharedInstance;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    static LocalAutomationEngine shared(Context context) {
        if (sharedInstance == null) {
            synchronized (LocalAutomationEngine.class) {
                if (sharedInstance == null) {
                    Context app = context.getApplicationContext();
                    sharedInstance = new LocalAutomationEngine(new AutomationStore(app), defaultExecutor(app));
                }
            }
        }
        return sharedInstance;
    }

    private final AutomationStore store;
    private final ActionExecutor executor;
    private final Map<Long, Boolean> insideZone = new HashMap<>();
    private Boolean wasParkedStopped;
    private boolean sessionStartEvaluated;
    private TelemetryState latestTelemetry = new TelemetryState(true, null, null, Long.MAX_VALUE);

    LocalAutomationEngine(AutomationStore store, ActionExecutor executor) {
        this.store = store;
        this.executor = executor;
    }

    AutomationStore store() {
        return store;
    }

    static double hysteresisMeters(double radiusM) {
        return Math.max(25.0, radiusM * 0.20);
    }

    /** Distância Haversine em metros (100% offline, sem GMS). */
    static double distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double earthRadiusM = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2.0) * Math.sin(dLng / 2.0);
        return 2.0 * earthRadiusM * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

    synchronized void resetSession() {
        wasParkedStopped = null;
        sessionStartEvaluated = false;
        insideZone.clear();
    }

    synchronized void onVehicleSnapshot(VehicleSnapshot snapshot, boolean demo) {
        if (snapshot == null || demo) {
            latestTelemetry = new TelemetryState(true, null, null, Long.MAX_VALUE);
            return;
        }
        long ageNs = Math.max(0L, (SystemClock.elapsedRealtime() - snapshot.capturedAt) * 1_000_000L);
        onTelemetry(new TelemetryState(false, snapshot.gear, snapshot.speed, ageNs), System.currentTimeMillis());
    }

    synchronized List<String> onTelemetry(TelemetryState state, long nowMs) {
        latestTelemetry = state == null ? new TelemetryState(true, null, null, Long.MAX_VALUE) : state;
        List<String> results = new ArrayList<>();
        if (latestTelemetry.demo) return results;

        boolean parkedStopped = SafetyGate.gear(latestTelemetry.gear) == SafetyGate.Gear.P
                && latestTelemetry.speed != null
                && Double.isFinite(latestTelemetry.speed)
                && latestTelemetry.speed == 0.0
                && latestTelemetry.ageNs >= 0
                && latestTelemetry.ageNs <= 1_000_000_000L;

        if (!sessionStartEvaluated && parkedStopped) {
            sessionStartEvaluated = true;
            results.addAll(evaluateTrigger(TriggerType.SESSION_START_PARK, null,
                    "Início de sessão em P (0 km/h)", latestTelemetry, nowMs));
        }
        if (Boolean.FALSE.equals(wasParkedStopped) && parkedStopped) {
            results.addAll(evaluateTrigger(TriggerType.ENTER_PARK, null,
                    "Entrada em P (0 km/h)", latestTelemetry, nowMs));
        }
        wasParkedStopped = parkedStopped;
        return results;
    }

    synchronized List<String> onGpsFix(double lat, double lng, TelemetryState telemetry, long nowMs) {
        if (telemetry != null) latestTelemetry = telemetry;
        List<String> results = new ArrayList<>();
        List<AutomationStore.SafeZone> zones = store.activeZones();
        for (AutomationStore.SafeZone zone : zones) {
            double dist = distanceMeters(lat, lng, zone.lat, zone.lng);
            Boolean prev = insideZone.get(zone.id);
            if (prev == null) {
                insideZone.put(zone.id, dist <= zone.radiusM);
                continue;
            }
            if (!prev && dist <= zone.radiusM) {
                insideZone.put(zone.id, true);
                String summary = String.format(Locale.ROOT, "Entrada em %s (%.0f m)", zone.name, dist);
                results.addAll(evaluateTrigger(TriggerType.ENTER_SAFE_ZONE, zone.id, summary, latestTelemetry, nowMs));
            } else if (prev && dist > zone.radiusM + hysteresisMeters(zone.radiusM)) {
                insideZone.put(zone.id, false);
                String summary = String.format(Locale.ROOT, "Saída de %s (%.0f m)", zone.name, dist);
                results.addAll(evaluateTrigger(TriggerType.EXIT_SAFE_ZONE, zone.id, summary, latestTelemetry, nowMs));
            }
        }
        return results;
    }

    synchronized List<String> evaluateTrigger(TriggerType trigger, Long zoneId, String triggerSummary,
                                              TelemetryState telemetry, long nowMs) {
        List<String> outcomes = new ArrayList<>();
        if (!store.isMasterEnabled()) return outcomes;
        TelemetryState state = telemetry == null ? latestTelemetry : telemetry;

        for (AutomationStore.AutomationRule rule : store.listRules()) {
            if (!rule.enabled) continue;
            if (!trigger.name().equals(rule.triggerType)) continue;
            if (trigger.usesZone && rule.zoneId != null && !rule.zoneId.equals(zoneId)) continue;

            long cooldownMs = Math.max(AutomationStore.MIN_COOLDOWN_SEC, rule.cooldownSec) * 1000L;
            if (rule.lastTriggeredAt > 0 && nowMs - rule.lastTriggeredAt < cooldownMs) continue;

            ActionType action = ActionType.parse(rule.actionType);
            if (action == null || rule.actionValue < action.min || rule.actionValue > action.max) {
                String res = "BLOQUEADO: ação ou valor inválido";
                store.appendLog(nowMs, rule.id, triggerSummary, rule.name, res);
                outcomes.add(res);
                continue;
            }
            String actionSummary = rule.name + " · " + action.describe(rule.actionValue);

            if (state.demo) {
                String res = "BLOQUEADO: " + SafetyGate.Decision.SIMULATION.message;
                store.appendLog(nowMs, rule.id, triggerSummary, actionSummary, res);
                outcomes.add(res);
                continue;
            }

            if (action.requiresPark) {
                SafetyGate.Decision decision = SafetyGate.bodywork(
                        state.demo, true, state.gear, state.speed, state.ageNs);
                if (decision != SafetyGate.Decision.ALLOWED) {
                    String res = "BLOQUEADO: " + decision.message;
                    store.appendLog(nowMs, rule.id, triggerSummary, actionSummary, res);
                    outcomes.add(res);
                    continue;
                }
            }

            store.updateRuleLastTriggered(rule.id, nowMs);
            if (rule.dryRun) {
                String res = "DRY-RUN (simulado)";
                store.appendLog(nowMs, rule.id, triggerSummary, actionSummary, res);
                outcomes.add(res);
                continue;
            }

            String outcome;
            try {
                outcome = "EXECUTADO: " + executor.execute(action, rule.actionValue);
            } catch (Exception | LinkageError err) {
                outcome = "ERRO: " + err.getClass().getSimpleName()
                        + (err.getMessage() == null ? "" : " · " + err.getMessage());
            }
            store.appendLog(nowMs, rule.id, triggerSummary, actionSummary, outcome);
            outcomes.add(outcome);
        }
        return outcomes;
    }

    void dispatchVehicleSnapshot(VehicleSnapshot snapshot, boolean demo) {
        WORKER.execute(() -> onVehicleSnapshot(snapshot, demo));
    }

    void dispatchGpsFix(double lat, double lng) {
        WORKER.execute(() -> onGpsFix(lat, lng, null, System.currentTimeMillis()));
    }

    private static ActionExecutor defaultExecutor(Context app) {
        return (action, value) -> {
            if (VehicleCommandController.shared.demo) {
                throw new BydCommandPort.Blocked(SafetyGate.Decision.SIMULATION.message);
            }
            if (action == ActionType.ADB_BRIGHTNESS) {
                try (LocalAdbClient adb = new LocalAdbClient("127.0.0.1", 5555, app.getNoBackupFilesDir())) {
                    adb.connect();
                    adb.run("settings put system screen_brightness " + value);
                    return "brilho=" + value;
                } catch (IOException e) {
                    throw new IOException("ADB local indisponível", e);
                }
            }
            long epoch = VehicleCommandController.shared.epoch();
            BydVehicleRepository repo = new BydVehicleRepository(app);
            VehicleCapabilities caps = VehicleCapabilities.detect(app, repo);
            caps.discover(repo);
            String setterName;
            switch (action) {
                case WINDOWS_CLOSE_ALL:
                case WINDOWS_HALF_ALL:
                    setterName = "setAllWindowState";
                    break;
                case ROTATION:
                    setterName = "setPadRotation";
                    break;
                case REGEN:
                    setterName = "setEnergyFeedback";
                    break;
                case SOC_TARGET:
                    setterName = "setSOCTarget";
                    break;
                default:
                    throw new BydCommandPort.Blocked("Ação não suportada");
            }
            BydCommandPort.BodyCommand target = null;
            for (BydCommandPort.BodyCommand cmd : caps.commands) {
                if (setterName.equals(cmd.setter.getName())) {
                    target = cmd;
                    break;
                }
            }
            if (target == null) throw new BydCommandPort.Blocked("Recurso indisponível nesta central");
            String result = VehicleCommandController.shared.bodywork(target, value, true, epoch, () -> true);
            EngineeringDigest.record("Automação " + target.label + " " + value + " " + result);
            return result;
        };
    }
}

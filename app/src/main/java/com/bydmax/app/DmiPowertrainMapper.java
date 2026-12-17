package com.bydmax.app;

import java.util.ArrayDeque;

/** Camada de domínio DM-i: suavização de potência HV (~1 s), detecção de acoplamento e debounce de modo (750 ms). */
final class DmiPowertrainMapper {
    static final long POWER_WINDOW_MS = 1000L;
    static final long MODE_DEBOUNCE_MS = 750L;
    static final double CLUTCH_MIN_SPEED_KMH = 55.0;
    static final double CLUTCH_MIN_RATIO = 22.5;
    static final double CLUTCH_MAX_RATIO = 25.0;

    enum Mode {
        EV(2, "EV"),
        REGEN_EV(5, "Regen EV"),
        HEV_SERIES(30, "HEV Série"),
        REGEN_HEV(15, "Regen HEV"),
        HEV_PARALLEL(8, "HEV Paralelo"),
        HEV_DIRECT_CHARGE(12, "HEV Direto + Carga"),
        TRANSITION(32, "Transição"),
        UNKNOWN(-1, "—");

        final int code;
        final String label;

        Mode(int code, String label) {
            this.code = code;
            this.label = label;
        }

        boolean clutchCoupled() {
            return this == HEV_PARALLEL || this == HEV_DIRECT_CHARGE;
        }

        static Mode fromCode(Integer code) {
            if (code == null) return UNKNOWN;
            switch (code) {
                case 2: return EV;
                case 5: return REGEN_EV;
                case 30: return HEV_SERIES;
                case 15: return REGEN_HEV;
                case 8: return HEV_PARALLEL;
                case 12: return HEV_DIRECT_CHARGE;
                case 32: return TRANSITION;
                default: return UNKNOWN;
            }
        }
    }

    static final class State {
        final Mode mode;
        final Mode rawMode;
        final Integer energyStateCode;
        final Double totalPowerKw;
        final Double batteryPowerKw;
        final Double iceWheelPowerKw;
        final Double engineRpm;
        final boolean evRpmMode;
        final boolean clutchCoupled;
        final boolean clutchCrossValidated;

        State(Mode mode, Mode rawMode, Integer energyStateCode, Double totalPowerKw,
              Double batteryPowerKw, Double iceWheelPowerKw, Double engineRpm,
              boolean evRpmMode, boolean clutchCoupled, boolean clutchCrossValidated) {
            this.mode = mode;
            this.rawMode = rawMode;
            this.energyStateCode = energyStateCode;
            this.totalPowerKw = totalPowerKw;
            this.batteryPowerKw = batteryPowerKw;
            this.iceWheelPowerKw = iceWheelPowerKw;
            this.engineRpm = engineRpm;
            this.evRpmMode = evRpmMode;
            this.clutchCoupled = clutchCoupled;
            this.clutchCrossValidated = clutchCrossValidated;
        }
    }

    private static final class Sample {
        final long timeMs;
        final double powerKw;
        Sample(long timeMs, double powerKw) {
            this.timeMs = timeMs;
            this.powerKw = powerKw;
        }
    }

    private final ArrayDeque<Sample> powerWindow = new ArrayDeque<>();
    private Mode displayedMode = Mode.UNKNOWN;
    private Mode pendingMode = null;
    private long pendingSinceMs = -1L;

    synchronized void reset() {
        powerWindow.clear();
        displayedMode = Mode.UNKNOWN;
        pendingMode = null;
        pendingSinceMs = -1L;
    }

    /** Alimenta amostra elétrica (tensão HV e corrente HV da bateria) preservando fidelidade pré-throttle. */
    synchronized Double recordBatterySample(Double hvVolt, Double hvCurrent, long nowMs) {
        if (hvVolt != null && hvCurrent != null && Double.isFinite(hvVolt) && Double.isFinite(hvCurrent)
                && hvVolt > 0 && Math.abs(hvCurrent) < 1000) {
            double rawKw = (hvVolt * hvCurrent) / 1000.0;
            powerWindow.addLast(new Sample(nowMs, rawKw));
        }
        return smoothedBatteryPowerKw(nowMs);
    }

    synchronized Double smoothedBatteryPowerKw(long nowMs) {
        while (!powerWindow.isEmpty() && nowMs - powerWindow.peekFirst().timeMs > POWER_WINDOW_MS) {
            powerWindow.removeFirst();
        }
        if (powerWindow.isEmpty()) return null;
        double sum = 0.0;
        for (Sample s : powerWindow) sum += s.powerKw;
        return sum / powerWindow.size();
    }

    static boolean isClutchCrossValidated(Double rpm, Double speedKmh) {
        if (rpm == null || speedKmh == null || !Double.isFinite(rpm) || !Double.isFinite(speedKmh)) return false;
        if (rpm <= 0.0 || speedKmh < CLUTCH_MIN_SPEED_KMH) return false;
        double ratio = rpm / speedKmh;
        return ratio >= CLUTCH_MIN_RATIO && ratio <= CLUTCH_MAX_RATIO;
    }

    synchronized Mode updateMode(Integer energyStateCode, long nowMs) {
        Mode raw = Mode.fromCode(energyStateCode);
        if (raw == Mode.UNKNOWN) {
            pendingMode = null;
            pendingSinceMs = -1L;
            if (energyStateCode == null) displayedMode = Mode.UNKNOWN;
            return displayedMode;
        }
        if (displayedMode == Mode.UNKNOWN) {
            displayedMode = raw;
            pendingMode = null;
            pendingSinceMs = -1L;
            return displayedMode;
        }
        if (raw == displayedMode) {
            pendingMode = null;
            pendingSinceMs = -1L;
            return displayedMode;
        }
        if (pendingMode != raw) {
            pendingMode = raw;
            pendingSinceMs = nowMs;
        } else if (nowMs - pendingSinceMs >= MODE_DEBOUNCE_MS) {
            displayedMode = raw;
            pendingMode = null;
            pendingSinceMs = -1L;
        }
        return displayedMode;
    }

    synchronized State evaluate(Integer energyStateCode, Double enginePowerKw, Double hvVolt,
                                Double hvCurrent, Double engineRpm, Double speedKmh,
                                boolean evRpmMode, long nowMs) {
        Mode rawMode = Mode.fromCode(energyStateCode);
        Mode stableMode = updateMode(energyStateCode, nowMs);
        Double batteryKw = (hvVolt != null && hvCurrent != null)
                ? recordBatterySample(hvVolt, hvCurrent, nowMs)
                : smoothedBatteryPowerKw(nowMs);
        Double normalizedRpm = engineRpm == null ? null : SongProSignalCatalog.normalizeEngineSpeed(engineRpm);
        boolean evFlag = evRpmMode || (engineRpm != null && engineRpm == 8191.0);
        boolean coupled = rawMode.clutchCoupled();
        boolean crossValidated = coupled && isClutchCrossValidated(normalizedRpm, speedKmh);
        Double iceWheelKw;
        if (coupled) {
            if (enginePowerKw != null && batteryKw != null) {
                iceWheelKw = Math.max(0.0, enginePowerKw - batteryKw);
            } else {
                iceWheelKw = null;
            }
        } else {
            iceWheelKw = (enginePowerKw != null || batteryKw != null || rawMode != Mode.UNKNOWN) ? 0.0 : null;
        }
        return new State(stableMode, rawMode, energyStateCode, enginePowerKw, batteryKw,
                iceWheelKw, normalizedRpm, evFlag, coupled, crossValidated);
    }
}

package com.bydmax.app;

import android.os.SystemClock;
import java.util.function.IntSupplier;

final class MockVehicleRepository implements VehicleRepository {
    private final IntSupplier speed;

    MockVehicleRepository(IntSupplier speed) {
        this.speed = speed;
    }

    @Override public VehicleSnapshot read() {
        return new VehicleSnapshot(SystemClock.elapsedRealtime(), (double) speed.getAsInt(),
                68.0, 54.0, 66.0, 350.0, 37351.0, 0.0, null, 1.0, null, null);
    }
}

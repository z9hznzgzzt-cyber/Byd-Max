package com.bydmax.carplay.ipc;

import android.os.Bundle;
import com.bydmax.carplay.ipc.ICarPlayBridgeCallbackV1;

interface ICarPlayBridgeV1 {
    int getProtocolVersion();
    Bundle getCapabilities();
    Bundle getCurrentSessionState();
    Bundle getConfig();
    boolean applyConfig(in Bundle config);
    void registerCallback(ICarPlayBridgeCallbackV1 callback);
    void unregisterCallback(ICarPlayBridgeCallbackV1 callback);
    boolean openMainDisplay();
    boolean openSettings();
    boolean connect(int transportMode);
    boolean disconnect();
    boolean prepareHandoverToStock();
    boolean setClusterTarget(in Bundle target);
    boolean releaseClusterTarget();
}

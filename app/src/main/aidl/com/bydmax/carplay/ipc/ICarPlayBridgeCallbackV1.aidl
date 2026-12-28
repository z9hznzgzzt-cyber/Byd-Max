package com.bydmax.carplay.ipc;

import android.os.Bundle;

oneway interface ICarPlayBridgeCallbackV1 {
    void onSessionStateChanged(in Bundle state);
    void onTurnMetadata(in Bundle turn);
    void onNowPlayingChanged(in Bundle media);
    void onHealthWarning(in Bundle warning);
}

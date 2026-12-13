package com.bydmax.app;

import android.service.notification.NotificationListenerService;

// O Android usa este componente para autorizar MediaSessionManager.
// Não consultar o conteúdo das notificações.
public final class MediaAccess extends NotificationListenerService {
    static volatile boolean connected;
    @Override public void onListenerConnected() { connected=true; DockOverlayService.mediaChanged(); }
    @Override public void onListenerDisconnected() { connected=false; DockOverlayService.mediaChanged(); }
}

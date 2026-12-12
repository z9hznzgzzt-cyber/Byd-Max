package com.bydmax.app;

import android.service.notification.NotificationListenerService;

// O Android usa este componente para autorizar MediaSessionManager.
// Não consultar o conteúdo das notificações.
public final class MediaAccess extends NotificationListenerService {
    @Override public void onListenerConnected() { DockOverlayService.mediaChanged(); }
    @Override public void onListenerDisconnected() { DockOverlayService.mediaChanged(); }
}

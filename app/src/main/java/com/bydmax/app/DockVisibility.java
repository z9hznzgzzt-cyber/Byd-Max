package com.bydmax.app;

import java.util.Locale;

// Estado confinado à thread principal. Um único proprietário por janela.
final class DockVisibility {
    private Object owner;
    private boolean hidden;

    boolean claim(Object candidate) {
        if (hidden || owner != null || candidate == null) return false;
        owner = candidate;
        return true;
    }

    void release() { owner = null; }
    boolean hidden() { return hidden; }
    boolean setPriority(boolean value) {
        if (value == hidden) return false;
        hidden = value;
        return true;
    }

    // Identificadores candidatos. Validar os nomes reais por versão da central.
    static boolean priority(String pkg, String screen) {
        String id = (pkg + "." + screen).toLowerCase(Locale.ROOT);
        return id.contains(".avm") || id.contains("reversecamera") || id.contains("rearview")
                || id.contains("backcar") || id.contains("panorama")
                || (id.contains("byd") && (id.contains("camera") || id.contains("reverse")));
    }
}

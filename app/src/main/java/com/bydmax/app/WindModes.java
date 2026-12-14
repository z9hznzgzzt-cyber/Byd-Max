package com.bydmax.app;

import com.bydmax.app.VehicleCapabilities.Operation;

/** A ordem da HAL difere da máscara interna rosto=1, pés=2, vidro=4. */
final class WindModes {
    private static final int[] MASKS = {0, 1, 3, 2, 6, 4, 5, 7};

    static int mask(int code) {
        if (code < 1 || code > 7) throw new IllegalArgumentException("Modo de ar desconhecido");
        return MASKS[code];
    }

    static int change(int current, Operation outlet, int value) {
        int bit;
        switch (outlet) {
            case FACE: bit = 1; break;
            case FEET: bit = 2; break;
            case GLASS: bit = 4; break;
            default: throw new IllegalArgumentException("Saída inválida");
        }
        if (value != 0 && value != 1) throw new IllegalArgumentException("Estado inválido");
        int next = value == 1 ? mask(current) | bit : mask(current) & ~bit;
        for (int code = 1; code < MASKS.length; code++) if (MASKS[code] == next) return code;
        throw new IllegalArgumentException("Selecione ao menos uma saída");
    }
}

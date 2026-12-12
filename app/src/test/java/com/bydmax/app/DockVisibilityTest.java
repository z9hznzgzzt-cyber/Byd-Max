package com.bydmax.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class DockVisibilityTest {
    @Test public void reconnectAndRotationNeverClaimTwoOwners() {
        DockVisibility state = new DockVisibility();
        Object app = new Object(), access = new Object();
        assertTrue(state.claim(app));
        assertFalse(state.claim(app));
        assertFalse(state.claim(access));
        state.release();
        assertTrue(state.claim(access));
        assertFalse(state.claim(app));
        state.release();
        assertTrue(state.claim(access));
        assertFalse(state.claim(access));
    }

    @Test public void prioritySuspendsAndRestoresOnce() {
        DockVisibility state = new DockVisibility();
        Object window = new Object();
        assertTrue(state.claim(window));
        assertTrue(state.setPriority(DockVisibility.priority("com.byd.avm","Main")));
        state.release();
        assertFalse(state.claim(window));
        assertFalse(state.setPriority(DockVisibility.priority("com.byd.car","ReverseCameraActivity")));
        assertFalse(state.claim(window));
        assertTrue(state.setPriority(DockVisibility.priority("com.waze","Main")));
        assertTrue(state.claim(window));
        assertFalse(state.claim(window));
    }
}

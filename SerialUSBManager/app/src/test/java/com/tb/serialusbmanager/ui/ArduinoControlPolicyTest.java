package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArduinoControlPolicyTest {

    @Test
    public void notInstalledShowsInstallOnly() {
        assertTrue(ArduinoControlPolicy.showInstall(true, true, false, false, false));
        assertFalse(ArduinoControlPolicy.showInfo(true, true, false));
        assertFalse(
                ArduinoControlPolicy.showUpdateOrRepair(true, true, false, false, false));
    }

    @Test
    public void healthyInstallShowsInfoAndRepairNotInstall() {
        assertFalse(ArduinoControlPolicy.showInstall(true, true, true, true, false));
        assertTrue(ArduinoControlPolicy.showInfo(true, true, true));
        assertTrue(ArduinoControlPolicy.showUpdateOrRepair(true, true, true, false, true));
    }

    @Test
    public void partialWithCliShowsRepairNotInstall() {
        assertFalse(ArduinoControlPolicy.showInstall(true, true, false, true, true));
        assertTrue(ArduinoControlPolicy.showInfo(true, true, true));
        assertTrue(ArduinoControlPolicy.showUpdateOrRepair(true, true, true, true, false));
    }
}
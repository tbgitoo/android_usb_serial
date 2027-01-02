package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArduinoControlPolicyTest {

    @Test
    public void notInstalledShowsInstallOnly() {
        assertTrue(
                ArduinoControlPolicy.showInstall(true, true, false, false, false, false));
        assertFalse(
                ArduinoControlPolicy.showInfo(true, true, false, false, false, false));
        assertFalse(
                ArduinoControlPolicy.showUpdateOrRepair(
                        true, true, false, false, false, false, false));
    }

    @Test
    public void healthyInstallShowsInfoAndRepairNotInstall() {
        assertFalse(
                ArduinoControlPolicy.showInstall(true, true, true, true, false, false));
        assertTrue(
                ArduinoControlPolicy.showInfo(true, true, true, false, false, true));
        assertTrue(
                ArduinoControlPolicy.showUpdateOrRepair(
                        true, true, true, false, true, false, false));
        assertTrue(
                ArduinoControlPolicy.showTryArduinoCli(
                        true, true, true, false, false, false));
    }

    @Test
    public void partialWithCliShowsRepairNotInstall() {
        assertFalse(
                ArduinoControlPolicy.showInstall(true, true, false, true, true, false));
        assertTrue(
                ArduinoControlPolicy.showInfo(true, true, true, true, false, true));
        assertTrue(
                ArduinoControlPolicy.showUpdateOrRepair(
                        true, true, true, true, false, false, false));
        assertFalse(
                ArduinoControlPolicy.showTryArduinoCli(
                        true, true, false, true, false, false));
    }

    @Test
    public void failedInstallShowsInfoAndRepair() {
        assertTrue(
                ArduinoControlPolicy.showInfo(true, false, false, false, true, false));
        assertTrue(
                ArduinoControlPolicy.showUpdateOrRepair(
                        true, false, false, false, false, true, false));
        assertFalse(
                ArduinoControlPolicy.showTryArduinoCli(
                        true, false, false, false, true, false));
    }

    @Test
    public void failedInstallShowsRepairEvenBeforeProbe() {
        assertFalse(
                ArduinoControlPolicy.showInstall(true, false, false, false, false, true));
        assertTrue(
                ArduinoControlPolicy.showUpdateOrRepair(
                        true, false, false, false, false, true, false));
    }

    @Test
    public void repairHiddenWhileLongOpInFlight() {
        assertFalse(
                ArduinoControlPolicy.showUpdateOrRepair(
                        true, true, true, true, false, true, true));
        assertFalse(
                ArduinoControlPolicy.showTryArduinoCli(
                        true, true, true, false, false, true));
    }

    @Test
    public void tryHiddenWhenProbeNotAnsweredOrUnhealthy() {
        assertFalse(
                ArduinoControlPolicy.showTryArduinoCli(
                        true, false, true, false, false, false));
        assertFalse(
                ArduinoControlPolicy.showTryArduinoCli(
                        true, true, false, false, false, false));
        assertFalse(
                ArduinoControlPolicy.showTryArduinoCli(
                        false, true, true, false, false, false));
    }
}
package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RuntimeControlPolicyTest {

    @Test
    public void validInstallStoppedManagerOffersStartNotRepair() {
        RuntimeControlPolicy.InstallUiState install =
                RuntimeControlPolicy.installState(true, true, true, true);
        assertEquals(RuntimeControlPolicy.PrimaryAction.START_MANAGER,
                RuntimeControlPolicy.primaryAction(install, false));
        assertFalse(RuntimeControlPolicy.showRepair(install));
        assertTrue(RuntimeControlPolicy.showStartManager(install, false));
    }

    @Test
    public void missingInstallOffersInstall() {
        RuntimeControlPolicy.InstallUiState install =
                RuntimeControlPolicy.installState(true, true, false, false);
        assertEquals(RuntimeControlPolicy.PrimaryAction.INSTALL,
                RuntimeControlPolicy.primaryAction(install, false));
        assertTrue(RuntimeControlPolicy.showInstall(install));
    }

    @Test
    public void validInstallPinDriftShowsUpdateOrRepair() {
        RuntimeControlPolicy.InstallUiState install =
                RuntimeControlPolicy.installState(true, true, true, true);
        assertTrue(
                RuntimeControlPolicy.updateAvailable(
                        "116981bc92ed23d1d4d11367e2f3934dae4744a2",
                        "ca0cb7446af7047a38670de4371b0d2c85c379f6",
                        true));
        assertTrue(
                RuntimeControlPolicy.showUpdateOrRepair(
                        install,
                        RuntimeControlPolicy.updateAvailable(
                                "116981bc92ed23d1d4d11367e2f3934dae4744a2",
                                "ca0cb7446af7047a38670de4371b0d2c85c379f6",
                                true)));
    }

    @Test
    public void transportUnavailableIsDistinctFromInvalid() {
        RuntimeControlPolicy.InstallUiState transport =
                RuntimeControlPolicy.installState(false, false, false, false);
        assertEquals(RuntimeControlPolicy.InstallUiState.TRANSPORT_UNAVAILABLE, transport);
        assertEquals(RuntimeControlPolicy.PrimaryAction.NONE,
                RuntimeControlPolicy.primaryAction(transport, false));
    }
}
package com.tb.serialusbmanager.ui;

/** I4: which runtime controls are appropriate (no native redesign). */
public final class RuntimeControlPolicy {

    public enum InstallUiState {
        UNKNOWN,
        VALID,
        MISSING,
        INVALID,
        TRANSPORT_UNAVAILABLE
    }

    public enum PrimaryAction {
        NONE,
        INSTALL,
        REPAIR,
        START_MANAGER
    }

    private RuntimeControlPolicy() {
    }

    public static InstallUiState installState(
            boolean transportOk,
            boolean probeAnswered,
            boolean installationValid,
            boolean installationManifestPresent) {
        if (!transportOk) {
            return InstallUiState.TRANSPORT_UNAVAILABLE;
        }
        if (!probeAnswered) {
            return InstallUiState.UNKNOWN;
        }
        if (installationValid) {
            return InstallUiState.VALID;
        }
        if (!installationManifestPresent) {
            return InstallUiState.MISSING;
        }
        return InstallUiState.INVALID;
    }

    public static PrimaryAction primaryAction(InstallUiState install, boolean managerPingOk) {
        if (install == InstallUiState.TRANSPORT_UNAVAILABLE || install == InstallUiState.UNKNOWN) {
            return PrimaryAction.NONE;
        }
        if (install == InstallUiState.MISSING) {
            return PrimaryAction.INSTALL;
        }
        if (install == InstallUiState.INVALID) {
            return PrimaryAction.REPAIR;
        }
        // VALID installation
        if (!managerPingOk) {
            return PrimaryAction.START_MANAGER;
        }
        return PrimaryAction.NONE;
    }

    public static boolean updateAvailable(
            String apkPinCommit, String deployedGitHead, boolean installationValid) {
        if (!installationValid) {
            return false;
        }
        return ApkRuntimeSourcePin.driftFromDeployed(apkPinCommit, deployedGitHead);
    }

    /** Invalid install, or valid checkout behind the APK-packaged pin (runs {@code repair} / rebuild). */
    public static boolean showUpdateOrRepair(InstallUiState install, boolean updateAvailable) {
        return install == InstallUiState.INVALID
                || (install == InstallUiState.VALID && updateAvailable);
    }

    public static boolean showRepair(InstallUiState install) {
        return showUpdateOrRepair(install, false);
    }

    public static boolean showInstall(InstallUiState install) {
        return install == InstallUiState.MISSING;
    }

    public static boolean showStartManager(InstallUiState install, boolean managerPingOk) {
        return install == InstallUiState.VALID && !managerPingOk;
    }

    public static boolean showStopManager(
            InstallUiState install, boolean managerOperational, boolean managerStopInProgress) {
        return install == InstallUiState.VALID && managerOperational && !managerStopInProgress;
    }

    public static boolean longOpInFlight(String opState) {
        return "pending".equals(opState)
                || "running".equals(opState)
                || "interrupted_or_unknown".equals(opState);
    }
}
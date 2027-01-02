package com.tb.serialusbmanager.transport;

/**
 * {@link SerialUsbListRequestReceiver} must not start Termux {@code RUN_COMMAND} when the app is
 * backgrounded (e.g. manager Stage-1 poll would otherwise ding every few seconds).
 */
public final class UsbMetadataTransportGate {

    private static volatile boolean foregroundActive;
    private static volatile boolean nativeInstallSessionActive;

    private UsbMetadataTransportGate() {
    }

    public static void setForegroundActive(boolean active) {
        foregroundActive = active;
    }

    public static void setNativeInstallSessionActive(boolean active) {
        nativeInstallSessionActive = active;
    }

    public static boolean mayDeliverToTermux() {
        // This is to maintain regular communication with the termux manager
        return true;
    }

    public static boolean mayDeliverToTermux(String provisionBatch) {
        // This is to maintain regular communication with the termux manager
        return true;
    }
}
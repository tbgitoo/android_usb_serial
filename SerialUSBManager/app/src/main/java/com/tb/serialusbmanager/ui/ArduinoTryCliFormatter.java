package com.tb.serialusbmanager.ui;

import android.content.Context;

import com.tb.serialusbmanager.R;

import java.util.Collections;
import java.util.Set;

/** I6: Try arduino-cli dialog body and USB/serial context (manager status only). */
public final class ArduinoTryCliFormatter {

    public static final String CMD_VERSION = "~/.local/bin/arduino-cli version";

    public static final String CMD_BOARD_LIST =
            "~/.local/bin/arduino-cli \\\n"
                    + "  --config-file ~/.config/arduino-cli/arduino-cli.yaml \\\n"
                    + "  board list";

    public static final String CMD_HELP = "~/.local/bin/arduino-cli help";

    public enum SerialUsbContext {
        EXPORTABLE_PTY_ACTIVE,
        USB_ATTACHED_NOT_SERIAL,
        NO_USB_DEVICE,
        MANAGER_UNREACHABLE
    }

    private ArduinoTryCliFormatter() {}

    public static SerialUsbContext classify(
            boolean managerReachable,
            ManagerStatusIndex manager,
            Set<String> enumeratedUsbPaths,
            long nowMs) {
        if (!managerReachable) {
            return SerialUsbContext.MANAGER_UNREACHABLE;
        }
        Set<String> paths =
                enumeratedUsbPaths != null ? enumeratedUsbPaths : Collections.emptySet();
        if (paths.isEmpty()) {
            return SerialUsbContext.NO_USB_DEVICE;
        }
        for (String usbPath : paths) {
            ManagerStatusIndex.DeviceRow row =
                    manager != null ? manager.rowForPath(usbPath) : null;
            if (ConnectSerialPolicy.isExportablePtyConnected(managerReachable, row, nowMs)) {
                return SerialUsbContext.EXPORTABLE_PTY_ACTIVE;
            }
        }
        return SerialUsbContext.USB_ATTACHED_NOT_SERIAL;
    }

    public static String contextMessage(Context context, SerialUsbContext situation) {
        switch (situation) {
            case EXPORTABLE_PTY_ACTIVE:
                return context.getString(R.string.arduino_try_cli_context_exportable_pty);
            case USB_ATTACHED_NOT_SERIAL:
                return context.getString(R.string.arduino_try_cli_context_attached_not_serial);
            case NO_USB_DEVICE:
                return context.getString(R.string.arduino_try_cli_context_no_usb);
            case MANAGER_UNREACHABLE:
            default:
                return context.getString(R.string.arduino_try_cli_context_manager_unreachable);
        }
    }

    /** Three runnable commands for Termux; blank-line separated; no prose. */
    public static String clipboardCommands() {
        return CMD_VERSION + "\n\n" + CMD_BOARD_LIST + "\n\n" + CMD_HELP;
    }

    public static boolean clipboardContainsThreeCommands(String text) {
        if (text == null) {
            return false;
        }
        return text.contains(CMD_VERSION)
                && text.contains(CMD_BOARD_LIST)
                && text.contains(CMD_HELP)
                && text.indexOf(CMD_VERSION) < text.indexOf(CMD_BOARD_LIST)
                && text.indexOf(CMD_BOARD_LIST) < text.indexOf(CMD_HELP);
    }
}
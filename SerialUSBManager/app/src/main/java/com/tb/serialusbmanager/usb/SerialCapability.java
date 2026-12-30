package com.tb.serialusbmanager.usb;

/** Stage 1 serial capability from descriptor metadata only (no USB open). */
public enum SerialCapability {
    /** CDC-ACM communication + data interfaces present (interface-level rules). */
    CDC_ACM_CANDIDATE,
    /** No matching CDC-ACM interface pattern (includes vendor UART adapters out of scope). */
    NOT_SERIAL_CAPABLE
}
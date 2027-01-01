package com.tb.serialusbmanager.runtime;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RuntimeTransportTest {

    @Test
    public void arduinoOpsAllowed() {
        assertTrue(RuntimeTransport.isAllowedOp("arduino_probe"));
        assertTrue(RuntimeTransport.isAllowedOp("arduino_verify"));
        assertTrue(RuntimeTransport.isAllowedOp("arduino_install"));
        assertTrue(RuntimeTransport.isAllowedOp("arduino_repair"));
        assertTrue(RuntimeTransport.isAllowedOp("arduino_operation_record"));
    }

    @Test
    public void rejectsArbitraryShell() {
        assertFalse(RuntimeTransport.isAllowedOp("bash"));
        assertFalse(RuntimeTransport.isAllowedOp("arduino_install;rm"));
    }
}
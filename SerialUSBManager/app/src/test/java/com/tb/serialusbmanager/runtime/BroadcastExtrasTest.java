package com.tb.serialusbmanager.runtime;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BroadcastExtrasTest {

    @Test
    public void parsesStringTrueFalse() {
        assertTrue(BroadcastExtras.parseOkValue("true", false));
        assertTrue(BroadcastExtras.parseOkValue("TRUE", false));
        assertFalse(BroadcastExtras.parseOkValue("false", true));
    }

    @Test
    public void parsesBoolean() {
        assertTrue(BroadcastExtras.parseOkValue(Boolean.TRUE, false));
        assertFalse(BroadcastExtras.parseOkValue(Boolean.FALSE, true));
    }
}
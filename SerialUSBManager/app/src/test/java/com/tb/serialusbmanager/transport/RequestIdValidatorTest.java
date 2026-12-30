package com.tb.serialusbmanager.transport;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RequestIdValidatorTest {

    @Test
    public void acceptsUuidV4() {
        String id = "550e8400-e29b-41d4-a716-446655440000";
        assertTrue(RequestIdValidator.isValidRequestId(id));
        assertEquals("550e8400-e29b-41d4-a716-446655440000.json",
                RequestIdValidator.responseFileName(id));
    }

    @Test
    public void rejectsTraversalAndInvalid() {
        assertFalse(RequestIdValidator.isValidRequestId(null));
        assertFalse(RequestIdValidator.isValidRequestId("probe001"));
        assertFalse(RequestIdValidator.isValidRequestId("../../../etc/passwd"));
        assertFalse(RequestIdValidator.isValidRequestId(
                "550e8400-e29b-51d4-a716-446655440000")); // wrong version nibble
    }
}
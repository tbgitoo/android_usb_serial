package com.tb.serialusbmanager.p1;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class P1TermuxResponseHandlerTest {

    private static final String REQ = "550e8400-e29b-41d4-a716-446655440000";

    @Test
    public void acceptsValidOpPayload() {
        String json = "{\"operation_id\":\"o\",\"request_id\":\"" + REQ
                + "\",\"state\":\"succeeded\"}";
        assertTrue(P1TermuxResponseHandler.isValidOpPayload(json));
    }

    @Test
    public void rejectsMissingState() {
        assertFalse(P1TermuxResponseHandler.isValidOpPayload(
                "{\"operation_id\":\"o\",\"request_id\":\"" + REQ + "\"}"));
    }

    @Test
    public void rejectsOversizePayload() {
        StringBuilder sb = new StringBuilder("{\"operation_id\":\"o\",\"request_id\":\"x\",\"state\":\"s\"");
        while (sb.length() < P1Constants.MAX_BROADCAST_EXTRA_CHARS) {
            sb.append(' ');
        }
        sb.append('}');
        assertFalse(P1TermuxResponseHandler.isValidOpPayload(sb.toString()));
    }
}
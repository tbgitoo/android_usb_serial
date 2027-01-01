package com.tb.serialusbmanager.runtime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

public class RuntimeTermuxResponseEnvelopeTest {

    private static final String REQ = "550e8400-e29b-41d4-a716-446655440000";

    @Test
    public void parsesManagerStatusSuccess() throws JSONException {
        JSONObject inner = new JSONObject();
        inner.put("manager_reachable", true);
        String resultJson = new JSONObject().put("ping", new JSONObject()).toString();
        RuntimeTermuxResponseEnvelope.Parsed p = RuntimeTermuxResponseEnvelope.parse(
                RuntimeConstants.PROTOCOL_VERSION,
                REQ,
                RuntimeConstants.KIND_MANAGER_STATUS,
                true,
                resultJson,
                null,
                null);
        assertTrue(p.ok);
        assertEquals(RuntimeConstants.KIND_MANAGER_STATUS, p.kind);
    }

    @Test(expected = JSONException.class)
    public void rejectsWrongProtocol() throws JSONException {
        RuntimeTermuxResponseEnvelope.parse(
                "99",
                REQ,
                RuntimeConstants.KIND_RUNTIME_RESULT,
                true,
                "{}",
                null,
                null);
    }

    @Test(expected = JSONException.class)
    public void rejectsBadRequestId() throws JSONException {
        RuntimeTermuxResponseEnvelope.parse(
                RuntimeConstants.PROTOCOL_VERSION,
                "not-uuid",
                RuntimeConstants.KIND_RUNTIME_RESULT,
                true,
                "{}",
                null,
                null);
    }

    @Test
    public void knownKinds() {
        assertTrue(RuntimeTermuxResponseEnvelope.isKnownKind(RuntimeConstants.KIND_MANAGER_STATUS));
        assertTrue(RuntimeTermuxResponseEnvelope.isKnownKind(RuntimeConstants.KIND_CONNECT_SERIAL));
        assertTrue(RuntimeTermuxResponseEnvelope.isKnownKind(RuntimeConstants.KIND_DISCONNECT_SERIAL));
        assertFalse(RuntimeTermuxResponseEnvelope.isKnownKind("bootstrap_result"));
    }
}
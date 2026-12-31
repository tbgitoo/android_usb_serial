package com.tb.serialusbmanager.bootstrap;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class I1TermuxResponseHandlerTest {

    @Test
    public void acceptsKnownBootstrapVersion() {
        assertTrue(I1TermuxResponseHandler.isAcceptedBootstrapVersion(
                I1AssetIntegrity.BOOTSTRAP_VERSION));
    }

    @Test
    public void rejectsUnknownBootstrapVersion() {
        assertFalse(I1TermuxResponseHandler.isAcceptedBootstrapVersion("p1-0.1.0"));
    }
}
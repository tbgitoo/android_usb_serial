package com.tb.serialusbmanager.runtime;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Documents prerequisite order (device checks need instrumented tests). */
public class TermuxRuntimePrerequisitesTest {

    @Test
    public void blockReasonOrderDocumentsChain() {
        assertEquals("org.fdroid.fdroid", TermuxRuntimePrerequisites.FDROID_PACKAGE);
        assertEquals("com.termux", TermuxRuntimePrerequisites.TERMUX_PACKAGE);
        assertEquals(
                TermuxRuntimePrerequisites.BlockReason.FDROID_NOT_INSTALLED,
                TermuxRuntimePrerequisites.BlockReason.values()[0]);
    }
}
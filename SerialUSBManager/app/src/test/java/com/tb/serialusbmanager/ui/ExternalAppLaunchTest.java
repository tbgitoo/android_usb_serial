package com.tb.serialusbmanager.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ExternalAppLaunchTest {

    @Test
    public void termuxPackageConstant() {
        assertEquals("com.termux", ExternalAppLaunch.TERMUX_PACKAGE);
    }
}
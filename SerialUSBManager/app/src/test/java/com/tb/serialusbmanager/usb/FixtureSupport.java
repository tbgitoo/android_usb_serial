package com.tb.serialusbmanager.usb;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

final class FixtureSupport {

    private FixtureSupport() {
    }

    static String readFixture(String resourceName) throws IOException {
        InputStream in = FixtureSupport.class.getClassLoader().getResourceAsStream(resourceName);
        if (in == null) {
            throw new IOException("missing fixture: " + resourceName);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n"));
        }
    }
}
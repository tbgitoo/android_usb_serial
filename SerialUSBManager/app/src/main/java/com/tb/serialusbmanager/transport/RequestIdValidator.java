package com.tb.serialusbmanager.transport;

import java.util.Locale;
import java.util.regex.Pattern;

/** Validates UUID v4 {@code request_id} values before use in IPC or filenames. */
public final class RequestIdValidator {

    private static final Pattern UUID_V4 = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$");

    private RequestIdValidator() {
    }

    public static boolean isValidRequestId(String requestId) {
        return requestId != null && UUID_V4.matcher(requestId).matches();
    }

    /** Safe filename stem: lower-case UUID only. */
    public static String responseFileName(String requestId) {
        if (!isValidRequestId(requestId)) {
            throw new IllegalArgumentException("invalid request_id");
        }
        return requestId.toLowerCase(Locale.US) + ".json";
    }
}
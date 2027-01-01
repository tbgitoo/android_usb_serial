package com.tb.serialusbmanager.runtime;

import android.content.Intent;
import android.os.Bundle;

import java.util.Locale;

/** Termux RUN_COMMAND broadcasts often pass flags via {@code --es ok true}; avoid {@link Intent#getBooleanExtra}. */
public final class BroadcastExtras {

    private BroadcastExtras() {
    }

    public static boolean getOk(Intent intent, String key, boolean defaultValue) {
        if (intent == null) {
            return defaultValue;
        }
        Bundle extras = intent.getExtras();
        if (extras == null || !extras.containsKey(key)) {
            return defaultValue;
        }
        return parseOkValue(extras.get(key), defaultValue);
    }

    static boolean parseOkValue(Object raw, boolean defaultValue) {
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof String) {
            String s = ((String) raw).trim().toLowerCase(Locale.US);
            if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) {
                return true;
            }
            if ("false".equals(s) || "0".equals(s) || "no".equals(s)) {
                return false;
            }
        }
        return defaultValue;
    }
}
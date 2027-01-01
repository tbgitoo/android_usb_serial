package com.tb.serialusbmanager.runtime;

/** Delivers Termux response snapshots to the foreground activity (I4). */
public final class RuntimeUiNotifier {

    public interface Listener {
        void onRuntimeStateChanged(RuntimeLastState.Snapshot snapshot);
    }

    private static volatile Listener listener;

    private RuntimeUiNotifier() {
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    static void dispatchSnapshot() {
        Listener l = listener;
        if (l != null) {
            l.onRuntimeStateChanged(RuntimeLastState.get());
        }
    }
}
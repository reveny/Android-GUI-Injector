package io.github.reveny.injector.core;

import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class LogManager {
    public static final String TAG = "RevenyInjector";
    public static List<String> logs = new CopyOnWriteArrayList<>();

    public interface Listener {
        void onLogsChanged(List<String> currentLogs);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    public static void addListener(Listener listener) {
        listeners.add(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private static void notifyListeners() {
        List<String> snapshot = new ArrayList<>(logs);
        for (Listener listener : listeners) {
            listener.onLogsChanged(snapshot);
        }
    }

    public static void AddLog(String log) {
        Log.i(TAG, log);
        logs.add(log);
        notifyListeners();
    }

    public static void AddLogs(String[] newLogs) {
        if (newLogs == null || newLogs.length == 0) {
            return;
        }
        logs.addAll(Arrays.asList(newLogs));
        notifyListeners();
    }

    public static void ClearLogs() {
        logs.clear();
        notifyListeners();
    }

    public static List<String> GetLogs() {
        return new ArrayList<>(logs);
    }
}

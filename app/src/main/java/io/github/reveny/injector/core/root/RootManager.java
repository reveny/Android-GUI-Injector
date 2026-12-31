package io.github.reveny.injector.core.root;

import com.topjohnwu.superuser.Shell;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.reveny.injector.core.LogManager;

public class RootManager {
    public static RootManager instance;

    public interface RootStateListener {
        void onRootStateChanged(boolean granted);
    }

    private final CopyOnWriteArrayList<RootStateListener> listeners = new CopyOnWriteArrayList<>();
    public volatile boolean hasRootAccess = false;

    public RootManager() {
        instance = this;

        // Set settings before the main shell can be created
        Shell.enableVerboseLogging = true;
        Shell.setDefaultBuilder(Shell.Builder.create()
            .setFlags(Shell.FLAG_REDIRECT_STDERR)
            .setTimeout(10)
        );
    }

    public void addListener(RootStateListener listener) {
        listeners.add(listener);
    }

    public void removeListener(RootStateListener listener) {
        listeners.remove(listener);
    }

    public void requestRoot() {
        LogManager.AddLog("Requesting Root Permission...");

        Shell.getShell(shell -> {
            boolean granted = Boolean.TRUE.equals(Shell.isAppGrantedRoot());
            LogManager.AddLog("Root Permission Granted: " + granted);
            hasRootAccess = granted;
            for (RootStateListener listener : listeners) {
                listener.onRootStateChanged(granted);
            }
        });
    }

    public boolean isAppRunning(String packageName) {
        List<String> res = new ArrayList<>();
        Shell.cmd("pidof " + packageName).to(res).exec();

        return !res.isEmpty();
    }

    public String getPid(String packageName) {
        List<String> res = new ArrayList<>();
        Shell.cmd("pidof " + packageName).to(res).exec();

        return res.isEmpty() ? "-1" : res.get(0);
    }
}

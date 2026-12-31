package io.github.reveny.injector;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;

import io.github.reveny.injector.core.root.RootManager;

public class App extends Application {
    private static App instance = null;
    private SharedPreferences pref;

    public static final String PREFS_NAME = "gui_injector_prefs";
    public static final boolean isParasitic = !Process.isApplicationUid(Process.myUid());

    public static App getInstance() {
        return instance;
    }

    public static SharedPreferences getPreferences() {
        return instance.pref;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        pref = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        // Setup root
        RootManager manager = new RootManager();
        manager.requestRoot();
    }
}

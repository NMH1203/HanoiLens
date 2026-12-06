package vn.edu.usth.hanoilens.location;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Counts started activities so the arrival pipeline knows whether to post a notification. No extra dependency. */
public final class AppForegroundTracker implements Application.ActivityLifecycleCallbacks {

    private static volatile int startedActivities = 0;

    public static void register(@NonNull Application application) {
        application.registerActivityLifecycleCallbacks(new AppForegroundTracker());
    }

    public static boolean isForeground() {
        return startedActivities > 0;
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        startedActivities++;
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        startedActivities = Math.max(0, startedActivities - 1);
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
    }
}

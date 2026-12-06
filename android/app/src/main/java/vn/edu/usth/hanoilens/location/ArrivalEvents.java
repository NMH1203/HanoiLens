package vn.edu.usth.hanoilens.location;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

/**
 * In-memory bridge from the arrival pipeline (which may run from a broadcast receiver) to the UI.
 * The value waits here until an activity is started, so an unlock that happened while the app was in the
 * background still opens P17 when the user comes back.
 */
public final class ArrivalEvents {

    private static final ArrivalEvents INSTANCE = new ArrivalEvents();

    private final MutableLiveData<UnlockResult> unlocked = new MutableLiveData<>(null);
    private final MutableLiveData<String> activeVisitConflict = new MutableLiveData<>(null);

    private ArrivalEvents() {
    }

    @NonNull
    public static ArrivalEvents get() {
        return INSTANCE;
    }

    @NonNull
    public LiveData<UnlockResult> getUnlocked() {
        return unlocked;
    }

    /** Heritage name of a visit that could not start because another one is still ACTIVE/PAUSED (B1). */
    @NonNull
    public LiveData<String> getActiveVisitConflict() {
        return activeVisitConflict;
    }

    void publishUnlocked(@NonNull UnlockResult result) {
        unlocked.setValue(result);
    }

    void publishActiveVisitConflict(@NonNull String destinationName) {
        activeVisitConflict.setValue(destinationName);
    }

    /** Clears the event once it has been shown, so it is not shown again after a configuration change. */
    public void consumeUnlocked(@Nullable String visitId) {
        UnlockResult current = unlocked.getValue();
        if (current != null && current.getVisitId().equals(visitId)) {
            unlocked.setValue(null);
        }
    }

    public void consumeActiveVisitConflict() {
        activeVisitConflict.setValue(null);
    }
}

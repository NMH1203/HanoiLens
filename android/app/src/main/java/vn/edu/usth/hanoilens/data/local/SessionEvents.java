package vn.edu.usth.hanoilens.data.local;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/**
 * Process-wide session expiration notifier (UI_DESIGN §7.4 A2 / P46).
 * Fired when {@link vn.edu.usth.hanoilens.data.api.TokenAuthenticator} receives HTTP 401 on refresh.
 */
public final class SessionEvents {

    private static final SessionEvents INSTANCE = new SessionEvents();

    private final MutableLiveData<ConsumableEvent<Boolean>> sessionExpired = new MutableLiveData<>();

    private SessionEvents() {
    }

    public static SessionEvents get() {
        return INSTANCE;
    }

    public LiveData<ConsumableEvent<Boolean>> getSessionExpired() {
        return sessionExpired;
    }

    public void notifySessionExpired() {
        sessionExpired.postValue(new ConsumableEvent<>(Boolean.TRUE));
    }
}

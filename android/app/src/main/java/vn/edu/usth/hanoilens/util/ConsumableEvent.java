package vn.edu.usth.hanoilens.util;

import androidx.annotation.Nullable;

/** One-shot LiveData payload (navigation, dialogs): consumed once, never replayed after rotation. */
public class ConsumableEvent<T> {

    private final T content;
    private boolean handled;

    public ConsumableEvent(T content) {
        this.content = content;
    }

    @Nullable
    public T getContentIfNotHandled() {
        if (handled) {
            return null;
        }
        handled = true;
        return content;
    }
}

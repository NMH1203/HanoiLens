package vn.edu.usth.hanoilens.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;

/** One row of the chat list. Immutable, so DiffUtil can compare rows safely. */
public final class ChatMessage {

    public enum Type { USER, AI, ERROR, TYPING }

    public final long id;
    @NonNull public final Type type;
    @NonNull public final String text;
    @NonNull public final List<QaAnswerDto.Source> sources;
    /** True only for answers that came from the model: they carry the "Do AI tạo" label. */
    public final boolean aiGenerated;
    public final long timeMillis;
    /** For {@link Type#ERROR}: the question to send again when the user taps "Thử lại". */
    @Nullable public final String retryQuestion;

    private ChatMessage(long id, @NonNull Type type, @NonNull String text, @Nullable List<QaAnswerDto.Source> sources,
                        boolean aiGenerated, long timeMillis, @Nullable String retryQuestion) {
        this.id = id;
        this.type = type;
        this.text = text;
        this.sources = sources == null ? Collections.emptyList() : sources;
        this.aiGenerated = aiGenerated;
        this.timeMillis = timeMillis;
        this.retryQuestion = retryQuestion;
    }

    public static ChatMessage user(long id, @NonNull String text) {
        return new ChatMessage(id, Type.USER, text, null, false, System.currentTimeMillis(), null);
    }

    public static ChatMessage answer(long id, @NonNull String text, @Nullable List<QaAnswerDto.Source> sources,
                                     boolean aiGenerated) {
        return new ChatMessage(id, Type.AI, text, sources, aiGenerated, System.currentTimeMillis(), null);
    }

    public static ChatMessage error(long id, @NonNull String text, @Nullable String retryQuestion) {
        return new ChatMessage(id, Type.ERROR, text, null, false, System.currentTimeMillis(), retryQuestion);
    }

    public static ChatMessage typing(long id) {
        return new ChatMessage(id, Type.TYPING, "", null, false, System.currentTimeMillis(), null);
    }
}

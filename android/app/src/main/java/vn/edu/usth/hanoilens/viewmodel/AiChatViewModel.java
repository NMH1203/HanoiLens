package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto.QaSourceDto;
import vn.edu.usth.hanoilens.data.repository.AiRepository;
import vn.edu.usth.hanoilens.data.repository.AiRepository.AiError;

/**
 * ViewModel for P11 (Heritage Preview RAG Chat) and P25 (On-site Heritage AI Tab) (T37).
 *
 * <p>Implements UI_DESIGN §7.2 E2/E8, §7.3 N4/N8, §7.5 B12, and §7.6 F5:
 * <ul>
 *   <li>Displays 3 contextual suggested questions before the first message (E8).</li>
 *   <li>Renders "Do AI tạo" attribution and clickable citation chips on every AI response.</li>
 *   <li>Disables composer gracefully on HTTP 503 while keeping static heritage content usable (F5).</li>
 *   <li>Preserves failed user turns with a one-tap "Gửi lại" retry bubble (F5).</li>
 * </ul>
 */
public class AiChatViewModel extends BaseViewModel {

    public enum MessageType {
        USER,
        AI_TYPING,
        AI_ANSWER,
        FAILED
    }

    public static final class ChatMessage {
        private final MessageType type;
        private final String text;
        private final boolean aiGenerated;
        private final List<QaSourceDto> sources;
        private final String retryQuestion;

        public ChatMessage(
                @NonNull MessageType type,
                @NonNull String text,
                boolean aiGenerated,
                @Nullable List<QaSourceDto> sources,
                @Nullable String retryQuestion) {
            this.type = type;
            this.text = text;
            this.aiGenerated = aiGenerated;
            this.sources = sources == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(sources));
            this.retryQuestion = retryQuestion;
        }

        @NonNull
        public MessageType getType() {
            return type;
        }

        @NonNull
        public String getText() {
            return text;
        }

        public boolean isAiGenerated() {
            return aiGenerated;
        }

        @NonNull
        public List<QaSourceDto> getSources() {
            return sources;
        }

        @Nullable
        public String getRetryQuestion() {
            return retryQuestion;
        }
    }

    private final AiRepository repository;

    private String destinationId;
    private String destinationName = "";
    private String focusedLandmarkId;
    private String focusedLandmarkName;

    private final MutableLiveData<List<ChatMessage>> messages =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<List<String>> suggestedQuestions =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> aiServiceUnavailable = new MutableLiveData<>(false);
    private final MutableLiveData<String> statusBanner = new MutableLiveData<>(null);
    private final MutableLiveData<String> focusedLandmarkLabel = new MutableLiveData<>(null);

    public AiChatViewModel(@NonNull Application application) {
        super(application);
        this.repository = new AiRepository(application);
    }

    public void configureScope(
            @NonNull String destinationId,
            @Nullable String destinationName,
            @Nullable String landmarkId,
            @Nullable String landmarkName) {
        boolean changedDestination = !destinationId.equals(this.destinationId);
        this.destinationId = destinationId;
        this.destinationName = destinationName == null ? "" : destinationName;
        setFocusedLandmark(landmarkId, landmarkName);
        if (changedDestination) {
            messages.setValue(Collections.emptyList());
            aiServiceUnavailable.setValue(false);
            statusBanner.setValue(null);
        }
    }

    public void setFocusedLandmark(@Nullable String landmarkId, @Nullable String landmarkName) {
        if (landmarkId == null || landmarkId.trim().isEmpty()) {
            this.focusedLandmarkId = null;
            this.focusedLandmarkName = null;
            focusedLandmarkLabel.setValue(null);
        } else {
            this.focusedLandmarkId = landmarkId;
            this.focusedLandmarkName = landmarkName == null ? "" : landmarkName;
            focusedLandmarkLabel.setValue(this.focusedLandmarkName);
        }
        refreshSuggestions();
    }

    @Nullable
    public String getFocusedLandmarkId() {
        return focusedLandmarkId;
    }

    @Nullable
    public String getFocusedLandmarkName() {
        return focusedLandmarkName;
    }

    public LiveData<List<ChatMessage>> getMessages() {
        return messages;
    }

    public LiveData<List<String>> getSuggestedQuestions() {
        return suggestedQuestions;
    }

    public LiveData<Boolean> getAiServiceUnavailable() {
        return aiServiceUnavailable;
    }

    public LiveData<String> getStatusBanner() {
        return statusBanner;
    }

    public LiveData<String> getFocusedLandmarkLabel() {
        return focusedLandmarkLabel;
    }

    public void sendQuestion(@Nullable String rawQuestion) {
        if (Boolean.TRUE.equals(isLoading.getValue())) {
            return;
        }
        if (destinationId == null || destinationId.trim().isEmpty()) {
            return;
        }
        String question = rawQuestion == null ? "" : rawQuestion.trim();
        if (question.isEmpty()) {
            return;
        }

        statusBanner.setValue(null);
        List<ChatMessage> updated = new ArrayList<>(nonNullMessages());
        // Remove any previous FAILED bubble for the exact same retry question
        for (int i = updated.size() - 1; i >= 0; i--) {
            ChatMessage item = updated.get(i);
            if (item.getType() == MessageType.FAILED && question.equals(item.getRetryQuestion())) {
                updated.remove(i);
                break;
            }
        }
        // Append USER bubble if the last bubble isn't already this USER question
        if (updated.isEmpty()
                || updated.get(updated.size() - 1).getType() != MessageType.USER
                || !question.equals(updated.get(updated.size() - 1).getText())) {
            updated.add(new ChatMessage(MessageType.USER, question, false, null, null));
        }
        updated.add(new ChatMessage(
                MessageType.AI_TYPING,
                getApplication().getString(R.string.ai_chat_typing),
                false,
                null,
                null));
        messages.setValue(updated);
        isLoading.setValue(true);

        String localeTag = Locale.getDefault().toLanguageTag();
        repository.askQuestion(destinationId, focusedLandmarkId, question, localeTag,
                new AiRepository.CallbackResult<QaAnswerDto>() {
                    @Override
                    public void onSuccess(@NonNull QaAnswerDto data) {
                        isLoading.setValue(false);
                        aiServiceUnavailable.setValue(false);
                        List<ChatMessage> list = removeTypingBubble(nonNullMessages());
                        list.add(new ChatMessage(
                                MessageType.AI_ANSWER,
                                data.getAnswer(),
                                data.isAiGenerated(),
                                data.getSources(),
                                null));
                        messages.setValue(list);
                    }

                    @Override
                    public void onError(@NonNull AiError error) {
                        isLoading.setValue(false);
                        List<ChatMessage> list = removeTypingBubble(nonNullMessages());
                        handleChatError(error, question, list);
                        messages.setValue(list);
                    }
                });
    }

    private void handleChatError(
            @NonNull AiError error, @NonNull String question, @NonNull List<ChatMessage> list) {
        if (error.isAiUnavailable()) {
            aiServiceUnavailable.setValue(true);
            statusBanner.setValue(getApplication().getString(R.string.ai_chat_unavailable_503));
            list.add(new ChatMessage(
                    MessageType.FAILED,
                    getApplication().getString(R.string.ai_chat_unavailable_503),
                    false,
                    null,
                    question));
            return;
        }
        if (error.isRateLimited()) {
            int wait = Math.max(1, error.getRetryAfterSeconds());
            String msg = getApplication().getString(R.string.ai_chat_rate_limited_429, wait);
            statusBanner.setValue(msg);
            list.add(new ChatMessage(MessageType.FAILED, msg, false, null, question));
            return;
        }
        if (error.getHttpStatus() == 422 && "LANDMARK_LOCKED".equals(error.getCode())) {
            String msg = getApplication().getString(R.string.ai_chat_landmark_locked_422);
            statusBanner.setValue(msg);
            setFocusedLandmark(null, null);
            return;
        }
        if (error.isOffline()) {
            String msg = getApplication().getString(R.string.ai_chat_offline);
            statusBanner.setValue(msg);
            list.add(new ChatMessage(MessageType.FAILED, msg, false, null, question));
            return;
        }
        String msg = getApplication().getString(R.string.ai_chat_send_failed);
        statusBanner.setValue(msg);
        list.add(new ChatMessage(MessageType.FAILED, msg, false, null, question));
    }

    private void refreshSuggestions() {
        List<String> items = new ArrayList<>(3);
        if (focusedLandmarkId != null
                && focusedLandmarkName != null
                && !focusedLandmarkName.trim().isEmpty()) {
            items.add(getApplication().getString(
                    R.string.ai_chat_suggest_landmark_1, focusedLandmarkName));
            items.add(getApplication().getString(
                    R.string.ai_chat_suggest_landmark_2, focusedLandmarkName));
            items.add(getApplication().getString(
                    R.string.ai_chat_suggest_landmark_3, focusedLandmarkName));
        } else {
            items.add(getApplication().getString(R.string.ai_chat_suggest_1));
            items.add(getApplication().getString(R.string.ai_chat_suggest_2));
            items.add(getApplication().getString(R.string.ai_chat_suggest_3));
        }
        suggestedQuestions.setValue(items);
    }

    @NonNull
    private List<ChatMessage> nonNullMessages() {
        List<ChatMessage> current = messages.getValue();
        return current == null ? Collections.emptyList() : current;
    }

    @NonNull
    private static List<ChatMessage> removeTypingBubble(@NonNull List<ChatMessage> current) {
        List<ChatMessage> copy = new ArrayList<>(current.size());
        for (ChatMessage msg : current) {
            if (msg.getType() != MessageType.AI_TYPING) {
                copy.add(msg);
            }
        }
        return copy;
    }
}

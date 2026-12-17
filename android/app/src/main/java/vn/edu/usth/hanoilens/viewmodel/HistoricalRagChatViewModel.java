package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.api.AiApi;
import vn.edu.usth.hanoilens.data.api.ApiClient;
import vn.edu.usth.hanoilens.data.model.ApiErrorResponse;
import vn.edu.usth.hanoilens.data.model.ApiResponse;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.data.model.QaRequest;
import vn.edu.usth.hanoilens.ui.ai.ChatMessage;

/** P11: conversation state of the historical Q&A (heritage scope, optional unlocked landmark focus). */
public class HistoricalRagChatViewModel extends BaseViewModel {

    private static final String LOCALE = "vi-VN";

    private final AiApi api;
    private final MutableLiveData<List<ChatMessage>> messages = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Boolean> waiting = new MutableLiveData<>(false);

    private String destinationId;
    private String landmarkId;
    private long nextId = 1;
    private Call<ApiResponse<QaAnswerDto>> pendingCall;

    public HistoricalRagChatViewModel(@NonNull Application application) {
        super(application);
        api = ApiClient.getClient(application).create(AiApi.class);
    }

    /** Safe to call on every onViewCreated: the conversation is created once and survives rotation. */
    public void init(@NonNull String destinationId, @Nullable String landmarkId, @NonNull String destinationName) {
        if (this.destinationId != null) return;
        this.destinationId = destinationId;
        this.landmarkId = landmarkId == null || landmarkId.isEmpty() ? null : landmarkId;
        List<ChatMessage> start = new ArrayList<>();
        String greeting = destinationName.isEmpty()
                ? getApplication().getString(R.string.chat_greeting_generic)
                : getApplication().getString(R.string.chat_greeting_format, destinationName);
        start.add(ChatMessage.answer(nextId++, greeting, null, false));
        messages.setValue(start);
    }

    public LiveData<List<ChatMessage>> getMessages() {
        return messages;
    }

    /** True while an answer is on its way: the composer disables "send". */
    public LiveData<Boolean> getWaiting() {
        return waiting;
    }

    public boolean hasUserQuestion() {
        List<ChatMessage> current = messages.getValue();
        if (current == null) return false;
        for (ChatMessage message : current) {
            if (message.type == ChatMessage.Type.USER) return true;
        }
        return false;
    }

    public void ask(@NonNull String rawQuestion) {
        String question = rawQuestion.trim();
        if (question.isEmpty() || destinationId == null || Boolean.TRUE.equals(waiting.getValue())) return;
        List<ChatMessage> next = copy();
        next.add(ChatMessage.user(nextId++, question));
        messages.setValue(next);
        send(question);
    }

    /** "Thử lại" on an error bubble: asks the same question again without repeating the user bubble. */
    public void retry(@NonNull ChatMessage error) {
        if (error.retryQuestion == null || Boolean.TRUE.equals(waiting.getValue())) return;
        List<ChatMessage> next = copy();
        for (int i = next.size() - 1; i >= 0; i--) {
            if (next.get(i).id == error.id) {
                next.remove(i);
                break;
            }
        }
        messages.setValue(next);
        send(error.retryQuestion);
    }

    private void send(@NonNull String question) {
        waiting.setValue(true);
        List<ChatMessage> next = copy();
        next.add(ChatMessage.typing(nextId++));
        messages.setValue(next);

        pendingCall = api.askQuestion(new QaRequest(destinationId, landmarkId, question, LOCALE));
        pendingCall.enqueue(new Callback<ApiResponse<QaAnswerDto>>() {
            @Override
            public void onResponse(@NonNull Call<ApiResponse<QaAnswerDto>> call,
                                   @NonNull Response<ApiResponse<QaAnswerDto>> response) {
                QaAnswerDto answer = response.isSuccessful() && response.body() != null
                        ? response.body().getData() : null;
                if (answer != null && answer.getAnswer() != null && !answer.getAnswer().trim().isEmpty()) {
                    finish(ChatMessage.answer(nextId++, answer.getAnswer().trim(), answer.getSources(),
                            answer.isAiGenerated()));
                } else {
                    finish(ChatMessage.error(nextId++, errorTextFor(response), question));
                }
            }

            @Override
            public void onFailure(@NonNull Call<ApiResponse<QaAnswerDto>> call, @NonNull Throwable t) {
                if (call.isCanceled()) return;
                finish(ChatMessage.error(nextId++, getApplication().getString(R.string.chat_error_network), question));
            }
        });
    }

    private void finish(@NonNull ChatMessage result) {
        List<ChatMessage> next = copy();
        for (int i = next.size() - 1; i >= 0; i--) {
            if (next.get(i).type == ChatMessage.Type.TYPING) next.remove(i);
        }
        next.add(result);
        messages.setValue(next);
        waiting.setValue(false);
    }

    private String errorTextFor(@NonNull Response<?> response) {
        int code = response.code();
        if (code == 503) return getApplication().getString(R.string.chat_error_unavailable);
        if (code == 429) return getApplication().getString(R.string.chat_error_rate_limit);
        if (code == 422) {
            String apiCode = errorCode(response.errorBody());
            if ("LANDMARK_LOCKED".equals(apiCode)) return getApplication().getString(R.string.chat_error_locked);
            return getApplication().getString(R.string.chat_error_invalid);
        }
        if (code == 404) return getApplication().getString(R.string.chat_error_not_found);
        return getApplication().getString(R.string.chat_error_generic);
    }

    @Nullable
    private static String errorCode(@Nullable ResponseBody body) {
        if (body == null) return null;
        try {
            ApiErrorResponse parsed = new Gson().fromJson(body.string(), ApiErrorResponse.class);
            return parsed == null ? null : parsed.getCode();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private List<ChatMessage> copy() {
        List<ChatMessage> current = messages.getValue();
        return current == null ? new ArrayList<>() : new ArrayList<>(current);
    }

    @Override
    protected void onCleared() {
        if (pendingCall != null) pendingCall.cancel();
        super.onCleared();
    }
}

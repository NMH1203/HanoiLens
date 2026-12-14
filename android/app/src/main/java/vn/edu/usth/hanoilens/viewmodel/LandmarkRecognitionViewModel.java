package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.LandmarkDetailDto;
import vn.edu.usth.hanoilens.data.model.RecognitionResultDto;
import vn.edu.usth.hanoilens.data.model.UnlockLandmarkResponseDto;
import vn.edu.usth.hanoilens.data.repository.AiRepository;
import vn.edu.usth.hanoilens.data.repository.AiRepository.AiError;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/**
 * ViewModel driving P23 (Landmark Recognition + Visit Unlock) and P24 (Landmark Info) (T37).
 *
 * <p>Covers UI_DESIGN §7.5 B11 and §7.6 F4 states:
 * {@code RECOGNIZING}, {@code RECOGNIZED}, {@code UNKNOWN}, {@code AI_UNAVAILABLE_503}, and {@code ERROR}.
 */
public class LandmarkRecognitionViewModel extends BaseViewModel {

    public enum ScreenState {
        IDLE,
        RECOGNIZING,
        RECOGNIZED,
        UNKNOWN,
        AI_UNAVAILABLE,
        ERROR
    }

    private final AiRepository repository;

    private final MutableLiveData<ScreenState> state = new MutableLiveData<>(ScreenState.IDLE);
    private final MutableLiveData<RecognitionResultDto> recognition = new MutableLiveData<>(null);
    private final MutableLiveData<LandmarkDetailDto> landmarkDetail = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> unlocking = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> landmarkNotFound = new MutableLiveData<>(false);
    private final MutableLiveData<ConsumableEvent<LandmarkDetailDto>> unlockedNavigation =
            new MutableLiveData<>();

    public LandmarkRecognitionViewModel(@NonNull Application application) {
        super(application);
        this.repository = new AiRepository(application);
    }

    public LiveData<ScreenState> getState() {
        return state;
    }

    public LiveData<RecognitionResultDto> getRecognition() {
        return recognition;
    }

    public LiveData<LandmarkDetailDto> getLandmarkDetail() {
        return landmarkDetail;
    }

    public LiveData<Boolean> getUnlocking() {
        return unlocking;
    }

    public LiveData<Boolean> getLandmarkNotFound() {
        return landmarkNotFound;
    }

    public LiveData<ConsumableEvent<LandmarkDetailDto>> getUnlockedNavigation() {
        return unlockedNavigation;
    }

    public void startRecognition(@NonNull String photoId) {
        if (photoId.trim().isEmpty()) {
            return;
        }
        state.setValue(ScreenState.RECOGNIZING);
        isLoading.setValue(true);
        errorMessage.setValue(null);

        repository.recognizeLandmark(photoId.trim(), new AiRepository.CallbackResult<RecognitionResultDto>() {
            @Override
            public void onSuccess(@NonNull RecognitionResultDto result) {
                recognition.setValue(result);
                if (result.isRecognized() && result.getLandmarkId() != null) {
                    fetchRecognizedLandmark(result.getLandmarkId());
                } else {
                    isLoading.setValue(false);
                    state.setValue(ScreenState.UNKNOWN);
                }
            }

            @Override
            public void onError(@NonNull AiError error) {
                isLoading.setValue(false);
                if (error.isAiUnavailable()) {
                    state.setValue(ScreenState.AI_UNAVAILABLE);
                    return;
                }
                if (error.isRateLimited()) {
                    int wait = Math.max(1, error.getRetryAfterSeconds());
                    errorMessage.setValue(getApplication().getString(
                            R.string.ai_chat_rate_limited_429, wait));
                } else if (error.isOffline()) {
                    errorMessage.setValue(getApplication().getString(R.string.ai_chat_offline));
                } else {
                    errorMessage.setValue(getApplication().getString(R.string.state_server_error_body));
                }
                state.setValue(ScreenState.ERROR);
            }
        });
    }

    private void fetchRecognizedLandmark(@NonNull String landmarkId) {
        repository.getLandmarkDetail(landmarkId, new AiRepository.CallbackResult<LandmarkDetailDto>() {
            @Override
            public void onSuccess(@NonNull LandmarkDetailDto detail) {
                isLoading.setValue(false);
                landmarkDetail.setValue(detail);
                state.setValue(ScreenState.RECOGNIZED);
            }

            @Override
            public void onError(@NonNull AiError error) {
                isLoading.setValue(false);
                // Even if metadata preload fails transiently, RECOGNIZED state remains valid for unlock.
                state.setValue(ScreenState.RECOGNIZED);
            }
        });
    }

    public void unlockRecognizedLandmark(@Nullable String visitId) {
        RecognitionResultDto rec = recognition.getValue();
        if (rec == null || !rec.isRecognized() || rec.getLandmarkId() == null) {
            errorMessage.setValue(getApplication().getString(R.string.ai_rec_recognition_required));
            return;
        }
        if (visitId == null || visitId.trim().isEmpty()) {
            // No active visit ID supplied: open Landmark Info directly.
            LandmarkDetailDto detail = landmarkDetail.getValue();
            if (detail != null) {
                unlockedNavigation.setValue(new ConsumableEvent<>(detail));
            }
            return;
        }

        unlocking.setValue(true);
        errorMessage.setValue(null);
        repository.unlockVisitLandmark(
                visitId,
                rec.getLandmarkId(),
                rec.getId(),
                new AiRepository.CallbackResult<UnlockLandmarkResponseDto>() {
                    @Override
                    public void onSuccess(@NonNull UnlockLandmarkResponseDto data) {
                        unlocking.setValue(false);
                        LandmarkDetailDto detail = data.getLandmark() != null
                                ? data.getLandmark()
                                : landmarkDetail.getValue();
                        if (detail != null) {
                            landmarkDetail.setValue(detail);
                            unlockedNavigation.setValue(new ConsumableEvent<>(detail));
                        }
                    }

                    @Override
                    public void onError(@NonNull AiError error) {
                        unlocking.setValue(false);
                        if ("RECOGNITION_REQUIRED".equals(error.getCode())) {
                            errorMessage.setValue(
                                    getApplication().getString(R.string.ai_rec_recognition_required));
                        } else if (error.isOffline()) {
                            errorMessage.setValue(
                                    getApplication().getString(R.string.ai_chat_offline));
                        } else {
                            errorMessage.setValue(
                                    getApplication().getString(R.string.visit_flow_action_error));
                        }
                    }
                });
    }

    public void loadLandmarkInfo(@NonNull String landmarkId) {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        landmarkNotFound.setValue(false);

        repository.getLandmarkDetail(landmarkId, new AiRepository.CallbackResult<LandmarkDetailDto>() {
            @Override
            public void onSuccess(@NonNull LandmarkDetailDto data) {
                isLoading.setValue(false);
                landmarkDetail.setValue(data);
            }

            @Override
            public void onError(@NonNull AiError error) {
                isLoading.setValue(false);
                if (error.getHttpStatus() == 404) {
                    landmarkNotFound.setValue(true);
                } else if (error.isOffline()) {
                    errorMessage.setValue(getApplication().getString(R.string.ai_chat_offline));
                } else {
                    errorMessage.setValue(getApplication().getString(R.string.state_server_error_body));
                }
            }
        });
    }

    @NonNull
    public String formatConfidenceLabel(double confidence) {
        String tier = AiRepository.confidenceTierKey(confidence);
        if ("HIGH".equals(tier)) {
            return getApplication().getString(R.string.ai_confidence_high);
        }
        if ("MEDIUM".equals(tier)) {
            return getApplication().getString(R.string.ai_confidence_medium);
        }
        return getApplication().getString(R.string.ai_confidence_low);
    }
}

package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.EndVisitResponseDto;
import vn.edu.usth.hanoilens.data.model.HeritageDto;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.repository.VisitRepository;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/**
 * State of the on-site visit, shared by the tabs of the heritage explore page (the parent fragment owns it).
 * Opening the page on a PAUSED visit resumes it first ("Tiếp tục chuyến", UI_DESIGN P06 -> P18).
 */
public class VisitViewModel extends BaseViewModel {

    /** One-shot navigation requests for the parent fragment. */
    public static final String NAV_HOME = "HOME";
    /** Prefix of the navigation request sent after a successful end: "ENDED:" + visit id (P31 shows the summary). */
    public static final String NAV_ENDED_PREFIX = "ENDED:";

    private final VisitRepository repository;
    private final MutableLiveData<VisitDetailDto> visit = new MutableLiveData<>();
    private final MutableLiveData<HeritageDto> heritage = new MutableLiveData<>();
    private final MutableLiveData<List<LandmarkDto>> landmarks = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<String>> navigation = new MutableLiveData<>();
    private boolean loaded;

    public VisitViewModel(@NonNull Application application) {
        super(application);
        this.repository = new VisitRepository(application);
    }

    public LiveData<VisitDetailDto> getVisit() { return visit; }
    public LiveData<HeritageDto> getHeritage() { return heritage; }
    public LiveData<List<LandmarkDto>> getLandmarks() { return landmarks; }
    public LiveData<ConsumableEvent<String>> getNavigation() { return navigation; }

    /** Loads the user's open visit once; call {@link #reload()} to force a refresh. */
    public void load() {
        if (!loaded) {
            reload();
        }
    }

    public void reload() {
        loaded = true;
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getActiveVisit(new VisitRepository.Result<VisitDto>() {
            @Override
            public void onSuccess(@Nullable VisitDto active) {
                if (active == null) {
                    isLoading.setValue(false);
                    navigation.setValue(new ConsumableEvent<>(NAV_HOME));    // nothing to show: back to Explore Hanoi
                } else if (VisitDto.PAUSED.equals(active.getStatus())) {
                    repository.resume(active.getId(), new VisitRepository.Result<VisitDto>() {
                        @Override
                        public void onSuccess(@Nullable VisitDto resumed) {
                            loadDetail(active.getId());
                        }

                        @Override
                        public void onError(String code, String message) {
                            fail();
                        }
                    });
                } else {
                    loadDetail(active.getId());
                }
            }

            @Override
            public void onError(String code, String message) {
                fail();
            }
        });
    }

    private void loadDetail(String visitId) {
        repository.getVisit(visitId, new VisitRepository.Result<VisitDetailDto>() {
            @Override
            public void onSuccess(@Nullable VisitDetailDto detail) {
                if (detail == null || detail.getDestination() == null) {
                    fail();
                    return;
                }
                visit.setValue(detail);
                isLoading.setValue(false);
                String destinationId = detail.getDestination().getId();
                repository.getHeritage(destinationId, new VisitRepository.Result<HeritageDto>() {
                    @Override
                    public void onSuccess(@Nullable HeritageDto value) {
                        heritage.setValue(value);
                    }

                    @Override
                    public void onError(String code, String message) {
                        errorMessage.setValue(text(R.string.visit_flow_load_error));
                    }
                });
                repository.getLandmarks(destinationId, new VisitRepository.Result<List<LandmarkDto>>() {
                    @Override
                    public void onSuccess(@Nullable List<LandmarkDto> value) {
                        landmarks.setValue(value);
                    }

                    @Override
                    public void onError(String code, String message) {
                        errorMessage.setValue(text(R.string.visit_flow_load_error));
                    }
                });
            }

            @Override
            public void onError(String code, String message) {
                fail();
            }
        });
    }

    /** P26: save progress and go back to the Explore Hanoi home ("Tiếp tục chuyến" card). */
    public void pause() {
        VisitDetailDto current = visit.getValue();
        if (current == null) {
            return;
        }
        isLoading.setValue(true);
        repository.pause(current.getId(), new VisitRepository.Result<VisitDto>() {
            @Override
            public void onSuccess(@Nullable VisitDto value) {
                isLoading.setValue(false);
                navigation.setValue(new ConsumableEvent<>(NAV_HOME));
            }

            @Override
            public void onError(String code, String message) {
                actionFailed(code);
            }
        });
    }

    /** P27: end the visit. The stamp collection / summary pages (P28-P31) are separate tasks. */
    public void end() {
        VisitDetailDto current = visit.getValue();
        if (current == null) {
            return;
        }
        isLoading.setValue(true);
        repository.end(current.getId(), null, new VisitRepository.Result<EndVisitResponseDto>() {
            @Override
            public void onSuccess(@Nullable EndVisitResponseDto value) {
                isLoading.setValue(false);
                navigation.setValue(new ConsumableEvent<>(NAV_ENDED_PREFIX + current.getId()));
            }

            @Override
            public void onError(String code, String message) {
                actionFailed(code);
            }
        });
    }

    private void actionFailed(String code) {
        isLoading.setValue(false);
        // INVALID_VISIT_STATE: the visit changed elsewhere; refresh instead of leaving a stale screen.
        errorMessage.setValue(text("INVALID_VISIT_STATE".equals(code)
                ? R.string.visit_flow_state_changed : R.string.visit_flow_action_error));
        if ("INVALID_VISIT_STATE".equals(code)) {
            reload();
        }
    }

    private void fail() {
        isLoading.setValue(false);
        errorMessage.setValue(text(R.string.visit_flow_load_error));
    }

    private String text(int resId) {
        return getApplication().getString(resId);
    }
}

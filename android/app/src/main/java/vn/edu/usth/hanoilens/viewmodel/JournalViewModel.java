package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.AlbumCreatedDto;
import vn.edu.usth.hanoilens.data.model.AlbumDto;
import vn.edu.usth.hanoilens.data.model.RecapDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.model.VisitPhotoDto;
import vn.edu.usth.hanoilens.data.repository.JournalRepository;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/** Shared state for Travel Journal (P32), Visit detail (P33), and Albums/Recaps (P36-P38). */
public class JournalViewModel extends BaseViewModel {

    private final JournalRepository repository;
    private final MutableLiveData<List<AlbumDto>> albums = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<List<RecapDto>> recaps = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<List<VisitDto>> visits = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Map<String, List<VisitPhotoDto>>> visitPhotos = new MutableLiveData<>(new HashMap<>());
    private final MutableLiveData<VisitDetailDto> visitDetail = new MutableLiveData<>();
    private final MutableLiveData<AlbumDto> albumDetail = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<String>> createdAlbumId = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<String>> snackbarMessage = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<Boolean>> albumDeleted = new MutableLiveData<>();

    public JournalViewModel(@NonNull Application application) {
        super(application);
        this.repository = new JournalRepository(application);
    }

    public LiveData<List<AlbumDto>> getAlbums() { return albums; }
    public LiveData<List<RecapDto>> getRecaps() { return recaps; }
    public LiveData<List<VisitDto>> getVisits() { return visits; }
    public LiveData<Map<String, List<VisitPhotoDto>>> getVisitPhotos() { return visitPhotos; }
    public LiveData<VisitDetailDto> getVisitDetail() { return visitDetail; }
    public LiveData<AlbumDto> getAlbumDetail() { return albumDetail; }
    public LiveData<ConsumableEvent<String>> getCreatedAlbumId() { return createdAlbumId; }
    public LiveData<ConsumableEvent<String>> getSnackbarMessage() { return snackbarMessage; }
    public LiveData<ConsumableEvent<Boolean>> getAlbumDeleted() { return albumDeleted; }

    public void loadJournal() {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        final int[] remaining = {3};
        final boolean[] anySuccess = {false};

        Runnable finishOne = () -> {
            remaining[0]--;
            if (remaining[0] <= 0) {
                isLoading.setValue(false);
                if (!anySuccess[0]) {
                    errorMessage.setValue(getApplication().getString(R.string.journal_load_error));
                }
            }
        };

        repository.listAlbums(new JournalRepository.Result<List<AlbumDto>>() {
            @Override
            public void onSuccess(@Nullable List<AlbumDto> value) {
                anySuccess[0] = true;
                albums.setValue(value == null ? new ArrayList<>() : value);
                finishOne.run();
            }

            @Override
            public void onError(String code) {
                finishOne.run();
            }
        });

        repository.listRecaps(new JournalRepository.Result<List<RecapDto>>() {
            @Override
            public void onSuccess(@Nullable List<RecapDto> value) {
                anySuccess[0] = true;
                recaps.setValue(value == null ? new ArrayList<>() : value);
                finishOne.run();
            }

            @Override
            public void onError(String code) {
                finishOne.run();
            }
        });

        repository.listVisits(new JournalRepository.Result<List<VisitDto>>() {
            @Override
            public void onSuccess(@Nullable List<VisitDto> value) {
                anySuccess[0] = true;
                List<VisitDto> list = value == null ? new ArrayList<>() : value;
                visits.setValue(list);
                // Fetch preview photos for the first 5 visits so the 3-col journal grids render immediately.
                int prefetch = Math.min(5, list.size());
                for (int i = 0; i < prefetch; i++) {
                    loadVisitPhotos(list.get(i).getId());
                }
                finishOne.run();
            }

            @Override
            public void onError(String code) {
                finishOne.run();
            }
        });
    }

    public void loadVisitPhotos(String visitId) {
        if (visitId == null || visitId.isEmpty()) return;
        repository.getVisitPhotos(visitId, new JournalRepository.Result<List<VisitPhotoDto>>() {
            @Override
            public void onSuccess(@Nullable List<VisitPhotoDto> value) {
                List<VisitPhotoDto> ready = new ArrayList<>();
                if (value != null) {
                    for (VisitPhotoDto photo : value) {
                        if (photo != null && photo.isReadyForDisplay()) {
                            ready.add(photo);
                        }
                    }
                }
                Map<String, List<VisitPhotoDto>> current = visitPhotos.getValue();
                Map<String, List<VisitPhotoDto>> next = current == null ? new HashMap<>() : new HashMap<>(current);
                next.put(visitId, ready);
                visitPhotos.setValue(next);
            }

            @Override
            public void onError(String code) {
                // Keep journal usable even if one visit's photos fail.
            }
        });
    }

    public void loadVisitDetail(String visitId) {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getVisit(visitId, new JournalRepository.Result<VisitDetailDto>() {
            @Override
            public void onSuccess(@Nullable VisitDetailDto value) {
                visitDetail.setValue(value);
                isLoading.setValue(false);
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                errorMessage.setValue(getApplication().getString(R.string.journal_load_error));
            }
        });
        loadVisitPhotos(visitId);
    }

    public void loadAlbum(String albumId) {
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.getAlbum(albumId, new JournalRepository.Result<AlbumDto>() {
            @Override
            public void onSuccess(@Nullable AlbumDto value) {
                albumDetail.setValue(value);
                isLoading.setValue(false);
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                errorMessage.setValue(getApplication().getString(R.string.journal_album_load_error));
            }
        });
    }

    /** Background poll used while an album is PENDING/PROCESSING without flickering the loading bar. */
    public void refreshAlbumQuietly(String albumId) {
        repository.getAlbum(albumId, new JournalRepository.Result<AlbumDto>() {
            @Override
            public void onSuccess(@Nullable AlbumDto value) {
                if (value != null) {
                    albumDetail.setValue(value);
                }
            }

            @Override
            public void onError(String code) {
                // Keep existing state and let the next poll retry.
            }
        });
    }

    public void createAlbum(String title, List<String> visitIds, List<String> photoIds,
                            String layout, String locationPrecision) {
        isLoading.setValue(true);
        repository.createAlbum(title, visitIds, photoIds, layout, locationPrecision,
                new JournalRepository.Result<AlbumCreatedDto>() {
                    @Override
                    public void onSuccess(@Nullable AlbumCreatedDto value) {
                        isLoading.setValue(false);
                        if (value != null && value.getId() != null) {
                            createdAlbumId.setValue(new ConsumableEvent<>(value.getId()));
                        } else {
                            snackbarMessage.setValue(new ConsumableEvent<>(
                                    getApplication().getString(R.string.journal_album_create_error)));
                        }
                    }

                    @Override
                    public void onError(String code) {
                        isLoading.setValue(false);
                        snackbarMessage.setValue(new ConsumableEvent<>(
                                getApplication().getString(R.string.journal_album_create_error)));
                    }
                });
    }

    public void renameAlbum(String albumId, String newTitle) {
        isLoading.setValue(true);
        repository.updateAlbumTitle(albumId, newTitle, new JournalRepository.Result<AlbumDto>() {
            @Override
            public void onSuccess(@Nullable AlbumDto value) {
                isLoading.setValue(false);
                if (value != null) {
                    albumDetail.setValue(value);
                }
                snackbarMessage.setValue(new ConsumableEvent<>(
                        getApplication().getString(R.string.journal_album_updated)));
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                snackbarMessage.setValue(new ConsumableEvent<>(
                        getApplication().getString(R.string.journal_album_update_error)));
            }
        });
    }

    public void deleteAlbum(String albumId) {
        isLoading.setValue(true);
        repository.deleteAlbum(albumId, new JournalRepository.Result<Void>() {
            @Override
            public void onSuccess(@Nullable Void value) {
                isLoading.setValue(false);
                albumDeleted.setValue(new ConsumableEvent<>(true));
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                snackbarMessage.setValue(new ConsumableEvent<>(
                        getApplication().getString(R.string.journal_album_delete_error)));
            }
        });
    }

    public void exportAlbum(String albumId, String format) {
        isLoading.setValue(true);
        repository.exportAlbum(albumId, format, new JournalRepository.Result<JsonObject>() {
            @Override
            public void onSuccess(@Nullable JsonObject value) {
                isLoading.setValue(false);
                String displayFormat = "JPEG_ZIP".equals(format) ? "ZIP" : format;
                snackbarMessage.setValue(new ConsumableEvent<>(
                        getApplication().getString(R.string.journal_album_export_started, displayFormat)));
            }

            @Override
            public void onError(String code) {
                isLoading.setValue(false);
                snackbarMessage.setValue(new ConsumableEvent<>(
                        getApplication().getString(R.string.journal_album_export_error)));
            }
        });
    }
}

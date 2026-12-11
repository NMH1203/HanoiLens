package vn.edu.usth.hanoilens.location;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import vn.edu.usth.hanoilens.data.model.ArrivalCheckDto;
import vn.edu.usth.hanoilens.data.model.StampRefDto;
import vn.edu.usth.hanoilens.data.model.StartedVisitDto;
import vn.edu.usth.hanoilens.data.repository.ArrivalRepository;

/**
 * The pipeline behind "tự mở khóa" (ADR 013): one device position → {@code arrival-checks} → on INSIDE
 * {@code POST /visits} → stop watching → tell the UI. The real geofence, the app-open check and
 * {@link LocationSimulator} all feed this same entry point.
 *
 * Privacy: the position arrives as method arguments, goes into one request body and is dropped. It is never
 * stored, logged, kept in a field or put into an event. All methods run on the main thread.
 */
public final class ArrivalProcessor {

    private static volatile ArrivalProcessor instance;

    private final Context appContext;
    private final ArrivalRepository repository;
    private final GeofenceManager geofenceManager;
    private boolean inFlight = false;

    private ArrivalProcessor(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.repository = new ArrivalRepository(appContext);
        this.geofenceManager = GeofenceManager.getInstance(appContext);
    }

    @NonNull
    public static ArrivalProcessor getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (ArrivalProcessor.class) {
                if (instance == null) {
                    instance = new ArrivalProcessor(context);
                }
            }
        }
        return instance;
    }

    /** Runs the arrival check for the heritage being watched. {@code done} is always called exactly once. */
    public void process(double latitude, double longitude, float accuracyMeters, long observedAtMillis,
                        @Nullable Runnable done) {
        final TrackingTarget target = geofenceManager.getActive();
        if (target == null || inFlight) {
            finish(done);
            return;
        }
        inFlight = true;
        repository.checkArrival(target.getDestinationId(), latitude, longitude, accuracyMeters, observedAtMillis,
                new ArrivalRepository.ArrivalCallback() {
                    @Override
                    public void onResult(@NonNull ArrivalCheckDto check) {
                        if (check.isArrival()) {
                            startVisit(target, check, done);
                        } else {
                            // OUTSIDE / NEARBY / INDETERMINATE: keep watching, nothing to show.
                            release(done);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull ArrivalRepository.Failure failure) {
                        if (failure.httpStatus == 404) {
                            geofenceManager.stop();   // the heritage no longer exists
                        }
                        // Offline, 401, 429, 5xx: keep the circle; the next trigger or app open retries (N4).
                        release(done);
                    }
                });
    }

    /** Reads ONE fresh device fix (app open, or a geofence event without a location) and runs {@link #process}. */
    @SuppressLint("MissingPermission")
    public void processFromDevice(@NonNull Context context, @Nullable Runnable done) {
        if (geofenceManager.getActive() == null || ContextCompat.checkSelfPermission(context,
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            finish(done);
            return;
        }
        LocationServices.getFusedLocationProviderClient(appContext)
                .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, new CancellationTokenSource().getToken())
                .addOnSuccessListener(location -> {
                    if (location == null) {
                        finish(done);
                    } else {
                        processLocation(location, done);
                    }
                })
                .addOnFailureListener(error -> finish(done));
    }

    /** Convenience for a {@link Location} that is used right here and not kept. */
    public void processLocation(@NonNull Location location, @Nullable Runnable done) {
        float accuracy = location.hasAccuracy() ? location.getAccuracy() : 50f;
        process(location.getLatitude(), location.getLongitude(), accuracy, System.currentTimeMillis(), done);
    }

    private void startVisit(@NonNull TrackingTarget target, @NonNull ArrivalCheckDto check, @Nullable Runnable done) {
        repository.startVisit(target.getDestinationId(), check.getId(), ArrivalRepository.newIdempotencyKey(),
                new ArrivalRepository.VisitCallback() {
                    @Override
                    public void onStarted(@NonNull StartedVisitDto visit) {
                        geofenceManager.stop();   // arrived: the circle is removed
                        UnlockResult result = toResult(target, visit);
                        ArrivalEvents.get().publishUnlocked(result);
                        ArrivalNotifier.notifyUnlocked(appContext, result);
                        release(done);
                    }

                    @Override
                    public void onFailure(@NonNull ArrivalRepository.Failure failure) {
                        if (failure.httpStatus == 409 && "ACTIVE_VISIT_EXISTS".equals(failure.code)) {
                            // B1: the user is already on another visit. Stop watching and let the UI ask.
                            geofenceManager.stop();
                            ArrivalEvents.get().publishActiveVisitConflict(target.getDestinationName());
                        }
                        // ARRIVAL_REQUIRED / ARRIVAL_CHECK_EXPIRED and network errors: keep watching and re-check later (B2).
                        release(done);
                    }
                });
    }

    @NonNull
    private static UnlockResult toResult(@NonNull TrackingTarget target, @NonNull StartedVisitDto visit) {
        String name = visit.getDestination() != null && visit.getDestination().getName() != null
                ? visit.getDestination().getName() : target.getDestinationName();
        StampRefDto stamp = visit.getStampCollected();
        return new UnlockResult(visit.getId() == null ? target.getDestinationId() : visit.getId(),
                target.getDestinationId(), name, stamp != null,
                stamp == null ? null : stamp.getArtworkUrl(), visit.getLandmarkCount());
    }

    private void release(@Nullable Runnable done) {
        inFlight = false;
        finish(done);
    }

    private static void finish(@Nullable Runnable done) {
        if (done != null) {
            done.run();
        }
    }
}

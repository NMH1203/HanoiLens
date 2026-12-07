package vn.edu.usth.hanoilens.location;

import android.content.Intent;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * What the "Đã mở khóa di sản" screen (P17) needs. Built from the {@code POST /visits} response only:
 * heritage ids and names, stamp info, a count. It never contains a position.
 */
public final class UnlockResult {

    public static final String ARG_VISIT_ID = "visitId";
    public static final String ARG_DESTINATION_ID = "destinationId";
    public static final String ARG_DESTINATION_NAME = "destinationName";
    public static final String ARG_NEW_STAMP = "newStamp";
    public static final String ARG_STAMP_ARTWORK_URL = "stampArtworkUrl";
    public static final String ARG_LANDMARK_COUNT = "landmarkCount";

    private final String visitId;
    private final String destinationId;
    private final String destinationName;
    private final boolean newStamp;
    private final String stampArtworkUrl;
    private final int landmarkCount;

    public UnlockResult(@NonNull String visitId, @NonNull String destinationId, @NonNull String destinationName,
                        boolean newStamp, @Nullable String stampArtworkUrl, int landmarkCount) {
        this.visitId = visitId;
        this.destinationId = destinationId;
        this.destinationName = destinationName;
        this.newStamp = newStamp;
        this.stampArtworkUrl = stampArtworkUrl;
        this.landmarkCount = landmarkCount;
    }

    @NonNull
    public String getVisitId() {
        return visitId;
    }

    @NonNull
    public String getDestinationId() {
        return destinationId;
    }

    @NonNull
    public String getDestinationName() {
        return destinationName;
    }

    public boolean isNewStamp() {
        return newStamp;
    }

    @Nullable
    public String getStampArtworkUrl() {
        return stampArtworkUrl;
    }

    public int getLandmarkCount() {
        return landmarkCount;
    }

    @NonNull
    public Bundle toBundle() {
        Bundle bundle = new Bundle();
        bundle.putString(ARG_VISIT_ID, visitId);
        bundle.putString(ARG_DESTINATION_ID, destinationId);
        bundle.putString(ARG_DESTINATION_NAME, destinationName);
        bundle.putBoolean(ARG_NEW_STAMP, newStamp);
        bundle.putString(ARG_STAMP_ARTWORK_URL, stampArtworkUrl);
        bundle.putInt(ARG_LANDMARK_COUNT, landmarkCount);
        return bundle;
    }

    /** Result carried by a notification tap, or null when the intent has none. */
    @Nullable
    public static UnlockResult fromIntent(@Nullable Intent intent) {
        if (intent == null || !intent.hasExtra(ARG_VISIT_ID) || !intent.hasExtra(ARG_DESTINATION_ID)) {
            return null;
        }
        String visitId = intent.getStringExtra(ARG_VISIT_ID);
        String destinationId = intent.getStringExtra(ARG_DESTINATION_ID);
        if (visitId == null || destinationId == null) {
            return null;
        }
        String name = intent.getStringExtra(ARG_DESTINATION_NAME);
        return new UnlockResult(visitId, destinationId, name == null ? "" : name,
                intent.getBooleanExtra(ARG_NEW_STAMP, false),
                intent.getStringExtra(ARG_STAMP_ARTWORK_URL),
                intent.getIntExtra(ARG_LANDMARK_COUNT, 0));
    }
}

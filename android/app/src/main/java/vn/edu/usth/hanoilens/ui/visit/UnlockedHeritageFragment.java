package vn.edu.usth.hanoilens.ui.visit;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentUnlockedHeritageBinding;
import vn.edu.usth.hanoilens.location.UnlockResult;
import vn.edu.usth.hanoilens.ui.ai.LandmarkInfoFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.util.StampArtworkResolver;

/**
 * P17 "Đã mở khóa di sản" (Figma v3 2111:174): shown automatically once arrival unlocks a heritage
 * OR once camera auto-recognition unlocks a landmark. Reuses the warm celebration layout and tilted
 * animated stamp card for both heritage and landmark unlocks.
 */
public class UnlockedHeritageFragment extends BaseFragment<FragmentUnlockedHeritageBinding> {

    public static final String ARG_LANDMARK_ID = "landmarkId";
    public static final String ARG_LANDMARK_NAME = "landmarkName";
    public static final String ARG_CONFIDENCE = "confidence";
    public static final String ARG_PHOTO_URI = "photoUri";

    private static final long STAMP_ANIMATION_MILLIS = 600L;

    @Override
    protected FragmentUnlockedHeritageBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentUnlockedHeritageBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = requireArguments();
        String destinationId = args.getString(UnlockResult.ARG_DESTINATION_ID, "");
        String destinationName = args.getString(UnlockResult.ARG_DESTINATION_NAME, "");
        String landmarkId = args.getString(ARG_LANDMARK_ID, null);
        String landmarkName = args.getString(ARG_LANDMARK_NAME, "");
        boolean isLandmarkUnlock = landmarkId != null && !landmarkId.trim().isEmpty();

        String displayTitle = isLandmarkUnlock
                ? (landmarkName.isEmpty() ? getString(R.string.unlocked_landmark_eyebrow) : landmarkName)
                : (destinationName.isEmpty() ? getString(R.string.unlocked_eyebrow) : destinationName);
        String artworkUrl = StampArtworkResolver.resolve(
                args.getString(UnlockResult.ARG_STAMP_ARTWORK_URL),
                destinationId,
                isLandmarkUnlock ? landmarkId : null,
                displayTitle);

        getBinding().tvUnlockedTitle.setText(displayTitle);

        if (isLandmarkUnlock) {
            getBinding().tvUnlockedEyebrow.setText(R.string.unlocked_landmark_eyebrow);
            if (!destinationName.isEmpty()) {
                getBinding().tvUnlockedLandmarks.setText(
                        getString(R.string.unlocked_landmark_body_with_heritage, destinationName));
            } else {
                getBinding().tvUnlockedLandmarks.setText(R.string.unlocked_landmark_body_default);
            }
            getBinding().btnUnlockedExplore.setText(R.string.unlocked_landmark_view_info);
            getBinding().btnUnlockedLater.setText(R.string.unlocked_landmark_continue_camera);
        } else {
            getBinding().tvUnlockedEyebrow.setText(R.string.unlocked_eyebrow);
            int landmarkCount = args.getInt(UnlockResult.ARG_LANDMARK_COUNT, 0);
            if (landmarkCount > 0) {
                getBinding().tvUnlockedLandmarks.setText(getString(R.string.unlocked_body_with_landmarks, landmarkCount));
            } else {
                getBinding().tvUnlockedLandmarks.setText(R.string.unlocked_body_default);
            }
        }

        if (artworkUrl != null && !artworkUrl.isEmpty()) {
            Glide.with(getBinding().ivUnlockedStamp)
                    .load(artworkUrl)
                    .placeholder(R.drawable.illus_stamp_long_bien)
                    .error(R.drawable.illus_stamp_long_bien)
                    .into(getBinding().ivUnlockedStamp);
        } else {
            getBinding().ivUnlockedStamp.setImageResource(R.drawable.illus_stamp_long_bien);
        }
        if (savedInstanceState == null) {
            playStampAnimation();
        }

        if (isLandmarkUnlock) {
            float confidence = args.getFloat(ARG_CONFIDENCE, -1f);
            String photoUri = args.getString(ARG_PHOTO_URI, null);
            getBinding().btnUnlockedExplore.setOnClickListener(v -> {
                Bundle infoArgs = new Bundle();
                infoArgs.putString(LandmarkInfoFragment.ARG_LANDMARK_ID, landmarkId);
                infoArgs.putString(LandmarkInfoFragment.ARG_DESTINATION_ID, destinationId);
                infoArgs.putString(LandmarkInfoFragment.ARG_DESTINATION_NAME, destinationName);
                infoArgs.putFloat(LandmarkInfoFragment.ARG_CONFIDENCE, confidence);
                infoArgs.putBoolean(LandmarkInfoFragment.ARG_JUST_UNLOCKED, true);
                if (photoUri != null && !photoUri.isEmpty()) {
                    infoArgs.putString(LandmarkInfoFragment.ARG_PHOTO_URI, photoUri);
                }
                NavHostFragment.findNavController(this)
                        .navigate(R.id.action_unlocked_to_landmark_info, infoArgs);
            });
        } else {
            // "Khám phá di sản" opens P18 (on-site heritage shell) and pops P17 so Back never returns here.
            getBinding().btnUnlockedExplore.setOnClickListener(v ->
                    NavHostFragment.findNavController(this).navigate(R.id.action_unlocked_to_heritage_explore));
        }
        getBinding().btnUnlockedLater.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());
    }

    /** Stamp lands with a subtle overshoot into its tilted posture. */
    private void playStampAnimation() {
        View stamp = getBinding().cardUnlockedStamp;
        stamp.setScaleX(0.4f);
        stamp.setScaleY(0.4f);
        stamp.setAlpha(0f);
        stamp.animate()
                .scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(STAMP_ANIMATION_MILLIS)
                .setInterpolator(new OvershootInterpolator())
                .start();
    }
}

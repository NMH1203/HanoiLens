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
import vn.edu.usth.hanoilens.ui.base.BaseFragment;

/**
 * P17 "Đã mở khóa di sản" (Figma v3 2111:174): shown automatically once arrival or image recognition unlocks a heritage.
 * Displays heritage name, stamp visual, landmark stamp count, and navigates into P18 HeritageExploreFragment.
 */
public class UnlockedHeritageFragment extends BaseFragment<FragmentUnlockedHeritageBinding> {

    private static final long STAMP_ANIMATION_MILLIS = 600L;

    @Override
    protected FragmentUnlockedHeritageBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentUnlockedHeritageBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = requireArguments();
        String name = args.getString(UnlockResult.ARG_DESTINATION_NAME, "");
        String artworkUrl = args.getString(UnlockResult.ARG_STAMP_ARTWORK_URL);
        int landmarkCount = args.getInt(UnlockResult.ARG_LANDMARK_COUNT, 0);

        getBinding().tvUnlockedTitle.setText(name.isEmpty() ? getString(R.string.unlocked_eyebrow) : name);
        if (landmarkCount > 0) {
            getBinding().tvUnlockedLandmarks.setText(getString(R.string.unlocked_body_with_landmarks, landmarkCount));
        } else {
            getBinding().tvUnlockedLandmarks.setText(R.string.unlocked_body_default);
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

        // "Khám phá di sản" opens P18 (on-site heritage shell) and pops P17 so Back never returns here.
        getBinding().btnUnlockedExplore.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_unlocked_to_heritage_explore));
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

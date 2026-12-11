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
import vn.edu.usth.hanoilens.ui.explore.HeritagePreviewFragment;

/**
 * P17 "Đã mở khóa di sản": shown automatically once the arrival check returned INSIDE and the visit started.
 * It only shows what {@code POST /visits} returned (heritage name, new stamp, landmark count) and never a position.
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
        final String destinationId = args.getString(UnlockResult.ARG_DESTINATION_ID, "");
        String name = args.getString(UnlockResult.ARG_DESTINATION_NAME, "");
        boolean newStamp = args.getBoolean(UnlockResult.ARG_NEW_STAMP, false);
        String artworkUrl = args.getString(UnlockResult.ARG_STAMP_ARTWORK_URL);
        int landmarkCount = args.getInt(UnlockResult.ARG_LANDMARK_COUNT, 0);

        getBinding().tvUnlockedTitle.setText(getString(R.string.unlocked_title_format, name));
        getBinding().tvUnlockedNewStamp.setVisibility(newStamp ? View.VISIBLE : View.GONE);
        if (landmarkCount > 0) {
            getBinding().tvUnlockedLandmarks.setText(getString(R.string.unlocked_landmarks_format, landmarkCount));
            getBinding().tvUnlockedLandmarks.setVisibility(View.VISIBLE);
        }

        if (artworkUrl != null && !artworkUrl.isEmpty()) {
            Glide.with(getBinding().ivUnlockedStamp)
                    .load(artworkUrl)
                    .placeholder(R.drawable.ic_check)
                    .error(R.drawable.ic_check)
                    .into(getBinding().ivUnlockedStamp);
        } else {
            getBinding().ivUnlockedStamp.setImageResource(R.drawable.ic_check);
        }
        if (savedInstanceState == null) {
            playStampAnimation();
        }

        // P18 (heritage page on site) is a later task; the heritage preview is the closest page for now.
        getBinding().btnUnlockedExplore.setOnClickListener(v -> {
            Bundle target = new Bundle();
            target.putString(HeritagePreviewFragment.ARG_DESTINATION_ID, destinationId);
            NavHostFragment.findNavController(this).navigate(R.id.action_unlocked_to_heritage_preview, target);
        });
        getBinding().btnUnlockedLater.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());
    }

    /** "Animation đóng tem": the stamp lands with a small overshoot. */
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

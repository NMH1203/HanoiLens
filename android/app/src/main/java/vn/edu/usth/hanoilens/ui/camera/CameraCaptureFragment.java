package vn.edu.usth.hanoilens.ui.camera;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentCameraCaptureBinding;
import vn.edu.usth.hanoilens.ui.ai.LandmarkRecognitionFragment;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * Camera entry screen (P21) wired with landmark recognition launch into P23 ({@link LandmarkRecognitionFragment}) (T37).
 */
public class CameraCaptureFragment extends BaseFragment<FragmentCameraCaptureBinding> {

    private String activeVisitId;
    private String activeDestinationId;
    private String activeDestinationName = "";

    @Override
    protected FragmentCameraCaptureBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentCameraCaptureBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Fragment parent = getParentFragment();
        if (parent instanceof HeritageExploreFragment) {
            VisitViewModel visitVm = new ViewModelProvider(parent).get(VisitViewModel.class);
            visitVm.getVisit().observe(getViewLifecycleOwner(), this::bindActiveVisit);
        }

        getBinding().btnCameraRecognize.setOnClickListener(v -> launchRecognition());
        getBinding().etCameraPhotoId.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                launchRecognition();
                return true;
            }
            return false;
        });
    }

    private void bindActiveVisit(@Nullable VisitDetailDto visit) {
        if (visit == null) return;
        activeVisitId = visit.getId();
        if (visit.getDestination() != null) {
            activeDestinationId = visit.getDestination().getId();
            activeDestinationName = visit.getDestination().getName() == null
                    ? "" : visit.getDestination().getName();
        }
    }

    private void launchRecognition() {
        String photoId = getBinding().etCameraPhotoId.getText() == null
                ? "" : getBinding().etCameraPhotoId.getText().toString().trim();
        if (photoId.isEmpty()) {
            getBinding().tilCameraPhotoId.setError(
                    getString(R.string.ai_camera_photo_id_required));
            return;
        }
        getBinding().tilCameraPhotoId.setError(null);

        Bundle args = new Bundle();
        args.putString(LandmarkRecognitionFragment.ARG_PHOTO_ID, photoId);
        if (activeVisitId != null) {
            args.putString(LandmarkRecognitionFragment.ARG_VISIT_ID, activeVisitId);
        }
        if (activeDestinationId != null) {
            args.putString(LandmarkRecognitionFragment.ARG_DESTINATION_ID, activeDestinationId);
        }
        args.putString(LandmarkRecognitionFragment.ARG_DESTINATION_NAME, activeDestinationName);
        NavHostFragment.findNavController(this).navigate(R.id.nav_landmark_recognition, args);
    }
}

package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import com.bumptech.glide.Glide;
import com.google.android.material.chip.Chip;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.RecapDto;
import vn.edu.usth.hanoilens.databinding.FragmentAutoAlbumBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.JournalViewModel;

/** P38 Album tự động (Figma v3 2120:1483): Polaroid collage preview from RecapView + save as album. */
public class AutoAlbumFragment extends BaseFragment<FragmentAutoAlbumBinding> {

    public static final String ARG_RECAP_ID = "recapId";

    private JournalViewModel viewModel;
    @Nullable private String initialRecapId;
    @Nullable private RecapDto currentRecap;

    @Override
    protected FragmentAutoAlbumBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentAutoAlbumBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        initialRecapId = getArguments() == null ? null : getArguments().getString(ARG_RECAP_ID);
        viewModel = new ViewModelProvider(this).get(JournalViewModel.class);

        getBinding().includeAutoAlbumTopBar.getRoot().setTitle(R.string.auto_album_title);
        getBinding().includeAutoAlbumTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        View.OnClickListener openPrivacy = v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_privacy);
        getBinding().cardAutoAlbumPrivacy.setOnClickListener(openPrivacy);
        getBinding().btnAutoAlbumPrivacy.setOnClickListener(openPrivacy);
        getBinding().btnAutoAlbumSave.setOnClickListener(v -> {
            Bundle args = new Bundle();
            if (currentRecap != null) {
                if (currentRecap.getDestination() != null && currentRecap.getDestination().getId() != null) {
                    args.putString(CreateAlbumFragment.ARG_PRESELECT_DESTINATION_ID,
                            currentRecap.getDestination().getId());
                }
                String title = currentRecap.getTitle();
                if ((title == null || title.trim().isEmpty()) && currentRecap.getDestination() != null) {
                    title = currentRecap.getDestination().getName();
                }
                if (title != null && !title.trim().isEmpty()) {
                    args.putString(CreateAlbumFragment.ARG_PRESELECT_TITLE, title.trim());
                }
            }
            NavHostFragment.findNavController(this).navigate(R.id.nav_create_album, args);
        });

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressAutoAlbum.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getRecaps().observe(getViewLifecycleOwner(), this::bindRecaps);

        viewModel.loadJournal();
    }

    private void bindRecaps(@Nullable List<RecapDto> recaps) {
        getBinding().chipGroupAutoRecaps.removeAllViews();
        if (recaps == null || recaps.isEmpty()) {
            getBinding().contentAutoAlbum.setVisibility(View.GONE);
            getBinding().tvAutoAlbumEmpty.setVisibility(View.VISIBLE);
            return;
        }
        getBinding().contentAutoAlbum.setVisibility(View.VISIBLE);
        getBinding().tvAutoAlbumEmpty.setVisibility(View.GONE);

        RecapDto initial = recaps.get(0);
        for (RecapDto r : recaps) {
            if (initialRecapId != null && initialRecapId.equals(r.getId())) {
                initial = r;
                break;
            }
        }

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (RecapDto r : recaps) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_filter_chip, getBinding().chipGroupAutoRecaps, false);
            chip.setId(View.generateViewId());
            String label = r.getDestination() != null && r.getDestination().getName() != null
                    ? r.getDestination().getName()
                    : (r.getTitle() != null ? r.getTitle() : getString(R.string.auto_album_title));
            chip.setText(label);
            chip.setChecked(r == initial);
            chip.setChipIconVisible(!chip.isChecked());
            chip.setOnClickListener(v -> {
                for (int i = 0; i < getBinding().chipGroupAutoRecaps.getChildCount(); i++) {
                    View child = getBinding().chipGroupAutoRecaps.getChildAt(i);
                    if (child instanceof Chip) {
                        ((Chip) child).setChipIconVisible(!((Chip) child).isChecked());
                    }
                }
                showRecap(r);
            });
            getBinding().chipGroupAutoRecaps.addView(chip);
        }
        showRecap(initial);
    }

    private void showRecap(RecapDto recap) {
        currentRecap = recap;
        String title = recap.getTitle();
        if (title == null || title.isEmpty()) {
            title = recap.getDestination() != null
                    ? recap.getDestination().getName()
                    : getString(R.string.auto_album_title);
        }
        getBinding().tvAutoAlbumTitle.setText(title);

        String date = JournalFormat.shortDate(recap.getCreatedAt());
        String badge = getString(R.string.auto_album_badge);
        getBinding().tvAutoAlbumBadge.setText(date.isEmpty() ? badge : badge + " " + date);

        int count = recap.getPhotoCount();
        getBinding().tvAutoAlbumDesc.setText(count > 0
                ? getString(R.string.auto_album_summary_format, count, title)
                : getString(R.string.auto_album_desc));

        List<RecapDto.RecapPhoto> photos = recap.getPhotos();
        loadPhoto(getBinding().ivAutoPhotoCenter, photos.size() > 0 ? photos.get(0).getImageUrl() : null);
        loadPhoto(getBinding().ivAutoPhotoLeft, photos.size() > 1 ? photos.get(1).getImageUrl() : null);
        loadPhoto(getBinding().ivAutoPhotoRight, photos.size() > 2 ? photos.get(2).getImageUrl() : null);
    }

    private void loadPhoto(ImageView iv, @Nullable String url) {
        if (url != null && !url.isEmpty()) {
            Glide.with(iv)
                    .load(url)
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(iv);
        } else {
            iv.setImageResource(R.drawable.bg_cover_placeholder);
        }
    }
}

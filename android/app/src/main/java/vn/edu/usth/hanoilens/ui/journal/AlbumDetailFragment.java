package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.AlbumDto;
import vn.edu.usth.hanoilens.databinding.FragmentAlbumDetailBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.JournalViewModel;

/** P37 Xem Album (Figma v3 2120:1435): status/layout pills, grouped heritage photo sections, edit & export. */
public class AlbumDetailFragment extends BaseFragment<FragmentAlbumDetailBinding> {

    public static final String ARG_ALBUM_ID = "albumId";
    private static final long POLL_INTERVAL_MS = 1500L;
    private static final int MAX_POLL_ATTEMPTS = 12;

    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private int pollAttempts = 0;
    private JournalViewModel viewModel;
    private String albumId;

    private final Runnable pollRunnable = () -> {
        if (getView() != null && isAdded() && albumId != null) {
            viewModel.refreshAlbumQuietly(albumId);
        }
    };

    @Override
    protected FragmentAlbumDetailBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentAlbumDetailBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        albumId = getArguments() == null ? null : getArguments().getString(ARG_ALBUM_ID);
        if (albumId == null) {
            NavHostFragment.findNavController(this).popBackStack();
            return;
        }
        viewModel = new ViewModelProvider(this).get(JournalViewModel.class);

        getBinding().includeAlbumDetailTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());
        getBinding().btnAlbumEdit.setOnClickListener(v -> showEditMenu());
        getBinding().btnAlbumExport.setOnClickListener(v -> showExportDialog());

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading ->
                getBinding().progressAlbumDetail.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), err -> {
            boolean has = err != null && !err.isEmpty();
            getBinding().tvAlbumDetailError.setText(err);
            getBinding().tvAlbumDetailError.setVisibility(has ? View.VISIBLE : View.GONE);
        });
        viewModel.getAlbumDetail().observe(getViewLifecycleOwner(), this::bindAlbum);
        viewModel.getSnackbarMessage().observe(getViewLifecycleOwner(), event -> {
            String msg = event == null ? null : event.getContentIfNotHandled();
            if (msg != null && getView() != null) {
                Snackbar.make(getView(), msg, Snackbar.LENGTH_LONG).show();
            }
        });
        viewModel.getAlbumDeleted().observe(getViewLifecycleOwner(), event -> {
            if (event != null && Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                NavHostFragment.findNavController(this).popBackStack();
            }
        });

        viewModel.loadAlbum(albumId);
    }

    @Override
    public void onDestroyView() {
        pollHandler.removeCallbacks(pollRunnable);
        super.onDestroyView();
    }

    private void bindAlbum(@Nullable AlbumDto album) {
        if (album == null) return;
        pollHandler.removeCallbacks(pollRunnable);
        if (!album.isReady() && !album.isFailed() && pollAttempts < MAX_POLL_ATTEMPTS) {
            pollAttempts++;
            pollHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS);
        }
        getBinding().includeAlbumDetailTopBar.getRoot().setTitle(album.getTitle());
        JournalFormat.bindProcessingStatus(getBinding().tvAlbumDetailStatus, album.getStatus());

        String kind = album.isJourney()
                ? getString(R.string.album_kind_journey) : getString(R.string.album_kind_destination);
        String layout = JournalFormat.layoutLabel(requireContext(), album.getLayout());
        getBinding().tvAlbumDetailKind.setText(kind + " · " + layout);

        int heritageCount = Math.max(1, album.getSections().size());
        getBinding().tvAlbumDetailMeta.setText(
                getString(R.string.album_detail_meta, heritageCount, album.getPhotoCount()));

        // B5: only JOURNEY albums can be edited/deleted; DESTINATION auto-albums are read-only.
        getBinding().btnAlbumEdit.setVisibility(album.isJourney() ? View.VISIBLE : View.GONE);

        renderSections(album);
    }

    private void renderSections(AlbumDto album) {
        getBinding().containerAlbumSections.removeAllViews();
        List<AlbumDto.Section> sections = album.getSections();
        if (!sections.isEmpty()) {
            for (AlbumDto.Section section : sections) {
                String name = section.getDestination() != null && section.getDestination().getName() != null
                        ? section.getDestination().getName() : album.getTitle();
                String date = JournalFormat.shortDate(section.getCapturedAt());
                List<JournalPhotoAdapter.PhotoTile> tiles = new ArrayList<>();
                for (AlbumDto.SectionPhoto p : section.getPhotos()) {
                    tiles.add(new JournalPhotoAdapter.PhotoTile(p.getPhotoId(), null, p.getImageUrl()));
                }
                addSectionView(name, date, tiles);
            }
        } else if (!album.getPhotos().isEmpty()) {
            List<JournalPhotoAdapter.PhotoTile> tiles = new ArrayList<>();
            for (AlbumDto.PhotoSummary p : album.getPhotos()) {
                tiles.add(new JournalPhotoAdapter.PhotoTile(p.getId(), null, p.getThumbnailUrl()));
            }
            addSectionView(album.getTitle(), JournalFormat.shortDate(album.getCreatedAt()), tiles);
        }
    }

    private void addSectionView(String title, String date, List<JournalPhotoAdapter.PhotoTile> tiles) {
        float density = getResources().getDisplayMetrics().density;
        LinearLayout header = new LinearLayout(requireContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Math.round(8 * density);
        header.setLayoutParams(hlp);

        TextView titleTv = new TextView(requireContext());
        titleTv.setText("●  " + title);
        titleTv.setTextAppearance(R.style.TextAppearance_HanoiLens_TitleS);
        titleTv.setTextColor(ContextCompat.getColor(requireContext(), R.color.on_surface));
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(titleTv);

        if (!date.isEmpty()) {
            TextView dateTv = new TextView(requireContext());
            dateTv.setText(date);
            dateTv.setTextAppearance(R.style.TextAppearance_HanoiLens_BodyS);
            dateTv.setTextColor(ContextCompat.getColor(requireContext(), R.color.on_surface_variant));
            header.addView(dateTv);
        }
        getBinding().containerAlbumSections.addView(header);

        RecyclerView rv = new RecyclerView(requireContext());
        rv.setNestedScrollingEnabled(false);
        rv.setLayoutManager(new GridLayoutManager(requireContext(), 3));
        JournalPhotoAdapter adapter = new JournalPhotoAdapter(false, null);
        rv.setAdapter(adapter);
        adapter.submitList(tiles);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = Math.round(20 * density);
        rv.setLayoutParams(rlp);
        getBinding().containerAlbumSections.addView(rv);
    }

    private void showEditMenu() {
        CharSequence[] options = {
                getString(R.string.album_rename_title),
                getString(R.string.album_action_delete)
        };
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.album_action_edit)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        showRenameDialog();
                    } else {
                        showDeleteDialog();
                    }
                })
                .show();
    }

    private void showRenameDialog() {
        AlbumDto current = viewModel.getAlbumDetail().getValue();
        EditText input = new EditText(requireContext());
        if (current != null && current.getTitle() != null) {
            input.setText(current.getTitle());
        }
        int pad = getResources().getDimensionPixelSize(R.dimen.space_5);
        input.setPadding(pad, pad, pad, pad);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.album_rename_title)
                .setView(input)
                .setPositiveButton(R.string.album_rename_save, (d, w) -> {
                    String next = input.getText().toString().trim();
                    if (!next.isEmpty()) {
                        viewModel.renameAlbum(albumId, next);
                    }
                })
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    private void showDeleteDialog() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.album_delete_title)
                .setMessage(R.string.album_delete_body)
                .setPositiveButton(R.string.album_action_delete, (d, w) -> viewModel.deleteAlbum(albumId))
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    private void showExportDialog() {
        CharSequence[] formats = {
                getString(R.string.album_export_zip),
                getString(R.string.album_export_pdf)
        };
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.album_export_title)
                .setItems(formats, (d, which) -> viewModel.exportAlbum(albumId, which == 0 ? "JPEG_ZIP" : "PDF"))
                .show();
    }
}

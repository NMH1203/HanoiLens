package vn.edu.usth.hanoilens.ui.journal;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.AlbumDto;
import vn.edu.usth.hanoilens.data.model.RecapDto;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.model.VisitPhotoDto;
import vn.edu.usth.hanoilens.databinding.FragmentTravelJournalBinding;
import vn.edu.usth.hanoilens.databinding.ItemJournalAlbumCardBinding;
import vn.edu.usth.hanoilens.databinding.ItemJournalVisitSectionBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.viewmodel.JournalViewModel;

/** P32 Nhật ký (Figma v3 2113:480): privacy banner, automatic & user albums, and visit photo grids. */
public class TravelJournalFragment extends BaseFragment<FragmentTravelJournalBinding> {

    private JournalViewModel viewModel;

    @Override
    protected FragmentTravelJournalBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentTravelJournalBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(JournalViewModel.class);

        getBinding().btnJournalProfile.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_profile));
        getBinding().btnJournalCreateAlbum.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_create_album));
        getBinding().btnJournalRetry.setOnClickListener(v -> viewModel.loadJournal());
        getBinding().btnJournalExplore.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.nav_explore));

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            getBinding().progressJournal.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE);
            renderAll();
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), err -> {
            boolean has = err != null && !err.isEmpty();
            getBinding().tvJournalError.setText(err);
            getBinding().cardJournalError.setVisibility(has ? View.VISIBLE : View.GONE);
            renderAll();
        });
        viewModel.getAlbums().observe(getViewLifecycleOwner(), albums -> renderAll());
        viewModel.getRecaps().observe(getViewLifecycleOwner(), recaps -> renderAll());
        viewModel.getVisits().observe(getViewLifecycleOwner(), visits -> renderAll());
        viewModel.getVisitPhotos().observe(getViewLifecycleOwner(), photos -> renderVisits());

        viewModel.loadJournal();
    }

    private void renderAll() {
        if (getView() == null) return;
        renderAlbums();
        renderVisits();

        List<AlbumDto> albums = viewModel.getAlbums().getValue();
        List<RecapDto> recaps = viewModel.getRecaps().getValue();
        List<VisitDto> visits = viewModel.getVisits().getValue();
        boolean hasAlbums = (albums != null && !albums.isEmpty()) || (recaps != null && !recaps.isEmpty());
        boolean hasVisits = visits != null && !visits.isEmpty();
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        boolean hasError = viewModel.getErrorMessage().getValue() != null
                && !viewModel.getErrorMessage().getValue().isEmpty();

        boolean completelyEmpty = !hasAlbums && !hasVisits && !loading && !hasError;
        getBinding().layoutJournalEmpty.setVisibility(completelyEmpty ? View.VISIBLE : View.GONE);
        getBinding().sectionJournalAlbums.setVisibility(completelyEmpty ? View.GONE : View.VISIBLE);
        getBinding().sectionJournalVisits.setVisibility(hasVisits ? View.VISIBLE : View.GONE);
    }

    private void renderAlbums() {
        if (getView() == null) return;
        getBinding().containerJournalAlbums.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());

        List<RecapDto> recaps = viewModel.getRecaps().getValue();
        List<AlbumDto> albums = viewModel.getAlbums().getValue();
        int added = 0;

        if (recaps != null) {
            for (RecapDto recap : recaps) {
                ItemJournalAlbumCardBinding card = ItemJournalAlbumCardBinding.inflate(
                        inflater, getBinding().containerJournalAlbums, false);
                String title = recap.getTitle();
                if (title == null || title.isEmpty()) {
                    title = recap.getDestination() != null
                            ? recap.getDestination().getName()
                            : getString(R.string.auto_album_title);
                }
                card.tvAlbumTitle.setText(title);
                String date = JournalFormat.shortDate(recap.getCreatedAt());
                card.tvAlbumMeta.setText(date.isEmpty()
                        ? getString(R.string.journal_photo_count, recap.getPhotoCount())
                        : getString(R.string.journal_album_meta, recap.getPhotoCount(), date));
                JournalFormat.bindProcessingStatus(card.tvAlbumStatus, recap.getStatus());
                loadThumb(card.ivAlbumCover, recap.getCoverUrl());
                card.getRoot().setOnClickListener(v -> {
                    Bundle args = new Bundle();
                    args.putString(AutoAlbumFragment.ARG_RECAP_ID, recap.getId());
                    NavHostFragment.findNavController(this).navigate(R.id.nav_auto_album, args);
                });
                getBinding().containerJournalAlbums.addView(card.getRoot());
                added++;
            }
        }

        if (albums != null) {
            boolean hasRecaps = recaps != null && !recaps.isEmpty();
            for (AlbumDto album : albums) {
                // Avoid duplicating DESTINATION auto-albums when GET /recaps already returned them.
                if (hasRecaps && !album.isJourney()) {
                    continue;
                }
                ItemJournalAlbumCardBinding card = ItemJournalAlbumCardBinding.inflate(
                        inflater, getBinding().containerJournalAlbums, false);
                card.tvAlbumTitle.setText(album.getTitle());
                String date = JournalFormat.shortDate(album.getCreatedAt());
                card.tvAlbumMeta.setText(date.isEmpty()
                        ? getString(R.string.journal_photo_count, album.getPhotoCount())
                        : getString(R.string.journal_album_meta, album.getPhotoCount(), date));
                JournalFormat.bindProcessingStatus(card.tvAlbumStatus, album.getStatus());
                loadThumb(card.ivAlbumCover, album.getCoverUrl());
                card.getRoot().setOnClickListener(v -> {
                    Bundle args = new Bundle();
                    args.putString(AlbumDetailFragment.ARG_ALBUM_ID, album.getId());
                    NavHostFragment.findNavController(this).navigate(R.id.nav_album_detail, args);
                });
                getBinding().containerJournalAlbums.addView(card.getRoot());
                added++;
            }
        }

        getBinding().tvJournalAlbumsEmpty.setVisibility(added == 0 ? View.VISIBLE : View.GONE);
    }

    private void renderVisits() {
        if (getView() == null) return;
        getBinding().containerJournalVisits.removeAllViews();
        List<VisitDto> visits = viewModel.getVisits().getValue();
        if (visits == null || visits.isEmpty()) return;

        Map<String, List<VisitPhotoDto>> photoMap = viewModel.getVisitPhotos().getValue();
        LayoutInflater inflater = LayoutInflater.from(requireContext());

        for (VisitDto visit : visits) {
            ItemJournalVisitSectionBinding item = ItemJournalVisitSectionBinding.inflate(
                    inflater, getBinding().containerJournalVisits, false);
            String destName = visit.getDestination() != null && visit.getDestination().getName() != null
                    ? visit.getDestination().getName() : getString(R.string.nav_explore);
            item.tvVisitHeritageName.setText(destName);

            List<VisitPhotoDto> photos = photoMap != null && photoMap.containsKey(visit.getId())
                    ? photoMap.get(visit.getId()) : null;
            int displayCount = photos != null ? photos.size() : visit.getPhotoCount();
            String date = JournalFormat.shortDate(visit.getStartedAt());
            String countStr = getString(R.string.journal_photo_count, displayCount);
            item.tvVisitSub.setText(date.isEmpty() ? countStr : countStr + " · " + date);
            JournalFormat.bindVisitStatus(item.tvVisitStatusPill, visit.getStatus());

            View.OnClickListener openVisit = v -> {
                Bundle args = new Bundle();
                args.putString(VisitDetailFragment.ARG_VISIT_ID, visit.getId());
                NavHostFragment.findNavController(this).navigate(R.id.nav_visit_detail, args);
            };
            item.rowVisitHeader.setOnClickListener(openVisit);

            if (photos != null && !photos.isEmpty()) {
                List<JournalPhotoAdapter.PhotoTile> tiles = new ArrayList<>();
                int max = Math.min(6, photos.size());
                for (int i = 0; i < max; i++) {
                    VisitPhotoDto p = photos.get(i);
                    tiles.add(new JournalPhotoAdapter.PhotoTile(p.getId(), visit.getId(), p.getDisplayUrl()));
                }
                JournalPhotoAdapter adapter = new JournalPhotoAdapter(false, tile -> openVisit.onClick(item.getRoot()));
                item.rvVisitPreviewPhotos.setLayoutManager(new GridLayoutManager(requireContext(), 3));
                item.rvVisitPreviewPhotos.setAdapter(adapter);
                adapter.submitList(tiles);
                item.rvVisitPreviewPhotos.setVisibility(View.VISIBLE);
            } else {
                item.rvVisitPreviewPhotos.setVisibility(View.GONE);
            }

            getBinding().containerJournalVisits.addView(item.getRoot());
        }
    }

    private void loadThumb(android.widget.ImageView target, @Nullable String url) {
        if (url != null && !url.isEmpty()) {
            Glide.with(target)
                    .load(url)
                    .placeholder(R.drawable.bg_cover_placeholder)
                    .centerCrop()
                    .into(target);
        } else {
            target.setImageResource(R.drawable.bg_cover_placeholder);
        }
    }
}

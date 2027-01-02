package vn.edu.usth.hanoilens.ui.journal;

import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.VisitDto;
import vn.edu.usth.hanoilens.data.model.VisitPhotoDto;
import vn.edu.usth.hanoilens.data.repository.CameraMediaRepository;
import vn.edu.usth.hanoilens.databinding.FragmentCreateAlbumBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.journal.AlbumStylePreviewAdapter.AlbumStyle;
import vn.edu.usth.hanoilens.viewmodel.JournalViewModel;

/**
 * P36 -> P36b 2-step Album Builder (Figma v3 Section 02d):
 * Step 1: Select photos from visits and/or import photos from the phone gallery.
 * Step 2: Swipe left/right across 4 built-in visual styles (Heritage, Polaroid, 35mm Film, Roll)
 *         and save to the backend journal or export the styled card to the device gallery.
 */
public class CreateAlbumFragment extends BaseFragment<FragmentCreateAlbumBinding> {

    public static final String ARG_PRESELECT_VISIT_ID = "preselectVisitId";
    public static final String ARG_PRESELECT_DESTINATION_ID = "preselectDestinationId";
    public static final String ARG_PRESELECT_TITLE = "preselectTitle";

    private static final int MAX_PHOTOS = 50;
    private static final String FILTER_ALL = "__ALL__";
    private static final String FILTER_DEVICE = "__DEVICE__";

    private static final class SelectedPhoto {
        final String id;
        @Nullable final String visitId;
        final String uri;
        final boolean fromDevice;

        SelectedPhoto(String id, @Nullable String visitId, String uri, boolean fromDevice) {
            this.id = id;
            this.visitId = visitId;
            this.uri = uri;
            this.fromDevice = fromDevice;
        }
    }

    private JournalViewModel viewModel;
    private JournalPhotoAdapter photoAdapter;
    private AlbumStylePreviewAdapter stylePreviewAdapter;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable private String preselectVisitId;
    @Nullable private String preselectDestinationId;
    private String albumTitle = "";
    private String selectedPrecision = "DESTINATION";
    private String activeFilter = FILTER_ALL;
    private int currentStyleIndex = 0;
    private boolean inPreviewStep = false;
    private boolean savingInFlight = false;

    private final List<VisitDto> loadedVisits = new ArrayList<>();
    private final List<SelectedPhoto> importedDevicePhotos = new ArrayList<>();
    private final Map<String, SelectedPhoto> selectedPhotos = new LinkedHashMap<>();

    private final ActivityResultLauncher<String> galleryPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetMultipleContents(), uris -> {
                if (uris == null || uris.isEmpty() || getView() == null || !isAdded()) {
                    return;
                }
                for (Uri uri : uris) {
                    if (uri == null) continue;
                    String uriStr = uri.toString();
                    boolean exists = false;
                    for (SelectedPhoto existing : importedDevicePhotos) {
                        if (uriStr.equals(existing.uri)) {
                            exists = true;
                            break;
                        }
                    }
                    if (exists) continue;
                    String localId = "device-" + UUID.randomUUID();
                    SelectedPhoto item = new SelectedPhoto(localId, null, uriStr, true);
                    importedDevicePhotos.add(0, item);
                    if (selectedPhotos.size() < MAX_PHOTOS) {
                        selectedPhotos.put(localId, item);
                    }
                }
                rebuildFilterChips();
                renderPhotoGrid();
                updateSelectionSummary();
            });

    @Override
    protected FragmentCreateAlbumBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentCreateAlbumBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getArguments() != null) {
            preselectVisitId = getArguments().getString(ARG_PRESELECT_VISIT_ID);
            preselectDestinationId = getArguments().getString(ARG_PRESELECT_DESTINATION_ID);
            String preselectTitle = getArguments().getString(ARG_PRESELECT_TITLE);
            if (preselectTitle != null && !preselectTitle.trim().isEmpty()) {
                albumTitle = preselectTitle.trim();
            }
        }
        viewModel = new ViewModelProvider(this).get(JournalViewModel.class);

        getBinding().includeCreateAlbumTopBar.getRoot().setNavigationOnClickListener(v -> {
            if (inPreviewStep) {
                showPickPhotosStep();
            } else {
                NavHostFragment.findNavController(this).popBackStack();
            }
        });

        setupStep1Grid();
        setupStep2Carousel();
        observeViewModel();

        showPickPhotosStep();
        updateSelectionSummary();
        viewModel.loadJournal();
    }

    @Override
    public void onDestroyView() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        ioExecutor.shutdown();
        super.onDestroy();
    }

    private void setupStep1Grid() {
        photoAdapter = new JournalPhotoAdapter(true, tile -> {
            if (selectedPhotos.containsKey(tile.id)) {
                selectedPhotos.remove(tile.id);
            } else if (selectedPhotos.size() < MAX_PHOTOS && tile.imageUrl != null) {
                selectedPhotos.put(tile.id, new SelectedPhoto(tile.id, tile.visitId, tile.imageUrl, tile.fromDevice));
            }
            photoAdapter.setSelectedIds(selectedPhotos.keySet());
            updateSelectionSummary();
        });
        photoAdapter.setUploadTileClickListener(this::launchDeviceGalleryPicker);

        getBinding().rvCreateAlbumPhotos.setLayoutManager(new GridLayoutManager(requireContext(), 3));
        getBinding().rvCreateAlbumPhotos.setAdapter(photoAdapter);

        getBinding().btnUploadDevicePill.setOnClickListener(v -> launchDeviceGalleryPicker());
        getBinding().btnGoToPreview.setOnClickListener(v -> {
            if (selectedPhotos.isEmpty()) {
                Snackbar.make(requireView(), R.string.album_create_need_photos, Snackbar.LENGTH_SHORT).show();
                return;
            }
            showPreviewStylesStep();
        });
    }

    private void setupStep2Carousel() {
        stylePreviewAdapter = new AlbumStylePreviewAdapter();
        ViewPager2 pager = getBinding().pagerAlbumStyles;
        pager.setAdapter(stylePreviewAdapter);
        pager.setOffscreenPageLimit(3);
        if (pager.getChildCount() > 0 && pager.getChildAt(0) instanceof RecyclerView) {
            ((RecyclerView) pager.getChildAt(0)).setOverScrollMode(View.OVER_SCROLL_NEVER);
        }
        pager.setPageTransformer((page, position) -> {
            float abs = Math.min(1f, Math.abs(position));
            page.setScaleY(1f - 0.08f * abs);
            page.setScaleX(1f - 0.04f * abs);
            page.setAlpha(1f - 0.38f * abs);
        });
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                currentStyleIndex = position;
                renderActiveStyleMeta();
            }
        });

        getBinding().cardPreviewTitleEdit.setOnClickListener(v -> showEditTitleDialog());
        getBinding().rowPreviewPrecision.setOnClickListener(v -> showPrecisionDialog());
        getBinding().btnBackPickPhotos.setOnClickListener(v -> showPickPhotosStep());
        getBinding().btnCreateAlbumSubmit.setOnClickListener(v -> saveOrExportAlbum());
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> updateBusyUi());
        viewModel.getVisits().observe(getViewLifecycleOwner(), visits -> {
            loadedVisits.clear();
            if (visits != null) {
                loadedVisits.addAll(visits);
            }
            String matched = resolvePreselectedVisitId(loadedVisits);
            if (matched != null) {
                activeFilter = matched;
            }
            for (VisitDto v : loadedVisits) {
                viewModel.loadVisitPhotos(v.getId());
            }
            rebuildFilterChips();
            renderPhotoGrid();
        });
        viewModel.getVisitPhotos().observe(getViewLifecycleOwner(), map -> {
            rebuildFilterChips();
            renderPhotoGrid();
        });
        viewModel.getCreatedAlbumId().observe(getViewLifecycleOwner(), event -> {
            String albumId = event == null ? null : event.getContentIfNotHandled();
            if (albumId != null) {
                savingInFlight = false;
                updateBusyUi();
                Bundle args = new Bundle();
                args.putString(AlbumDetailFragment.ARG_ALBUM_ID, albumId);
                NavHostFragment.findNavController(this).popBackStack();
                NavHostFragment.findNavController(this).navigate(R.id.nav_album_detail, args);
            }
        });
        viewModel.getSnackbarMessage().observe(getViewLifecycleOwner(), event -> {
            String msg = event == null ? null : event.getContentIfNotHandled();
            if (msg != null && getView() != null) {
                savingInFlight = false;
                updateBusyUi();
                Snackbar.make(getView(), msg, Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void launchDeviceGalleryPicker() {
        galleryPickerLauncher.launch("image/*");
    }

    private void showPickPhotosStep() {
        inPreviewStep = false;
        getBinding().includeCreateAlbumTopBar.getRoot().setTitle(R.string.album_create_title);
        getBinding().layoutStepPickPhotos.setVisibility(View.VISIBLE);
        getBinding().layoutStepPreviewStyles.setVisibility(View.GONE);
    }

    private void showPreviewStylesStep() {
        inPreviewStep = true;
        if (albumTitle.trim().isEmpty()) {
            albumTitle = defaultAlbumTitle();
        }
        getBinding().includeCreateAlbumTopBar.getRoot().setTitle(R.string.album_preview_title);
        getBinding().tvPreviewAlbumTitle.setText(albumTitle);
        getBinding().layoutStepPickPhotos.setVisibility(View.GONE);
        getBinding().layoutStepPreviewStyles.setVisibility(View.VISIBLE);

        refreshPreviewCarousel();
        renderActiveStyleMeta();
        renderPrecisionStrip();
    }

    private void refreshPreviewCarousel() {
        List<String> urls = new ArrayList<>();
        for (SelectedPhoto p : selectedPhotos.values()) {
            urls.add(p.uri);
        }
        VisitDto primaryVisit = findPrimarySelectedVisit();
        String destName = primaryVisit != null && primaryVisit.getDestination() != null
                ? primaryVisit.getDestination().getName()
                : "";
        String destId = primaryVisit != null && primaryVisit.getDestination() != null
                ? primaryVisit.getDestination().getId()
                : null;
        stylePreviewAdapter.updatePreviewData(albumTitle, destName == null ? "" : destName, destId, urls);
    }

    private void renderActiveStyleMeta() {
        AlbumStyle style = stylePreviewAdapter.getStyleAt(currentStyleIndex);
        int total = stylePreviewAdapter.getItemCount();
        getBinding().tvPreviewStyleCounter.setText((currentStyleIndex + 1) + " / " + total);
        getBinding().tvActiveStyleName.setText(style.nameRes);
        getBinding().tvActiveStyleDesc.setText(style.descRes);

        View[] dotViews = {
                getBinding().dotStyle0,
                getBinding().dotStyle1,
                getBinding().dotStyle2,
                getBinding().dotStyle3
        };
        float d = getResources().getDisplayMetrics().density;
        int activeColor = ContextCompat.getColor(requireContext(), R.color.primary);
        int inactiveColor = ContextCompat.getColor(requireContext(), R.color.outline_variant);
        for (int i = 0; i < dotViews.length; i++) {
            View dot = dotViews[i];
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            bg.setCornerRadius(999f);
            bg.setColor(i == currentStyleIndex ? activeColor : inactiveColor);
            dot.setBackground(bg);
            ViewGroup.LayoutParams lp = dot.getLayoutParams();
            lp.width = Math.round((i == currentStyleIndex ? 24 : 6) * d);
            lp.height = Math.round(6 * d);
            dot.setLayoutParams(lp);
        }
    }

    private void renderPrecisionStrip() {
        int labelRes = R.string.album_precision_destination;
        if ("NONE".equals(selectedPrecision)) labelRes = R.string.album_precision_none;
        else if ("DISTRICT".equals(selectedPrecision)) labelRes = R.string.album_precision_district;
        getBinding().tvPreviewPrecisionLabel.setText(
                getString(R.string.album_precision_display, getString(labelRes)));
    }

    private void rebuildFilterChips() {
        if (getView() == null) return;
        getBinding().chipGroupAlbumVisits.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());

        int totalCount = importedDevicePhotos.size() + countAllVisitPhotos();
        addFilterChip(inflater, FILTER_ALL, getString(R.string.album_filter_all, totalCount));
        if (!importedDevicePhotos.isEmpty()) {
            addFilterChip(inflater, FILTER_DEVICE,
                    getString(R.string.album_filter_device, importedDevicePhotos.size()));
        }
        Map<String, List<VisitPhotoDto>> map = viewModel.getVisitPhotos().getValue();
        for (VisitDto v : loadedVisits) {
            String name = v.getDestination() != null && v.getDestination().getName() != null
                    ? v.getDestination().getName() : getString(R.string.journal_visits_heading);
            List<VisitPhotoDto> ps = map == null ? null : map.get(v.getId());
            int cnt = ps == null ? v.getPhotoCount() : ps.size();
            String label = cnt > 0 ? name + " (" + cnt + ")" : name;
            addFilterChip(inflater, v.getId(), label);
        }
    }

    private void addFilterChip(LayoutInflater inflater, String filterKey, String label) {
        Chip chip = (Chip) inflater.inflate(R.layout.item_filter_chip, getBinding().chipGroupAlbumVisits, false);
        chip.setId(View.generateViewId());
        chip.setText(label);
        boolean selected = filterKey.equals(activeFilter);
        chip.setChecked(selected);
        chip.setChipIconVisible(!selected);
        chip.setOnClickListener(v -> {
            activeFilter = filterKey;
            rebuildFilterChips();
            renderPhotoGrid();
        });
        getBinding().chipGroupAlbumVisits.addView(chip);
    }

    private void renderPhotoGrid() {
        if (getView() == null) return;
        List<JournalPhotoAdapter.PhotoTile> tiles = new ArrayList<>();
        if (FILTER_ALL.equals(activeFilter) || FILTER_DEVICE.equals(activeFilter)) {
            for (SelectedPhoto dp : importedDevicePhotos) {
                tiles.add(new JournalPhotoAdapter.PhotoTile(dp.id, null, dp.uri, true));
            }
        }
        Map<String, List<VisitPhotoDto>> map = viewModel.getVisitPhotos().getValue();
        if (map != null && !FILTER_DEVICE.equals(activeFilter)) {
            for (VisitDto v : loadedVisits) {
                if (!FILTER_ALL.equals(activeFilter) && !v.getId().equals(activeFilter)) {
                    continue;
                }
                List<VisitPhotoDto> photos = map.get(v.getId());
                if (photos == null) continue;
                for (VisitPhotoDto p : photos) {
                    tiles.add(new JournalPhotoAdapter.PhotoTile(p.getId(), v.getId(), p.getDisplayUrl(), false));
                }
            }
        }
        photoAdapter.submitList(tiles);
        photoAdapter.setSelectedIds(selectedPhotos.keySet());
        getBinding().tvCreateAlbumNoPhotos.setVisibility(tiles.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void updateSelectionSummary() {
        if (getView() == null) return;
        int total = selectedPhotos.size();
        int deviceCount = 0;
        Set<String> distinctVisits = new LinkedHashSet<>();
        for (SelectedPhoto p : selectedPhotos.values()) {
            if (p.fromDevice) deviceCount++;
            else if (p.visitId != null) distinctVisits.add(p.visitId);
        }
        getBinding().tvCreateAlbumCount.setText(getString(R.string.album_create_selection_count, total));
        String breakdown = "";
        if (!distinctVisits.isEmpty() && deviceCount > 0) {
            breakdown = getString(R.string.album_source_summary_mixed, distinctVisits.size(), deviceCount);
        } else if (!distinctVisits.isEmpty()) {
            breakdown = getString(R.string.album_source_summary_visits, distinctVisits.size());
        } else if (deviceCount > 0) {
            breakdown = getString(R.string.album_source_summary_device, deviceCount);
        }
        getBinding().tvCreateAlbumSourceSummary.setText(breakdown);
        getBinding().btnGoToPreview.setEnabled(total > 0);
    }

    private void showEditTitleDialog() {
        EditText input = new EditText(requireContext());
        input.setText(albumTitle);
        input.setSelection(albumTitle.length());
        int pad = getResources().getDimensionPixelSize(R.dimen.space_5);
        input.setPadding(pad, pad, pad, pad);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.album_create_title_label)
                .setView(input)
                .setPositiveButton(R.string.album_rename_save, (d, w) -> {
                    String next = input.getText().toString().trim();
                    if (!next.isEmpty()) {
                        albumTitle = next;
                        getBinding().tvPreviewAlbumTitle.setText(albumTitle);
                        refreshPreviewCarousel();
                    }
                })
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    private void showPrecisionDialog() {
        final String[] codes = {"NONE", "DESTINATION", "DISTRICT"};
        CharSequence[] labels = {
                getString(R.string.album_precision_none),
                getString(R.string.album_precision_destination),
                getString(R.string.album_precision_district)
        };
        int checked = 1;
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(selectedPrecision)) checked = i;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.album_create_precision_label)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    selectedPrecision = codes[which];
                    renderPrecisionStrip();
                    d.dismiss();
                })
                .setNegativeButton(R.string.visit_flow_cancel, null)
                .show();
    }

    private void saveOrExportAlbum() {
        if (savingInFlight || selectedPhotos.isEmpty()) return;
        String finalTitle = albumTitle.trim().isEmpty() ? defaultAlbumTitle() : albumTitle.trim();
        AlbumStyle activeStyle = stylePreviewAdapter.getStyleAt(currentStyleIndex);

        List<SelectedPhoto> deviceSelected = new ArrayList<>();
        for (SelectedPhoto p : selectedPhotos.values()) {
            if (p.fromDevice) deviceSelected.add(p);
        }

        // Case 1: Only visit photos -> submit straight to Backend POST /v1/albums.
        if (deviceSelected.isEmpty()) {
            List<String> photoIds = new ArrayList<>();
            Set<String> visitIds = new LinkedHashSet<>();
            for (SelectedPhoto p : selectedPhotos.values()) {
                photoIds.add(p.id);
                if (p.visitId != null) visitIds.add(p.visitId);
            }
            savingInFlight = true;
            updateBusyUi();
            viewModel.createAlbum(finalTitle, new ArrayList<>(visitIds), photoIds,
                    activeStyle.backendLayout, selectedPrecision);
            return;
        }

        // Case 2: Has device photos + user has an ACTIVE/PAUSED visit -> upload silently & create server album.
        VisitDto openVisit = findOpenVisit();
        if (openVisit != null) {
            uploadDevicePhotosThenCreateAlbum(openVisit, finalTitle, activeStyle);
            return;
        }

        // Case 3: Device photos with no open visit -> render styled preview card directly to phone gallery.
        saveStyledPreviewCardToGallery();
    }

    private void uploadDevicePhotosThenCreateAlbum(VisitDto openVisit, String finalTitle, AlbumStyle activeStyle) {
        savingInFlight = true;
        updateBusyUi();
        if (getView() != null) {
            Snackbar.make(getView(), R.string.album_uploading_device_photos, Snackbar.LENGTH_SHORT).show();
        }
        final List<SelectedPhoto> orderedSelection = new ArrayList<>(selectedPhotos.values());
        final android.content.Context appCtx = requireContext().getApplicationContext();
        final CameraMediaRepository mediaRepo = new CameraMediaRepository(appCtx);

        ioExecutor.execute(() -> {
            List<String> resolvedPhotoIds = new ArrayList<>();
            Set<String> resolvedVisitIds = new LinkedHashSet<>();
            boolean uploadFailed = false;

            for (SelectedPhoto item : orderedSelection) {
                if (!item.fromDevice) {
                    resolvedPhotoIds.add(item.id);
                    if (item.visitId != null) resolvedVisitIds.add(item.visitId);
                    continue;
                }
                File tempFile = copyUriToTempFile(appCtx, Uri.parse(item.uri));
                if (tempFile == null) {
                    uploadFailed = true;
                    break;
                }
                CountDownLatch latch = new CountDownLatch(1);
                AtomicReference<String> readyPhotoId = new AtomicReference<>(null);
                String destId = openVisit.getDestination() == null ? null : openVisit.getDestination().getId();
                mediaRepo.sanitizeUploadAndPoll(tempFile, openVisit.getId(), destId, "DESTINATION",
                        new CameraMediaRepository.UploadProgressCallback() {
                            @Override public void onUploading(@NonNull String localId) {}
                            @Override public void onProcessing(@NonNull String photoId) {}
                            @Override public void onReady(@NonNull String photoId, @NonNull String thumbnailUrl) {
                                readyPhotoId.set(photoId);
                                latch.countDown();
                            }
                            @Override public void onProcessingTimeout(@NonNull String photoId) { latch.countDown(); }
                            @Override public void onQueuedOffline(@NonNull String localId) { latch.countDown(); }
                            @Override public void onError(@NonNull String errorCode) { latch.countDown(); }
                        });
                try {
                    latch.await(35, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                if (readyPhotoId.get() == null) {
                    uploadFailed = true;
                    break;
                }
                resolvedPhotoIds.add(readyPhotoId.get());
                resolvedVisitIds.add(openVisit.getId());
            }

            final boolean failed = uploadFailed || resolvedPhotoIds.isEmpty();
            mainHandler.post(() -> {
                if (getView() == null || !isAdded()) return;
                if (failed) {
                    savingInFlight = false;
                    updateBusyUi();
                    saveStyledPreviewCardToGallery();
                } else {
                    viewModel.createAlbum(finalTitle, new ArrayList<>(resolvedVisitIds), resolvedPhotoIds,
                            activeStyle.backendLayout, selectedPrecision);
                }
            });
        });
    }

    private void saveStyledPreviewCardToGallery() {
        ViewPager2 pager = getBinding().pagerAlbumStyles;
        View target = null;
        if (pager.getChildCount() > 0 && pager.getChildAt(0) instanceof RecyclerView) {
            RecyclerView.ViewHolder vh = ((RecyclerView) pager.getChildAt(0))
                    .findViewHolderForAdapterPosition(currentStyleIndex);
            if (vh != null) {
                target = vh.itemView.findViewById(R.id.card_style_root);
                if (target == null) target = vh.itemView;
            }
        }
        if (target == null || target.getWidth() <= 0 || target.getHeight() <= 0) {
            if (getView() != null) {
                Snackbar.make(getView(), R.string.album_save_gallery_error, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        Bitmap bitmap = Bitmap.createBitmap(target.getWidth(), target.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        target.draw(canvas);

        savingInFlight = true;
        updateBusyUi();
        final android.content.Context appCtx = requireContext().getApplicationContext();
        ioExecutor.execute(() -> {
            boolean saved = writeBitmapToGallery(appCtx, bitmap);
            bitmap.recycle();
            mainHandler.post(() -> {
                savingInFlight = false;
                if (getView() == null || !isAdded()) return;
                updateBusyUi();
                Snackbar.make(getView(),
                        saved ? R.string.album_saved_to_gallery : R.string.album_save_gallery_error,
                        Snackbar.LENGTH_LONG).show();
            });
        });
    }

    @Nullable
    private static File copyUriToTempFile(android.content.Context ctx, Uri uri) {
        File dir = new File(ctx.getFilesDir(), "pending_uploads");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File out = new File(dir, "gallery_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 6) + ".jpg");
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) return null;
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
            return out;
        } catch (Exception ignored) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            return null;
        }
    }

    private static boolean writeBitmapToGallery(android.content.Context ctx, Bitmap bitmap) {
        String filename = "HanoiLens_Album_" + System.currentTimeMillis() + ".jpg";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/HanoiLens");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri uri = ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) return false;
        try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
            if (os == null) return false;
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, os);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Images.Media.IS_PENDING, 0);
                ctx.getContentResolver().update(uri, done, null, null);
            }
            return true;
        } catch (Exception ignored) {
            ctx.getContentResolver().delete(uri, null, null);
            return false;
        }
    }

    private void updateBusyUi() {
        if (getView() == null) return;
        boolean busy = savingInFlight || Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        getBinding().progressCreateAlbum.setVisibility(busy ? View.VISIBLE : View.GONE);
        getBinding().btnCreateAlbumSubmit.setEnabled(!busy);
        getBinding().btnBackPickPhotos.setEnabled(!busy);
    }

    private int countAllVisitPhotos() {
        Map<String, List<VisitPhotoDto>> map = viewModel.getVisitPhotos().getValue();
        if (map == null) return 0;
        int sum = 0;
        for (VisitDto v : loadedVisits) {
            List<VisitPhotoDto> ps = map.get(v.getId());
            if (ps != null) sum += ps.size();
        }
        return sum;
    }

    @Nullable
    private VisitDto findOpenVisit() {
        for (VisitDto v : loadedVisits) {
            if (VisitDto.ACTIVE.equals(v.getStatus()) || VisitDto.PAUSED.equals(v.getStatus())) {
                return v;
            }
        }
        return null;
    }

    @Nullable
    private VisitDto findPrimarySelectedVisit() {
        for (SelectedPhoto p : selectedPhotos.values()) {
            if (p.visitId != null) {
                for (VisitDto v : loadedVisits) {
                    if (p.visitId.equals(v.getId())) return v;
                }
            }
        }
        return loadedVisits.isEmpty() ? null : loadedVisits.get(0);
    }

    private String defaultAlbumTitle() {
        VisitDto primary = findPrimarySelectedVisit();
        if (primary != null && primary.getDestination() != null && primary.getDestination().getName() != null) {
            return primary.getDestination().getName();
        }
        return getString(R.string.album_default_title);
    }

    @Nullable
    private String resolvePreselectedVisitId(@NonNull List<VisitDto> visits) {
        if (preselectVisitId != null && !preselectVisitId.isEmpty()) {
            for (VisitDto v : visits) {
                if (preselectVisitId.equals(v.getId())) return v.getId();
            }
        }
        if (preselectDestinationId != null && !preselectDestinationId.isEmpty()) {
            for (VisitDto v : visits) {
                if (v.getDestination() != null && preselectDestinationId.equals(v.getDestination().getId())) {
                    return v.getId();
                }
            }
        }
        return null;
    }
}

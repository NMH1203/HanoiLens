package vn.edu.usth.hanoilens.ui.ai;

import android.content.Intent;
import android.net.Uri;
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
import androidx.recyclerview.widget.LinearLayoutManager;
import com.google.android.material.chip.Chip;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.LandmarkDto;
import vn.edu.usth.hanoilens.data.model.VisitDetailDto;
import vn.edu.usth.hanoilens.databinding.FragmentHistoricalRagChatBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.explore.HeritageExploreFragment;
import vn.edu.usth.hanoilens.viewmodel.AiChatViewModel;
import vn.edu.usth.hanoilens.viewmodel.VisitViewModel;

/**
 * Shared Historical RAG AI Chat screen (T37):
 * <ul>
 *   <li><b>P11 (Heritage Preview scope)</b>: opened from {@code HeritagePreviewFragment} with
 *       {@code destinationId} only; works before visiting or unlocking any landmark.</li>
 *   <li><b>P25 (On-site Heritage tab / Landmark focus scope)</b>: embedded inside
 *       {@link HeritageExploreFragment} tab 5 or opened from {@link LandmarkInfoFragment} focused
 *       on a specific unlocked {@code landmarkId}.</li>
 * </ul>
 */
public class HistoricalRagChatFragment extends BaseFragment<FragmentHistoricalRagChatBinding> {

    public static final String ARG_DESTINATION_ID = "destinationId";
    public static final String ARG_DESTINATION_NAME = "destinationName";
    public static final String ARG_LANDMARK_ID = "landmarkId";
    public static final String ARG_LANDMARK_NAME = "landmarkName";
    public static final String ARG_EMBEDDED_IN_TAB = "embeddedInTab";
    public static final String ARG_FROM_LANDMARK_INFO = "fromLandmarkInfo";

    private AiChatViewModel chatViewModel;
    private ChatMessageAdapter messageAdapter;
    private boolean embeddedInTab;
    private boolean fromLandmarkInfo;

    private String currentDestinationName = "";
    @Nullable private String pendingInitialLandmarkId;
    @Nullable private String pendingInitialLandmarkName;
    private List<LandmarkDto> allLandmarks = new ArrayList<>();
    private Set<String> unlockedLandmarkIds;

    @NonNull
    public static HistoricalRagChatFragment newEmbeddedInstance() {
        return newEmbeddedInstance(null, null);
    }

    @NonNull
    public static HistoricalRagChatFragment newEmbeddedInstance(
            @Nullable String focusLandmarkId, @Nullable String focusLandmarkName) {
        HistoricalRagChatFragment fragment = new HistoricalRagChatFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_EMBEDDED_IN_TAB, true);
        if (focusLandmarkId != null && !focusLandmarkId.trim().isEmpty()) {
            args.putString(ARG_LANDMARK_ID, focusLandmarkId.trim());
            args.putString(ARG_LANDMARK_NAME, focusLandmarkName == null ? "" : focusLandmarkName.trim());
        }
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    protected FragmentHistoricalRagChatBinding inflateBinding(
            @NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHistoricalRagChatBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        chatViewModel = new ViewModelProvider(this).get(AiChatViewModel.class);

        Bundle args = getArguments() == null ? new Bundle() : getArguments();
        embeddedInTab = args.getBoolean(ARG_EMBEDDED_IN_TAB, false);
        fromLandmarkInfo = args.getBoolean(ARG_FROM_LANDMARK_INFO, false);

        setupTopBarAndNavigation();
        setupRecyclerAndComposer();
        observeChatState();

        if (embeddedInTab) {
            pendingInitialLandmarkId = args.getString(ARG_LANDMARK_ID, null);
            pendingInitialLandmarkName = args.getString(ARG_LANDMARK_NAME, null);
            bindOnSiteParentVisit();
        } else {
            String destinationId = args.getString(ARG_DESTINATION_ID, "");
            currentDestinationName = args.getString(ARG_DESTINATION_NAME, "");
            String landmarkId = args.getString(ARG_LANDMARK_ID, null);
            String landmarkName = args.getString(ARG_LANDMARK_NAME, null);

            getBinding().tvChatScope.setText(
                    getString(R.string.chat_scope_format, currentDestinationName));
            chatViewModel.configureScope(
                    destinationId, currentDestinationName, landmarkId, landmarkName);

            if (fromLandmarkInfo) {
                getBinding().layoutNextActions.setVisibility(View.VISIBLE);
                getBinding().btnNextVisitMap.setOnClickListener(v ->
                        NavHostFragment.findNavController(this)
                                .navigate(R.id.nav_heritage_explore));
            }
        }
    }

    private void setupTopBarAndNavigation() {
        if (embeddedInTab) {
            getBinding().includeChatTopBar.getRoot().setVisibility(View.GONE);
        } else {
            getBinding().includeChatTopBar.getRoot().setVisibility(View.VISIBLE);
            getBinding().includeChatTopBar.getRoot().setTitle(R.string.chat_title);
            getBinding().includeChatTopBar.getRoot().setNavigationOnClickListener(v ->
                    NavHostFragment.findNavController(this).popBackStack());
        }

        getBinding().btnChatOpenCamera.setOnClickListener(v -> {
            Fragment parent = getParentFragment();
            if (parent instanceof HeritageExploreFragment) {
                ((HeritageExploreFragment) parent).selectTab(HeritageExploreFragment.TAB_CAMERA);
            }
        });
    }

    private void setupRecyclerAndComposer() {
        messageAdapter = new ChatMessageAdapter(
                source -> openExternalUrl(source.getUrl()),
                retryQuestion -> chatViewModel.sendQuestion(retryQuestion));

        LinearLayoutManager layoutManager = new LinearLayoutManager(requireContext());
        layoutManager.setStackFromEnd(false);
        getBinding().rvChatMessages.setLayoutManager(layoutManager);
        getBinding().rvChatMessages.setAdapter(messageAdapter);

        getBinding().btnChatSend.setOnClickListener(v -> submitCurrentInput());
        getBinding().etChatInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCurrentInput();
                return true;
            }
            return false;
        });
    }

    private void submitCurrentInput() {
        if (getBinding().etChatInput.getText() == null) {
            return;
        }
        String text = getBinding().etChatInput.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        getBinding().etChatInput.setText("");
        chatViewModel.sendQuestion(text);
    }

    private void bindOnSiteParentVisit() {
        Fragment parent = getParentFragment();
        if (parent == null) {
            return;
        }
        VisitViewModel visitViewModel = new ViewModelProvider(parent).get(VisitViewModel.class);
        visitViewModel.getVisit().observe(getViewLifecycleOwner(), this::onVisitUpdated);
        visitViewModel.getLandmarks().observe(getViewLifecycleOwner(), landmarks -> {
            allLandmarks = landmarks == null ? new ArrayList<>() : landmarks;
            renderOnSiteUnlockedChips();
        });
    }

    private void onVisitUpdated(@Nullable VisitDetailDto visit) {
        if (visit == null || visit.getDestination() == null || getView() == null) {
            return;
        }
        String destId = visit.getDestination().getId();
        currentDestinationName = visit.getDestination().getName() == null
                ? "" : visit.getDestination().getName();
        unlockedLandmarkIds = visit.unlockedLandmarkIds();

        int unlockedCount = unlockedLandmarkIds == null ? 0 : unlockedLandmarkIds.size();
        getBinding().tvChatScope.setText(getString(
                R.string.ai_chat_scope_onsite_format, currentDestinationName, unlockedCount));
        getBinding().cardEmptyUnlocked.setVisibility(
                unlockedCount == 0 ? View.VISIBLE : View.GONE);

        String focusId = chatViewModel.getFocusedLandmarkId();
        String focusName = chatViewModel.getFocusedLandmarkName();
        if (pendingInitialLandmarkId != null && !pendingInitialLandmarkId.isEmpty()) {
            focusId = pendingInitialLandmarkId;
            focusName = pendingInitialLandmarkName;
            pendingInitialLandmarkId = null;
            pendingInitialLandmarkName = null;
        }
        chatViewModel.configureScope(
                destId,
                currentDestinationName,
                focusId,
                focusName);
        renderOnSiteUnlockedChips();
    }

    private void renderOnSiteUnlockedChips() {
        if (getView() == null || !embeddedInTab) {
            return;
        }
        getBinding().chipGroupLandmarks.removeAllViews();
        if (unlockedLandmarkIds == null || unlockedLandmarkIds.isEmpty()) {
            getBinding().scrollLandmarkChips.setVisibility(View.GONE);
            return;
        }

        List<LandmarkDto> unlockedItems = new ArrayList<>();
        for (LandmarkDto lm : allLandmarks) {
            if (unlockedLandmarkIds.contains(lm.getId())) {
                unlockedItems.add(lm);
            }
        }
        if (unlockedItems.isEmpty()) {
            getBinding().scrollLandmarkChips.setVisibility(View.GONE);
            return;
        }

        getBinding().scrollLandmarkChips.setVisibility(View.VISIBLE);
        String activeFocus = chatViewModel.getFocusedLandmarkId();

        Chip allChip = new Chip(requireContext());
        allChip.setText(R.string.ai_chat_all_heritage_chip);
        allChip.setCheckable(true);
        allChip.setChecked(activeFocus == null);
        allChip.setOnClickListener(v -> chatViewModel.setFocusedLandmark(null, null));
        getBinding().chipGroupLandmarks.addView(allChip);

        for (LandmarkDto lm : unlockedItems) {
            Chip chip = new Chip(requireContext());
            chip.setText(lm.getName());
            chip.setCheckable(true);
            chip.setChecked(lm.getId().equals(activeFocus));
            chip.setOnClickListener(v ->
                    chatViewModel.setFocusedLandmark(lm.getId(), lm.getName()));
            getBinding().chipGroupLandmarks.addView(chip);
        }
    }

    private void observeChatState() {
        chatViewModel.getMessages().observe(getViewLifecycleOwner(), list -> {
            if (getView() == null) return;
            List<AiChatViewModel.ChatMessage> safeList =
                    list == null ? new ArrayList<>() : list;
            messageAdapter.submitList(safeList);
            getBinding().layoutChatSuggestions.setVisibility(
                    safeList.isEmpty() ? View.VISIBLE : View.GONE);
            if (!safeList.isEmpty()) {
                getBinding().rvChatMessages.scrollToPosition(safeList.size() - 1);
            }
        });

        chatViewModel.getSuggestedQuestions().observe(getViewLifecycleOwner(), suggestions -> {
            if (getView() == null) return;
            getBinding().chipGroupSuggestions.removeAllViews();
            if (suggestions == null) return;
            for (String q : suggestions) {
                Chip chip = new Chip(requireContext());
                chip.setText(q);
                chip.setCheckable(false);
                chip.setOnClickListener(v -> chatViewModel.sendQuestion(q));
                getBinding().chipGroupSuggestions.addView(chip);
            }
        });

        chatViewModel.getFocusedLandmarkLabel().observe(getViewLifecycleOwner(), label -> {
            if (getView() == null) return;
            if (label == null || label.trim().isEmpty()) {
                getBinding().tvChatFocusedLandmark.setVisibility(View.GONE);
            } else {
                getBinding().tvChatFocusedLandmark.setText(
                        getString(R.string.ai_chat_scope_landmark_focus, label));
                getBinding().tvChatFocusedLandmark.setVisibility(View.VISIBLE);
            }
        });

        chatViewModel.getStatusBanner().observe(getViewLifecycleOwner(), banner -> {
            if (getView() == null) return;
            if (banner == null || banner.isEmpty()) {
                getBinding().cardChatStatus.setVisibility(View.GONE);
            } else {
                getBinding().tvChatStatus.setText(banner);
                getBinding().cardChatStatus.setVisibility(View.VISIBLE);
            }
        });

        chatViewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            if (getView() == null) return;
            updateComposerAvailability();
        });

        chatViewModel.getAiServiceUnavailable().observe(getViewLifecycleOwner(), unavailable -> {
            if (getView() == null) return;
            updateComposerAvailability();
        });
    }

    private void updateComposerAvailability() {
        boolean sending = Boolean.TRUE.equals(chatViewModel.getIsLoading().getValue());
        boolean down = Boolean.TRUE.equals(chatViewModel.getAiServiceUnavailable().getValue());
        getBinding().etChatInput.setEnabled(!sending && !down);
        getBinding().btnChatSend.setEnabled(!sending && !down);
    }

    private void openExternalUrl(@Nullable String url) {
        if (url == null || url.trim().isEmpty()) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()));
            startActivity(intent);
        } catch (Exception ignored) {
        }
    }
}

package vn.edu.usth.hanoilens.ui.explore;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import java.util.Collections;
import java.util.List;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.local.DestinationEntity;
import vn.edu.usth.hanoilens.data.model.EventDto;
import vn.edu.usth.hanoilens.databinding.FragmentSearchBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;
import vn.edu.usth.hanoilens.ui.events.EventAdapter;
import vn.edu.usth.hanoilens.ui.events.EventDetailFragment;
import vn.edu.usth.hanoilens.viewmodel.SearchViewModel;

/** P07 Search: heritage + event results from backend search; falls back to Room cache offline. */
public class SearchFragment extends BaseFragment<FragmentSearchBinding> {

    private static final long DEBOUNCE_MS = 350L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable = this::runSearch;

    private SearchViewModel viewModel;
    private DestinationAdapter adapter;
    private EventAdapter eventAdapter;

    @Override
    protected FragmentSearchBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentSearchBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(this).get(SearchViewModel.class);

        getBinding().includeSearchTopBar.getRoot().setTitle(R.string.explore_search_hint);
        getBinding().includeSearchTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        adapter = new DestinationAdapter(destination -> {
            hideKeyboard();
            Bundle args = new Bundle();
            args.putString(HeritagePreviewFragment.ARG_DESTINATION_ID, destination.getId());
            NavHostFragment.findNavController(this).navigate(R.id.action_search_to_heritage_preview, args);
        });
        getBinding().rvSearchResults.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvSearchResults.setAdapter(adapter);

        eventAdapter = new EventAdapter(event -> {
            hideKeyboard();
            Bundle args = new Bundle();
            args.putString(EventDetailFragment.ARG_EVENT_ID, event.getId());
            NavHostFragment.findNavController(this).navigate(R.id.nav_event_detail, args);
        }, 0);
        getBinding().rvSearchEvents.setLayoutManager(new LinearLayoutManager(requireContext()));
        getBinding().rvSearchEvents.setAdapter(eventAdapter);

        getBinding().edtSearchQuery.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                handler.removeCallbacks(searchRunnable);
                handler.postDelayed(searchRunnable, DEBOUNCE_MS);
            }
        });
        getBinding().edtSearchQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                handler.removeCallbacks(searchRunnable);
                runSearch();
                hideKeyboard();
                return true;
            }
            return false;
        });
        getBinding().btnSearchRetry.setOnClickListener(v -> viewModel.retry());

        setupObservers();

        // Only pop the keyboard for a fresh search, not when coming back from a preview/detail screen.
        String submitted = viewModel.getSubmittedQuery().getValue();
        if (submitted == null || submitted.isEmpty()) {
            getBinding().edtSearchQuery.requestFocus();
            InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(getBinding().edtSearchQuery, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void runSearch() {
        if (getView() == null) return;
        CharSequence text = getBinding().edtSearchQuery.getText();
        viewModel.search(text == null ? "" : text.toString());
    }

    private void setupObservers() {
        viewModel.getResults().observe(getViewLifecycleOwner(), results -> {
            adapter.submitList(results);
            renderState();
        });
        viewModel.getEventResults().observe(getViewLifecycleOwner(), events -> {
            eventAdapter.submit(events == null ? Collections.emptyList() : events);
            renderState();
        });
        viewModel.getFromCache().observe(getViewLifecycleOwner(), cached ->
                getBinding().tvSearchOffline.setVisibility(Boolean.TRUE.equals(cached) ? View.VISIBLE : View.GONE));
        viewModel.getIsLoading().observe(getViewLifecycleOwner(), loading -> {
            getBinding().progressSearchLoading.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE);
            renderState();
        });
        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> renderState());
        viewModel.getSubmittedQuery().observe(getViewLifecycleOwner(), query -> renderState());
    }

    /** Idle, empty, and error states; matching destinations and events render in their own sections. */
    private void renderState() {
        if (getView() == null) return;
        boolean loading = Boolean.TRUE.equals(viewModel.getIsLoading().getValue());
        List<DestinationEntity> results = viewModel.getResults().getValue();
        List<EventDto> events = viewModel.getEventResults().getValue();
        boolean hasDests = results != null && !results.isEmpty();
        boolean hasEvents = events != null && !events.isEmpty();
        boolean hasResults = hasDests || hasEvents;
        String query = viewModel.getSubmittedQuery().getValue();
        boolean searched = query != null && !query.isEmpty();
        String error = viewModel.getErrorMessage().getValue();
        boolean hasError = error != null && !error.isEmpty();

        getBinding().tvSearchHeritageHeading.setVisibility(hasDests ? View.VISIBLE : View.GONE);
        getBinding().rvSearchResults.setVisibility(hasDests ? View.VISIBLE : View.GONE);
        getBinding().tvSearchEventsHeading.setVisibility(hasEvents ? View.VISIBLE : View.GONE);
        getBinding().rvSearchEvents.setVisibility(hasEvents ? View.VISIBLE : View.GONE);

        if (hasResults || loading) {
            getBinding().layoutSearchState.setVisibility(View.GONE);
            return;
        }
        getBinding().layoutSearchState.setVisibility(View.VISIBLE);
        getBinding().btnSearchRetry.setVisibility(View.GONE);
        if (hasError) {
            getBinding().tvSearchStateTitle.setText(R.string.search_error_title);
            getBinding().tvSearchStateBody.setText(R.string.search_error_body);
            getBinding().btnSearchRetry.setVisibility(View.VISIBLE);
        } else if (searched) {
            getBinding().tvSearchStateTitle.setText(getString(R.string.search_empty_title, query));
            getBinding().tvSearchStateBody.setText(R.string.search_empty_body);
        } else {
            getBinding().tvSearchStateTitle.setText(R.string.search_idle_title);
            getBinding().tvSearchStateBody.setText(R.string.search_idle_body);
        }
    }

    private void hideKeyboard() {
        if (getView() == null) return;
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(getBinding().edtSearchQuery.getWindowToken(), 0);
    }

    @Override
    public void onDestroyView() {
        handler.removeCallbacks(searchRunnable);
        super.onDestroyView();
    }
}

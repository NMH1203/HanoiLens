package vn.edu.usth.hanoilens.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import vn.edu.usth.hanoilens.databinding.FragmentHeritageExplorePlaceholderBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;

/** Placeholder for heritage tabs owned by other tasks (AI chat); replaced when that task lands. */
public class ComingSoonFragment extends BaseFragment<FragmentHeritageExplorePlaceholderBinding> {

    private static final String ARG_MESSAGE = "message";

    public static ComingSoonFragment newInstance(String message) {
        ComingSoonFragment fragment = new ComingSoonFragment();
        Bundle args = new Bundle();
        args.putString(ARG_MESSAGE, message);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    protected FragmentHeritageExplorePlaceholderBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHeritageExplorePlaceholderBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = getArguments();
        getBinding().tvComingSoon.setText(args == null ? "" : args.getString(ARG_MESSAGE, ""));
    }
}

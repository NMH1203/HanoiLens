package vn.edu.usth.hanoilens.ui.ai;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.navigation.fragment.NavHostFragment;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.FragmentHistoricalRagChatBinding;
import vn.edu.usth.hanoilens.ui.base.BaseFragment;

/**
 * P11 AI chat, heritage scope. This task only provides the entry point and the scope header so the
 * "Hỏi AI về di sản này" button on the heritage preview leads somewhere; the chat (POST /ai/qa) belongs to the RAG task.
 */
public class HistoricalRagChatFragment extends BaseFragment<FragmentHistoricalRagChatBinding> {

    public static final String ARG_DESTINATION_ID = "destinationId";
    public static final String ARG_DESTINATION_NAME = "destinationName";

    @Override
    protected FragmentHistoricalRagChatBinding inflateBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentHistoricalRagChatBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        getBinding().includeChatTopBar.getRoot().setTitle(R.string.chat_title);
        getBinding().includeChatTopBar.getRoot().setNavigationOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        String name = requireArguments().getString(ARG_DESTINATION_NAME, "");
        getBinding().tvChatScope.setText(getString(R.string.chat_scope_format, name));
    }
}

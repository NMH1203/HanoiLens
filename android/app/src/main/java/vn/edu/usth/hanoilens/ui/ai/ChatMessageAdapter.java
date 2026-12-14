package vn.edu.usth.hanoilens.ui.ai;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.chip.Chip;
import java.util.ArrayList;
import java.util.List;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto.QaSourceDto;
import vn.edu.usth.hanoilens.databinding.ItemChatMessageBinding;
import vn.edu.usth.hanoilens.viewmodel.AiChatViewModel.ChatMessage;
import vn.edu.usth.hanoilens.viewmodel.AiChatViewModel.MessageType;

/**
 * RecyclerView adapter rendering user questions, AI typing indicators, cited RAG answers with
 * "Do AI tạo" attribution, and retryable failed bubbles (T37).
 */
public class ChatMessageAdapter extends RecyclerView.Adapter<ChatMessageAdapter.MessageHolder> {

    public interface OnSourceClickListener {
        void onSourceClicked(@NonNull QaSourceDto source);
    }

    public interface OnRetryClickListener {
        void onRetryClicked(@NonNull String question);
    }

    private final List<ChatMessage> items = new ArrayList<>();
    private final OnSourceClickListener sourceListener;
    private final OnRetryClickListener retryListener;

    public ChatMessageAdapter(
            @NonNull OnSourceClickListener sourceListener,
            @NonNull OnRetryClickListener retryListener) {
        this.sourceListener = sourceListener;
        this.retryListener = retryListener;
    }

    public void submitList(@NonNull List<ChatMessage> messages) {
        items.clear();
        items.addAll(messages);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public MessageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemChatMessageBinding binding = ItemChatMessageBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new MessageHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull MessageHolder holder, int position) {
        ChatMessage msg = items.get(position);
        ItemChatMessageBinding b = holder.binding;

        b.cardUserBubble.setVisibility(View.GONE);
        b.cardAiBubble.setVisibility(View.GONE);
        b.cardFailedBubble.setVisibility(View.GONE);

        if (msg.getType() == MessageType.USER) {
            b.cardUserBubble.setVisibility(View.VISIBLE);
            b.tvUserText.setText(msg.getText());
            return;
        }

        if (msg.getType() == MessageType.FAILED) {
            b.cardFailedBubble.setVisibility(View.VISIBLE);
            b.tvFailedText.setText(msg.getText());
            final String retryQ = msg.getRetryQuestion();
            b.btnRetryMessage.setVisibility(retryQ == null ? View.GONE : View.VISIBLE);
            b.btnRetryMessage.setOnClickListener(v -> {
                if (retryQ != null) {
                    retryListener.onRetryClicked(retryQ);
                }
            });
            return;
        }

        // AI_TYPING or AI_ANSWER
        b.cardAiBubble.setVisibility(View.VISIBLE);
        b.tvAiText.setText(msg.getText());

        boolean isTyping = msg.getType() == MessageType.AI_TYPING;
        b.tvAiBadge.setVisibility(!isTyping && msg.isAiGenerated() ? View.VISIBLE : View.GONE);

        b.chipGroupSources.removeAllViews();
        List<QaSourceDto> sources = msg.getSources();
        if (!isTyping && !sources.isEmpty()) {
            b.tvSourcesHeading.setVisibility(View.VISIBLE);
            b.chipGroupSources.setVisibility(View.VISIBLE);
            for (QaSourceDto src : sources) {
                Chip chip = new Chip(b.getRoot().getContext());
                chip.setText(src.getTitle());
                boolean clickableUrl = hasSafeWebUrl(src.getUrl());
                chip.setClickable(clickableUrl);
                chip.setCheckable(false);
                if (clickableUrl) {
                    chip.setOnClickListener(v -> sourceListener.onSourceClicked(src));
                }
                b.chipGroupSources.addView(chip);
            }
        } else {
            b.tvSourcesHeading.setVisibility(View.GONE);
            b.chipGroupSources.setVisibility(View.GONE);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static boolean hasSafeWebUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase();
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    static final class MessageHolder extends RecyclerView.ViewHolder {
        final ItemChatMessageBinding binding;

        MessageHolder(ItemChatMessageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}

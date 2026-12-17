package vn.edu.usth.hanoilens.ui.ai;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.net.Uri;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Date;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.QaAnswerDto;
import vn.edu.usth.hanoilens.databinding.ItemChatAiBinding;
import vn.edu.usth.hanoilens.databinding.ItemChatTypingBinding;
import vn.edu.usth.hanoilens.databinding.ItemChatUserBinding;

/** Chat rows of P11: user bubble (right), AI answer with sources / error bubble (left), typing indicator. */
public class ChatAdapter extends ListAdapter<ChatMessage, RecyclerView.ViewHolder> {

    public interface OnRetryListener {
        void onRetry(@NonNull ChatMessage error);
    }

    private static final int VIEW_USER = 0;
    private static final int VIEW_AI = 1;
    private static final int VIEW_TYPING = 2;

    private static final DiffUtil.ItemCallback<ChatMessage> DIFF = new DiffUtil.ItemCallback<ChatMessage>() {
        @Override
        public boolean areItemsTheSame(@NonNull ChatMessage oldItem, @NonNull ChatMessage newItem) {
            return oldItem.id == newItem.id;
        }

        @Override
        public boolean areContentsTheSame(@NonNull ChatMessage oldItem, @NonNull ChatMessage newItem) {
            return oldItem.type == newItem.type && oldItem.text.equals(newItem.text);
        }
    };

    private final OnRetryListener retryListener;

    public ChatAdapter(@NonNull OnRetryListener retryListener) {
        super(DIFF);
        this.retryListener = retryListener;
    }

    @Override
    public int getItemViewType(int position) {
        switch (getItem(position).type) {
            case USER: return VIEW_USER;
            case TYPING: return VIEW_TYPING;
            default: return VIEW_AI;
        }
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_USER) return new UserHolder(ItemChatUserBinding.inflate(inflater, parent, false));
        if (viewType == VIEW_TYPING) return new TypingHolder(ItemChatTypingBinding.inflate(inflater, parent, false));
        return new AiHolder(ItemChatAiBinding.inflate(inflater, parent, false), retryListener);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ChatMessage message = getItem(position);
        if (holder instanceof UserHolder) ((UserHolder) holder).bind(message);
        else if (holder instanceof AiHolder) ((AiHolder) holder).bind(message);
    }

    @Override
    public void onViewAttachedToWindow(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof TypingHolder) ((TypingHolder) holder).start();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof TypingHolder) ((TypingHolder) holder).stop();
    }

    static class UserHolder extends RecyclerView.ViewHolder {
        private final ItemChatUserBinding binding;

        UserHolder(@NonNull ItemChatUserBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull ChatMessage message) {
            binding.tvChatUserText.setText(message.text);
        }
    }

    static class AiHolder extends RecyclerView.ViewHolder {
        private final ItemChatAiBinding binding;
        private final OnRetryListener retryListener;

        AiHolder(@NonNull ItemChatAiBinding binding, @NonNull OnRetryListener retryListener) {
            super(binding.getRoot());
            this.binding = binding;
            this.retryListener = retryListener;
        }

        void bind(@NonNull ChatMessage message) {
            Context context = binding.getRoot().getContext();
            boolean error = message.type == ChatMessage.Type.ERROR;
            binding.tvChatAiText.setText(message.text);
            binding.layoutChatBubble.setBackgroundResource(error ? R.drawable.bg_chat_error : R.drawable.bg_chat_ai);
            binding.tvChatAiText.setTextColor(ContextCompat.getColor(context,
                    error ? R.color.on_error_container : R.color.on_surface));

            binding.btnChatRetry.setVisibility(error && message.retryQuestion != null ? View.VISIBLE : View.GONE);
            binding.btnChatRetry.setOnClickListener(v -> retryListener.onRetry(message));

            bindSources(context, message);

            if (message.aiGenerated) {
                String time = DateFormat.getTimeFormat(context).format(new Date(message.timeMillis));
                binding.tvChatAiFooter.setText(context.getString(R.string.chat_ai_generated_format, time));
                binding.tvChatAiFooter.setVisibility(View.VISIBLE);
            } else {
                binding.tvChatAiFooter.setVisibility(View.GONE);
            }
        }

        private void bindSources(@NonNull Context context, @NonNull ChatMessage message) {
            binding.layoutChatSourceList.removeAllViews();
            if (message.sources.isEmpty()) {
                binding.layoutChatSources.setVisibility(View.GONE);
                return;
            }
            binding.layoutChatSources.setVisibility(View.VISIBLE);
            int index = 1;
            for (QaAnswerDto.Source source : message.sources) {
                if (source == null || source.getTitle() == null || source.getTitle().trim().isEmpty()) continue;
                TextView row = new TextView(context);
                row.setText(index + ". " + source.getTitle().trim());
                row.setTextAppearance(context, com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
                String url = source.getUrl();
                boolean hasLink = url != null && !url.trim().isEmpty();
                row.setTextColor(ContextCompat.getColor(context, hasLink ? R.color.secondary : R.color.on_surface_variant));
                if (hasLink) {
                    row.setPaintFlags(row.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
                    row.setOnClickListener(v -> openUrl(context, url.trim()));
                }
                int pad = Math.round(6 * context.getResources().getDisplayMetrics().density);
                row.setPadding(0, pad, 0, pad);
                binding.layoutChatSourceList.addView(row);
                index++;
            }
            if (index == 1) binding.layoutChatSources.setVisibility(View.GONE);
        }

        private static void openUrl(@NonNull Context context, @NonNull String url) {
            try {
                context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(context, R.string.chat_open_source_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    static class TypingHolder extends RecyclerView.ViewHolder {
        private final Animator[] animators = new Animator[3];
        private final View[] dots;

        TypingHolder(@NonNull ItemChatTypingBinding binding) {
            super(binding.getRoot());
            dots = new View[]{binding.dot1, binding.dot2, binding.dot3};
        }

        void start() {
            for (int i = 0; i < dots.length; i++) {
                ObjectAnimator animator = ObjectAnimator.ofFloat(dots[i], View.ALPHA, 0.25f, 1f);
                animator.setDuration(450);
                animator.setStartDelay(i * 150L);
                animator.setRepeatCount(ObjectAnimator.INFINITE);
                animator.setRepeatMode(ObjectAnimator.REVERSE);
                animator.start();
                animators[i] = animator;
            }
        }

        void stop() {
            for (int i = 0; i < animators.length; i++) {
                if (animators[i] != null) animators[i].cancel();
                animators[i] = null;
                dots[i].setAlpha(1f);
            }
        }
    }
}

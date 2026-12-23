package vn.edu.usth.hanoilens.ui.auth;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ActivityRegisterBinding;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * P04 Registration screen (UI_DESIGN §11.4 A / T12).
 *
 * <p>Validates display name, email, password strength (>= 10 characters), and terms consent,
 * maps backend {@code 422 VALIDATION_ERROR} field details under each input (A4), and signs the
 * newly created account in automatically.
 */
public class RegisterActivity extends AppCompatActivity {

    public static final String EXTRA_RETURN_TO_CALLER =
            "vn.edu.usth.hanoilens.extra.RETURN_TO_CALLER";

    private ActivityRegisterBinding binding;
    private AuthViewModel viewModel;
    private boolean returnToCaller;

    @NonNull
    public static Intent newIntent(@NonNull Context context, boolean returnToCaller) {
        Intent intent = new Intent(context, RegisterActivity.class);
        intent.putExtra(EXTRA_RETURN_TO_CALLER, returnToCaller);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityRegisterBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        returnToCaller = getIntent().getBooleanExtra(EXTRA_RETURN_TO_CALLER, false);
        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);

        setupInputs();
        observeViewModel();
    }

    private void setupInputs() {
        binding.btnBack.setOnClickListener(v -> finish());
        binding.includeRegisterPrivacy.tvPrivacyBannerText.setText(R.string.auth_privacy_note);

        TextWatcher clearOnEdit = new SimpleTextWatcher(() -> {
            binding.tilDisplayName.setError(null);
            binding.tilEmail.setError(null);
            binding.tilPassword.setError(null);
            int neutral = ContextCompat.getColor(this, R.color.on_surface_variant);
            binding.tvLabelDisplayName.setTextColor(neutral);
            binding.tvLabelEmail.setTextColor(neutral);
            binding.tvLabelPassword.setTextColor(neutral);
            binding.cardFormError.setVisibility(View.GONE);
        });
        binding.etDisplayName.addTextChangedListener(clearOnEdit);
        binding.etEmail.addTextChangedListener(clearOnEdit);
        binding.etPassword.addTextChangedListener(clearOnEdit);

        binding.cbTerms.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                binding.tvTermsError.setVisibility(View.GONE);
            }
        });

        binding.etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                triggerRegister();
                return true;
            }
            return false;
        });

        binding.btnRegisterSubmit.setOnClickListener(v -> triggerRegister());
    }

    private void triggerRegister() {
        String displayName = binding.etDisplayName.getText() == null
                ? "" : binding.etDisplayName.getText().toString();
        String email = binding.etEmail.getText() == null
                ? "" : binding.etEmail.getText().toString();
        String password = binding.etPassword.getText() == null
                ? "" : binding.etPassword.getText().toString();
        boolean acceptedTerms = binding.cbTerms.isChecked();
        viewModel.submitRegister(displayName, email, password, acceptedTerms);
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(this, loading -> {
            boolean busy = Boolean.TRUE.equals(loading);
            binding.btnRegisterSubmit.setEnabled(!busy);
            binding.btnRegisterSubmit.setText(busy ? "" : getString(R.string.auth_register_action));
            binding.progressRegister.setVisibility(busy ? View.VISIBLE : View.GONE);
            binding.etDisplayName.setEnabled(!busy);
            binding.etEmail.setEnabled(!busy);
            binding.etPassword.setEnabled(!busy);
            binding.cbTerms.setEnabled(!busy);
        });

        viewModel.getDisplayNameError().observe(this, err -> {
            binding.tilDisplayName.setError(err);
            binding.tvLabelDisplayName.setTextColor(ContextCompat.getColor(
                    this, err == null ? R.color.on_surface_variant : R.color.error));
        });
        viewModel.getEmailError().observe(this, err -> {
            binding.tilEmail.setError(err);
            binding.tvLabelEmail.setTextColor(ContextCompat.getColor(
                    this, err == null ? R.color.on_surface_variant : R.color.error));
        });
        viewModel.getPasswordError().observe(this, err -> {
            binding.tilPassword.setError(err);
            binding.tvLabelPassword.setTextColor(ContextCompat.getColor(
                    this, err == null ? R.color.on_surface_variant : R.color.error));
        });
        viewModel.getTermsError().observe(this, err -> {
            if (err == null || err.isEmpty()) {
                binding.tvTermsError.setVisibility(View.GONE);
            } else {
                binding.tvTermsError.setText(err);
                binding.tvTermsError.setVisibility(View.VISIBLE);
            }
        });

        viewModel.getErrorMessage().observe(this, msg -> {
            if (msg == null || msg.isEmpty()) {
                binding.cardFormError.setVisibility(View.GONE);
            } else {
                binding.tvFormError.setText(msg);
                binding.cardFormError.setVisibility(View.VISIBLE);
            }
        });

        viewModel.getRegisterSuccess().observe(this, event -> {
            if (event == null) return;
            vn.edu.usth.hanoilens.data.model.UserProfileDto created = event.getContentIfNotHandled();
            if (created != null) {
                if (returnToCaller) {
                    setResult(Activity.RESULT_OK);
                    finish();
                    return;
                }
                // UI_DESIGN §11.4 P04 -> P05: newly registered users land on the 4-step Landing page.
                Intent landing = LandingActivity.newIntent(this, created.getDisplayName());
                landing.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(landing);
                finish();
            }
        });
    }

    private static final class SimpleTextWatcher implements TextWatcher {
        private final Runnable onChanged;

        SimpleTextWatcher(Runnable onChanged) {
            this.onChanged = onChanged;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            onChanged.run();
        }

        @Override
        public void afterTextChanged(Editable s) {
        }
    }
}

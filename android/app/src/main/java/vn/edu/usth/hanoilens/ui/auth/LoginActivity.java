package vn.edu.usth.hanoilens.ui.auth;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import vn.edu.usth.hanoilens.MainActivity;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ActivityLoginBinding;
import vn.edu.usth.hanoilens.viewmodel.AuthViewModel;

/**
 * P03 Login screen (UI_DESIGN §11.4 A / T12).
 *
 * <p>Supports standalone entry (navigating to {@link MainActivity} P06) as well as in-place
 * re-authentication ({@link #EXTRA_RETURN_TO_CALLER}) so session-expired recovery (A2 / P46) or
 * Profile sign-in returns the user directly to their previous screen.
 */
public class LoginActivity extends AppCompatActivity {

    public static final String EXTRA_RETURN_TO_CALLER =
            "vn.edu.usth.hanoilens.extra.RETURN_TO_CALLER";

    private ActivityLoginBinding binding;
    private AuthViewModel viewModel;
    private boolean returnToCaller;

    private final ActivityResultLauncher<Intent> registerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    completeSuccessNavigation();
                }
            });

    @NonNull
    public static Intent newIntent(@NonNull Context context, boolean returnToCaller) {
        Intent intent = new Intent(context, LoginActivity.class);
        intent.putExtra(EXTRA_RETURN_TO_CALLER, returnToCaller);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        returnToCaller = getIntent().getBooleanExtra(EXTRA_RETURN_TO_CALLER, false);
        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);

        setupInputs();
        observeViewModel();
    }

    private void setupInputs() {
        binding.btnBack.setOnClickListener(v -> finish());
        binding.includeLoginPrivacy.tvPrivacyBannerText.setText(R.string.auth_login_privacy_note);

        TextWatcher clearOnEdit = new SimpleTextWatcher(() -> {
            binding.tilEmail.setError(null);
            binding.tilPassword.setError(null);
            binding.tvLabelEmail.setTextColor(ContextCompat.getColor(this, R.color.on_surface_variant));
            binding.tvLabelPassword.setTextColor(ContextCompat.getColor(this, R.color.on_surface_variant));
            binding.cardFormError.setVisibility(View.GONE);
        });
        binding.etEmail.addTextChangedListener(clearOnEdit);
        binding.etPassword.addTextChangedListener(clearOnEdit);

        binding.etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                triggerLogin();
                return true;
            }
            return false;
        });

        binding.btnLoginSubmit.setOnClickListener(v -> triggerLogin());

        binding.btnGoRegister.setOnClickListener(v ->
                registerLauncher.launch(RegisterActivity.newIntent(this, returnToCaller)));
    }

    private void triggerLogin() {
        String email = binding.etEmail.getText() == null ? "" : binding.etEmail.getText().toString();
        String password = binding.etPassword.getText() == null ? "" : binding.etPassword.getText().toString();
        viewModel.submitLogin(email, password);
    }

    private void observeViewModel() {
        viewModel.getIsLoading().observe(this, loading -> {
            boolean busy = Boolean.TRUE.equals(loading);
            binding.btnLoginSubmit.setEnabled(!busy);
            binding.btnLoginSubmit.setText(busy ? "" : getString(vn.edu.usth.hanoilens.R.string.auth_login_action));
            binding.progressLogin.setVisibility(busy ? View.VISIBLE : View.GONE);
            binding.etEmail.setEnabled(!busy);
            binding.etPassword.setEnabled(!busy);
            binding.btnGoRegister.setEnabled(!busy);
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

        viewModel.getErrorMessage().observe(this, msg -> {
            if (msg == null || msg.isEmpty()) {
                binding.cardFormError.setVisibility(View.GONE);
            } else {
                binding.tvFormError.setText(msg);
                binding.cardFormError.setVisibility(View.VISIBLE);
            }
        });

        viewModel.getLoginSuccess().observe(this, event -> {
            if (event != null && Boolean.TRUE.equals(event.getContentIfNotHandled())) {
                completeSuccessNavigation();
            }
        });
    }

    private void completeSuccessNavigation() {
        if (returnToCaller) {
            setResult(Activity.RESULT_OK);
            finish();
            return;
        }
        Intent home = new Intent(this, MainActivity.class);
        home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(home);
        finish();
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

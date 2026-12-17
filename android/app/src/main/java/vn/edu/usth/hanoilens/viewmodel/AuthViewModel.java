package vn.edu.usth.hanoilens.viewmodel;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import java.util.Map;
import java.util.regex.Pattern;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.data.model.AuthResponseDto;
import vn.edu.usth.hanoilens.data.model.UpdateProfileRequestDto;
import vn.edu.usth.hanoilens.data.model.UserProfileDto;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.data.repository.AuthRepository.AuthError;
import vn.edu.usth.hanoilens.util.ConsumableEvent;

/**
 * MVVM ViewModel driving Login (P03), Register (P04), and authenticated Profile state (T12).
 *
 * <p>Implements UI_DESIGN §7.3 N4/N5/N8 and §7.4 A3/A4 error presentation rules:
 * <ul>
 *   <li>A3: Login failures show a single non-enumerating form message.</li>
 *   <li>A4: Registration 422 errors map {@code details[].field} directly under the matching input.</li>
 *   <li>N8: HTTP 429 rate-limit responses display the server {@code Retry-After} wait window.</li>
 * </ul>
 */
public class AuthViewModel extends BaseViewModel {

    private static final Pattern SIMPLE_EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int MIN_PASSWORD_LENGTH = 10;
    private static final int MAX_DISPLAY_NAME_LENGTH = 80;

    private final AuthRepository repository;

    private final MutableLiveData<String> displayNameError = new MutableLiveData<>(null);
    private final MutableLiveData<String> emailError = new MutableLiveData<>(null);
    private final MutableLiveData<String> passwordError = new MutableLiveData<>(null);
    private final MutableLiveData<String> termsError = new MutableLiveData<>(null);

    private final MutableLiveData<ConsumableEvent<Boolean>> loginSuccess = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<UserProfileDto>> registerSuccess = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<Boolean>> logoutSuccess = new MutableLiveData<>();
    private final MutableLiveData<ConsumableEvent<Boolean>> profileSaved = new MutableLiveData<>();
    private final MutableLiveData<UserProfileDto> currentProfile = new MutableLiveData<>(null);
    private final MutableLiveData<AuthRepository.StampStats> stampStats =
            new MutableLiveData<>(new AuthRepository.StampStats(0, 0, 0));

    public AuthViewModel(@NonNull Application application) {
        super(application);
        this.repository = new AuthRepository(application);
    }

    public boolean hasSession() {
        return repository.hasSession();
    }

    public LiveData<String> getDisplayNameError() {
        return displayNameError;
    }

    public LiveData<String> getEmailError() {
        return emailError;
    }

    public LiveData<String> getPasswordError() {
        return passwordError;
    }

    public LiveData<String> getTermsError() {
        return termsError;
    }

    public LiveData<ConsumableEvent<Boolean>> getLoginSuccess() {
        return loginSuccess;
    }

    public LiveData<ConsumableEvent<UserProfileDto>> getRegisterSuccess() {
        return registerSuccess;
    }

    public LiveData<ConsumableEvent<Boolean>> getLogoutSuccess() {
        return logoutSuccess;
    }

    public LiveData<UserProfileDto> getCurrentProfile() {
        return currentProfile;
    }

    public LiveData<AuthRepository.StampStats> getStampStats() {
        return stampStats;
    }

    public LiveData<ConsumableEvent<Boolean>> getProfileSaved() {
        return profileSaved;
    }

    public void clearErrors() {
        errorMessage.setValue(null);
        displayNameError.setValue(null);
        emailError.setValue(null);
        passwordError.setValue(null);
        termsError.setValue(null);
    }

    public void submitLogin(@Nullable String rawEmail, @Nullable String rawPassword) {
        if (Boolean.TRUE.equals(isLoading.getValue())) {
            return;
        }
        clearErrors();

        String email = rawEmail == null ? "" : rawEmail.trim();
        String password = rawPassword == null ? "" : rawPassword;

        boolean valid = true;
        if (email.isEmpty()) {
            emailError.setValue(getApplication().getString(R.string.auth_error_email_required));
            valid = false;
        } else if (!SIMPLE_EMAIL_PATTERN.matcher(email).matches()) {
            emailError.setValue(getApplication().getString(R.string.auth_error_email_invalid));
            valid = false;
        }
        if (password.isEmpty()) {
            passwordError.setValue(getApplication().getString(R.string.auth_error_password_required));
            valid = false;
        }
        if (!valid) {
            return;
        }

        isLoading.setValue(true);
        repository.login(email, password, new AuthRepository.CallbackResult<AuthResponseDto>() {
            @Override
            public void onSuccess(@Nullable AuthResponseDto data) {
                isLoading.setValue(false);
                loginSuccess.setValue(new ConsumableEvent<>(Boolean.TRUE));
            }

            @Override
            public void onError(@NonNull AuthError error) {
                isLoading.setValue(false);
                handleLoginError(error);
            }
        });
    }

    public void submitRegister(
            @Nullable String rawDisplayName,
            @Nullable String rawEmail,
            @Nullable String rawPassword,
            boolean acceptedTerms) {
        if (Boolean.TRUE.equals(isLoading.getValue())) {
            return;
        }
        clearErrors();

        String displayName = rawDisplayName == null ? "" : rawDisplayName.trim();
        String email = rawEmail == null ? "" : rawEmail.trim();
        String password = rawPassword == null ? "" : rawPassword;

        boolean valid = true;
        if (displayName.isEmpty()) {
            displayNameError.setValue(getApplication().getString(R.string.auth_error_display_name_required));
            valid = false;
        } else if (displayName.length() > MAX_DISPLAY_NAME_LENGTH) {
            displayNameError.setValue(getApplication().getString(R.string.auth_error_display_name_long));
            valid = false;
        }

        if (email.isEmpty()) {
            emailError.setValue(getApplication().getString(R.string.auth_error_email_required));
            valid = false;
        } else if (!SIMPLE_EMAIL_PATTERN.matcher(email).matches() || email.length() > 254) {
            emailError.setValue(getApplication().getString(R.string.auth_error_email_invalid));
            valid = false;
        }

        if (password.isEmpty()) {
            passwordError.setValue(getApplication().getString(R.string.auth_error_password_required));
            valid = false;
        } else if (password.length() < MIN_PASSWORD_LENGTH) {
            passwordError.setValue(getApplication().getString(R.string.auth_error_password_short));
            valid = false;
        }

        if (!acceptedTerms) {
            termsError.setValue(getApplication().getString(R.string.auth_error_terms_required));
            valid = false;
        }

        if (!valid) {
            return;
        }

        isLoading.setValue(true);
        repository.registerAndLogin(displayName, email, password, new AuthRepository.CallbackResult<UserProfileDto>() {
            @Override
            public void onSuccess(@Nullable UserProfileDto user) {
                isLoading.setValue(false);
                currentProfile.setValue(user);
                registerSuccess.setValue(new ConsumableEvent<>(user));
            }

            @Override
            public void onError(@NonNull AuthError error) {
                isLoading.setValue(false);
                handleRegisterError(error);
            }
        });
    }

    public void loadProfile() {
        if (!repository.hasSession()) {
            currentProfile.setValue(null);
            return;
        }
        isLoading.setValue(true);
        errorMessage.setValue(null);
        repository.fetchProfile(new AuthRepository.CallbackResult<UserProfileDto>() {
            @Override
            public void onSuccess(@Nullable UserProfileDto profile) {
                isLoading.setValue(false);
                currentProfile.setValue(profile);
                loadStampStats();
            }

            @Override
            public void onError(@NonNull AuthError error) {
                isLoading.setValue(false);
                if (error.getHttpStatus() == 401) {
                    currentProfile.setValue(null);
                } else {
                    errorMessage.setValue(formatCommonNetworkOrRateError(error));
                }
            }
        });
    }

    public void loadStampStats() {
        if (!repository.hasSession()) {
            stampStats.setValue(new AuthRepository.StampStats(0, 0, 0));
            return;
        }
        repository.fetchStampStats(new AuthRepository.CallbackResult<AuthRepository.StampStats>() {
            @Override
            public void onSuccess(@Nullable AuthRepository.StampStats stats) {
                if (stats != null) {
                    stampStats.setValue(stats);
                }
            }

            @Override
            public void onError(@NonNull AuthError error) {
                // Non-blocking stat refresh
            }
        });
    }

    public void updateProfilePreferences(
            @Nullable String displayName,
            @Nullable String locale,
            @Nullable String defaultLocationPrecision,
            @Nullable Boolean autoJourneyAlbum) {
        if (Boolean.TRUE.equals(isLoading.getValue())) {
            return;
        }
        isLoading.setValue(true);
        errorMessage.setValue(null);
        UpdateProfileRequestDto patch = new UpdateProfileRequestDto(
                displayName, locale, defaultLocationPrecision, autoJourneyAlbum);
        repository.updateProfile(patch, new AuthRepository.CallbackResult<UserProfileDto>() {
            @Override
            public void onSuccess(@Nullable UserProfileDto updated) {
                isLoading.setValue(false);
                if (updated != null) {
                    currentProfile.setValue(updated);
                }
                profileSaved.setValue(new ConsumableEvent<>(Boolean.TRUE));
            }

            @Override
            public void onError(@NonNull AuthError error) {
                isLoading.setValue(false);
                if (error.getHttpStatus() == 422 && !error.getFieldErrors().isEmpty()) {
                    applyFieldErrors(error.getFieldErrors());
                } else {
                    errorMessage.setValue(formatCommonNetworkOrRateError(error));
                }
            }
        });
    }

    public void logout() {
        isLoading.setValue(true);
        repository.logout(new AuthRepository.CallbackResult<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                isLoading.setValue(false);
                currentProfile.setValue(null);
                logoutSuccess.setValue(new ConsumableEvent<>(Boolean.TRUE));
            }

            @Override
            public void onError(@NonNull AuthError error) {
                isLoading.setValue(false);
                currentProfile.setValue(null);
                logoutSuccess.setValue(new ConsumableEvent<>(Boolean.TRUE));
            }
        });
    }

    private void handleLoginError(@NonNull AuthError error) {
        if (error.getHttpStatus() == 401) {
            // UI_DESIGN §7.4 A3: never indicate whether email or password failed.
            errorMessage.setValue(getApplication().getString(R.string.auth_error_invalid_credentials));
            return;
        }
        if (error.getHttpStatus() == 422 && !error.getFieldErrors().isEmpty()) {
            applyFieldErrors(error.getFieldErrors());
            return;
        }
        errorMessage.setValue(formatCommonNetworkOrRateError(error));
    }

    private void handleRegisterError(@NonNull AuthError error) {
        if (error.getHttpStatus() == 422 && !error.getFieldErrors().isEmpty()) {
            applyFieldErrors(error.getFieldErrors());
            return;
        }
        if (error.getHttpStatus() == 409 || "EMAIL_ALREADY_REGISTERED".equals(error.getCode())) {
            // UI_DESIGN §11.4 P04 / SECURITY: avoid confirming account ownership directly.
            errorMessage.setValue(getApplication().getString(R.string.auth_error_register_conflict));
            return;
        }
        errorMessage.setValue(formatCommonNetworkOrRateError(error));
    }

    private void applyFieldErrors(@NonNull Map<String, String> fields) {
        if (fields.containsKey("displayName")) {
            displayNameError.setValue(localizeFieldReason("displayName", fields.get("displayName")));
        }
        if (fields.containsKey("email")) {
            emailError.setValue(localizeFieldReason("email", fields.get("email")));
        }
        if (fields.containsKey("password")) {
            passwordError.setValue(localizeFieldReason("password", fields.get("password")));
        }
    }

    @NonNull
    private String localizeFieldReason(@NonNull String field, @Nullable String rawReason) {
        if ("password".equals(field)) {
            return getApplication().getString(R.string.auth_error_password_short);
        }
        if ("email".equals(field)) {
            return getApplication().getString(R.string.auth_error_email_invalid);
        }
        if ("displayName".equals(field)) {
            return rawReason != null && rawReason.contains("80")
                    ? getApplication().getString(R.string.auth_error_display_name_long)
                    : getApplication().getString(R.string.auth_error_display_name_required);
        }
        return rawReason != null && !rawReason.isEmpty()
                ? rawReason
                : getApplication().getString(R.string.auth_error_server);
    }

    @NonNull
    private String formatCommonNetworkOrRateError(@NonNull AuthError error) {
        if (error.getHttpStatus() == 0 || "NETWORK".equals(error.getCode())) {
            return getApplication().getString(R.string.auth_error_offline);
        }
        if (error.getHttpStatus() == 429) {
            int waitSeconds = Math.max(1, error.getRetryAfterSeconds());
            if (waitSeconds >= 60) {
                int minutes = Math.max(1, (waitSeconds + 59) / 60);
                return getApplication().getString(R.string.auth_error_rate_limited_minutes, minutes);
            }
            return getApplication().getString(R.string.auth_error_rate_limited_seconds, waitSeconds);
        }
        return getApplication().getString(R.string.auth_error_server);
    }
}

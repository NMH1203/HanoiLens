package vn.edu.usth.hanoilens.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import java.util.concurrent.atomic.AtomicBoolean;
import vn.edu.usth.hanoilens.MainActivity;
import vn.edu.usth.hanoilens.data.model.AuthResponseDto;
import vn.edu.usth.hanoilens.data.repository.AuthRepository;
import vn.edu.usth.hanoilens.data.repository.AuthRepository.AuthError;
import vn.edu.usth.hanoilens.databinding.ActivitySplashBinding;

/**
 * P01 Splash &amp; Session Check screen (UI_DESIGN §7.1 L1 &amp; §11.4 A / T54).
 *
 * <p>Checks Android Keystore refresh token via {@code POST /v1/auth/refresh} within a 2-second cap:
 * <ul>
 *   <li>Valid session (200) &rarr; {@link MainActivity} (P06)</li>
 *   <li>Offline with existing stored session (N1) &rarr; {@link MainActivity} (P06) with cached content</li>
 *   <li>No refresh token or HTTP 401 revoked token &rarr; {@link WelcomeActivity} (P02) silently</li>
 * </ul>
 */
public class SplashActivity extends AppCompatActivity {

    private static final long MAX_SPLASH_WAIT_MS = 2000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean navigated = new AtomicBoolean(false);

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivitySplashBinding binding = ActivitySplashBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        AuthRepository repository = new AuthRepository(this);
        if (!repository.hasRefreshToken()) {
            routeTo(WelcomeActivity.class);
            return;
        }

        // L1 safety cap: never block launch longer than 2 seconds on a slow network; preserve cached session.
        mainHandler.postDelayed(() -> routeTo(MainActivity.class), MAX_SPLASH_WAIT_MS);

        repository.refreshSession(new AuthRepository.CallbackResult<AuthResponseDto>() {
            @Override
            public void onSuccess(@Nullable AuthResponseDto data) {
                routeTo(MainActivity.class);
            }

            @Override
            public void onError(@NonNull AuthError error) {
                if (error.getHttpStatus() == 0 || "NETWORK".equals(error.getCode())) {
                    // UI_DESIGN §11.4 P01: offline with stored session enters P06 using local cache.
                    routeTo(MainActivity.class);
                } else {
                    routeTo(WelcomeActivity.class);
                }
            }
        });
    }

    private void routeTo(@NonNull Class<?> targetActivity) {
        if (!navigated.compareAndSet(false, true)) {
            return;
        }
        mainHandler.removeCallbacksAndMessages(null);
        Intent intent = new Intent(this, targetActivity);
        if (getIntent() != null && getIntent().getExtras() != null && targetActivity == MainActivity.class) {
            intent.putExtras(getIntent().getExtras());
        }
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}

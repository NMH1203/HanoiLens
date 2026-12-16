package vn.edu.usth.hanoilens.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import vn.edu.usth.hanoilens.MainActivity;
import vn.edu.usth.hanoilens.R;
import vn.edu.usth.hanoilens.databinding.ActivityLandingBinding;

/**
 * P05 Post-Registration Landing screen (UI_DESIGN §11.4 A &amp; §12 / T54).
 *
 * <p>Introduces the 4-step Hanoi Lens heritage experience, stamp passport, and privacy guarantee,
 * then navigates either to Explore Home (P06) or directly to Heritage List (P08).
 */
public class LandingActivity extends AppCompatActivity {

    public static final String EXTRA_DISPLAY_NAME =
            "vn.edu.usth.hanoilens.extra.DISPLAY_NAME";

    @NonNull
    public static Intent newIntent(@NonNull Context context, @Nullable String displayName) {
        Intent intent = new Intent(context, LandingActivity.class);
        if (displayName != null && !displayName.trim().isEmpty()) {
            intent.putExtra(EXTRA_DISPLAY_NAME, displayName.trim());
        }
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityLandingBinding binding = ActivityLandingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        String name = getIntent().getStringExtra(EXTRA_DISPLAY_NAME);
        if (name != null && !name.trim().isEmpty()) {
            binding.tvLandingTitle.setText(
                    getString(R.string.onboarding_landing_title_format, name.trim()));
        }

        binding.btnLandingExplore.setOnClickListener(v -> openMain(0));
        binding.btnLandingHeritageList.setOnClickListener(v -> openMain(R.id.nav_heritage_list));
    }

    private void openMain(int initialNavId) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (initialNavId != 0) {
            intent.putExtra(MainActivity.EXTRA_INITIAL_NAV_ID, initialNavId);
        }
        startActivity(intent);
        finish();
    }
}

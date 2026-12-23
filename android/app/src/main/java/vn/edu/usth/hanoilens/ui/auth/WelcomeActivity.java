package vn.edu.usth.hanoilens.ui.auth;

import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import vn.edu.usth.hanoilens.databinding.ActivityWelcomeBinding;

/**
 * P02 Welcome screen — Hanoi Stamp Edition (Figma v3 2139:1680 / UI_DESIGN §11.4 A &amp; §12).
 */
public class WelcomeActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityWelcomeBinding binding = ActivityWelcomeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.btnWelcomeRegister.setOnClickListener(v ->
                startActivity(RegisterActivity.newIntent(this, false)));

        binding.btnWelcomeLogin.setOnClickListener(v ->
                startActivity(LoginActivity.newIntent(this, false)));
    }
}

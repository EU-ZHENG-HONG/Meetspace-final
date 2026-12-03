package com.example.meetspace;

import android.content.Intent;
import android.os.Bundle;
import android.text.method.PasswordTransformationMethod;
import android.util.Patterns;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

public class MainActivity extends AppCompatActivity {

    private EditText emailInput;
    private EditText passwordInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags("en")
        );
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        WindowInsetsControllerCompat systemBarController = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        systemBarController.setAppearanceLightStatusBars(true);
        systemBarController.setAppearanceLightNavigationBars(true);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets systemBars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right,
                    Math.max(systemBars.bottom, keyboard.bottom));
            return insets;
        });

        emailInput = findViewById(R.id.login_email);
        passwordInput = findViewById(R.id.login_password);
        CheckBox showPassword = findViewById(R.id.login_show_password);
        Button signInButton = findViewById(R.id.login_sign_in);

        showPassword.setOnCheckedChangeListener((button, isChecked) -> {
            passwordInput.setTransformationMethod(isChecked
                    ? null : PasswordTransformationMethod.getInstance());
            passwordInput.setSelection(passwordInput.length());
        });

        signInButton.setOnClickListener(view -> attemptSignIn());

        passwordInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptSignIn();
                return true;
            }
            return false;
        });
    }

    private void attemptSignIn() {
        emailInput.setError(null);
        passwordInput.setError(null);

        String email = emailInput.getText().toString().trim();
        String password = passwordInput.getText().toString();

        if (email.isEmpty()) {
            emailInput.setError(getString(R.string.login_email_required));
            emailInput.requestFocus();
            return;
        }

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            emailInput.setError(getString(R.string.login_email_invalid));
            emailInput.requestFocus();
            return;
        }

        if (password.isEmpty()) {
            passwordInput.setError(getString(R.string.login_password_required));
            passwordInput.requestFocus();
            return;
        }

        // Local UI demonstration: no account authentication is performed.
        MyBookingsActivity.setEmployee(this, email);
        startActivity(new Intent(this, RoomReservationActivity.class));
    }
}

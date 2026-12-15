package com.example.meetspace;

import android.content.Intent;
import android.os.Bundle;
import android.text.method.PasswordTransformationMethod;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {

    private EditText usernameInput;
    private EditText passwordInput;
    private CheckBox showPassword;
    private Button signInButton;

    private boolean signingIn = false;

    private final UserRepository userRepository = new UserRepository();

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

        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(
                        getWindow(),
                        getWindow().getDecorView()
                );

        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main),
                (view, insets) -> {
                    Insets bars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars()
                                    | WindowInsetsCompat.Type.displayCutout()
                    );

                    Insets keyboard = insets.getInsets(
                            WindowInsetsCompat.Type.ime()
                    );

                    view.setPadding(
                            bars.left,
                            bars.top,
                            bars.right,
                            Math.max(bars.bottom, keyboard.bottom)
                    );

                    return insets;
                }
        );

        usernameInput = findViewById(R.id.login_email);
        passwordInput = findViewById(R.id.login_password);
        showPassword = findViewById(R.id.login_show_password);
        signInButton = findViewById(R.id.login_sign_in);

        // Clear the previous sign-in identity without deleting bookings.
        MyBookingsActivity.setEmployee(this, "");
        SessionManager.getInstance().clear();

        showPassword.setOnCheckedChangeListener((button, checked) -> {
            passwordInput.setTransformationMethod(
                    checked
                            ? null
                            : PasswordTransformationMethod.getInstance()
            );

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

        setSigningIn(false);
    }

    private void attemptSignIn() {
        if (signingIn || !canUpdateScreen()) {
            return;
        }

        usernameInput.setError(null);
        passwordInput.setError(null);

        String username = usernameInput.getText().toString().trim();
        String password = passwordInput.getText().toString();

        if (username.isEmpty()) {
            usernameInput.setError(
                    getString(R.string.login_email_required)
            );
            usernameInput.requestFocus();
            return;
        }

        if (password.isEmpty()) {
            passwordInput.setError(
                    getString(R.string.login_password_required)
            );
            passwordInput.requestFocus();
            return;
        }

        setSigningIn(true);

        userRepository.signIn(
                username,
                password,
                new UserRepository.LoginCallback() {
                    @Override
                    public void onSuccess(JSONObject account) {
                        if (!canUpdateScreen()) return;

                        String role = account.optString("usertype", "");
                        String email = account.optString("email", "").trim();
                        Class<?> destination;

                        if ("Manager".equals(role)) {
                            destination = ManagerDashboardActivity.class;

                        } else if ("Employee".equals(role)) {
                            if (email.isEmpty()) {
                                showMessage(
                                        R.string.login_error_title,
                                        getString(R.string.login_missing_email)
                                );
                                return;
                            }

                            destination = RoomReservationActivity.class;

                        } else {
                            showMessage(
                                    R.string.login_error_title,
                                    "This account has no supported role."
                            );
                            return;
                        }

                        SessionManager.getInstance().startSession(account);

                        MyBookingsActivity.setEmployee(
                                MainActivity.this,
                                "Employee".equals(role) ? email : ""
                        );

                        Intent intent = new Intent(MainActivity.this, destination);
                        intent.addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK
                                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
                        );

                        startActivity(intent);
                        finish();
                    }

                    @Override
                    public void onError(String message) {
                        showMessage(
                                R.string.login_error_title,
                                message
                        );
                    }
                }
        );
    }

    private void setSigningIn(boolean loading) {
        signingIn = loading;

        usernameInput.setEnabled(!loading);
        passwordInput.setEnabled(!loading);
        showPassword.setEnabled(!loading);
        signInButton.setEnabled(!loading);

        signInButton.setText(
                loading
                        ? R.string.login_loading
                        : R.string.login_button
        );
    }

    private boolean canUpdateScreen() {
        return !isFinishing() && !isDestroyed();
    }

    private void showMessage(int title, String message) {
        if (!canUpdateScreen()) {
            return;
        }

        setSigningIn(false);

        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @Override
    protected void onDestroy() {
        userRepository.close();
        super.onDestroy();
    }
}
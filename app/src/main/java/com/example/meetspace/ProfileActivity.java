package com.example.meetspace;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** Shows the signed-in employee's account and links to self-service editing. */
public class ProfileActivity extends AppCompatActivity {
    private final UserRepository users = new UserRepository();
    private int profileRequest;
    private boolean openingEditor;
    private AlertDialog signOutDialog;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!RoleGuard.requireEmployee(this)) {
            return;
        }
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_profile);

        if (getSupportActionBar() != null) getSupportActionBar().hide();
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.profile_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        AppNavigation.bind(this, R.id.nav_profile);
        findViewById(R.id.profile_edit).setOnClickListener(view -> {
            if (openingEditor) return;
            openingEditor = true;
            startActivity(AccountEditorActivity.intentFor(this, SessionManager.getInstance().getUsername()));
        });
        findViewById(R.id.profile_bookings).setOnClickListener(view ->
                startActivity(new Intent(this, MyBookingsActivity.class).addFlags(
                        Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        findViewById(R.id.profile_sign_out).setOnClickListener(view -> {
            if (signOutDialog != null) return;
            signOutDialog = new AlertDialog.Builder(this)
                        .setTitle(R.string.profile_sign_out)
                        .setMessage(R.string.profile_sign_out_message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.profile_sign_out, (dialog, which) -> {
                            SessionManager.getInstance().clear();
                            returnToSignIn();
                        }).create();
            signOutDialog.setOnDismissListener(dialog -> signOutDialog = null);
            signOutDialog.show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!RoleGuard.requireEmployee(this)) {
            return;
        }
        openingEditor = false;
        SessionManager session = SessionManager.getInstance();
        String username = session.getUsername();
        TextView name = findViewById(R.id.profile_name);
        TextView email = findViewById(R.id.profile_email);
        TextView contact = findViewById(R.id.profile_contact);
        TextView status = findViewById(R.id.profile_status);
        View loading = findViewById(R.id.profile_loading);
        name.setText(username);
        setOptional(email, session.getEmail());
        setOptional(contact, "");
        status.setVisibility(View.GONE);
        loading.setVisibility(View.VISIBLE);
        int request = ++profileRequest;
        users.readAccount(username, new UserRepository.Callback<UserRepository.Account>() {
            @Override
            public void onSuccess(UserRepository.Account account) {
                if (!canRender(request)) return;
                loading.setVisibility(View.GONE);
                name.setText(account.displayName());
                setOptional(email, account.email);
                setOptional(contact, account.contact.isEmpty() ? ""
                        : getString(R.string.account_contact_value, account.contact));
            }

            @Override
            public void onError(String message) {
                if (!canRender(request)) return;
                loading.setVisibility(View.GONE);
                status.setText(message);
                status.setVisibility(View.VISIBLE);
            }
        });
    }

    private void setOptional(TextView view, String value) {
        view.setText(value);
        view.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private boolean canRender(int request) {
        return !isFinishing() && !isDestroyed() && request == profileRequest;
    }

    private void returnToSignIn() {
        startActivity(new Intent(this, MainActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    @Override
    protected void onDestroy() {
        if (signOutDialog != null) signOutDialog.dismiss();
        users.close();
        super.onDestroy();
    }
}

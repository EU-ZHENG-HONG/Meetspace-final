package com.example.meetspace;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** Shows the current demo employee and signs out without deleting saved requests. */
public class ProfileActivity extends AppCompatActivity {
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
        findViewById(R.id.profile_bookings).setOnClickListener(view ->
                startActivity(new Intent(this, MyBookingsActivity.class).addFlags(
                        Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        findViewById(R.id.profile_sign_out).setOnClickListener(view ->
                new AlertDialog.Builder(this)
                        .setTitle(R.string.profile_sign_out)
                        .setMessage(R.string.profile_sign_out_message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.profile_sign_out, (dialog, which) -> {
                            MyBookingsActivity.setEmployee(this, "");
                            SessionManager.getInstance().clear();
                            returnToSignIn();
                        }).show());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!RoleGuard.requireEmployee(this)) {
            return;
        }
        String email = MyBookingsActivity.getEmployee(this);
        if (email.isEmpty()) {
            returnToSignIn();
            return;
        }
        ((TextView) findViewById(R.id.profile_email)).setText(email);
    }

    private void returnToSignIn() {
        startActivity(new Intent(this, MainActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }
}

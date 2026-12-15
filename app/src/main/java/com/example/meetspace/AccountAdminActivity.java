package com.example.meetspace;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.List;

/** Manager navigation for viewing or changing university API accounts. */
public final class AccountAdminActivity extends AppCompatActivity {
    private final UserRepository users = new UserRepository();
    private final List<UserRepository.Account> accounts = new ArrayList<>();
    private ArrayAdapter<String> rows;
    private boolean loading;
    private boolean openingEditor;
    private View progress;
    private View retry;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!RoleGuard.requireManager(this)) return;
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_account_admin);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.account_admin_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        progress = findViewById(R.id.account_admin_loading);
        retry = findViewById(R.id.account_admin_retry);
        status = findViewById(R.id.account_admin_status);
        ListView list = findViewById(R.id.account_admin_list);
        rows = new ArrayAdapter<>(this, R.layout.item_account, new ArrayList<>());
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, row, position, id) ->
                openEditor(accounts.get(position).username));
        findViewById(R.id.account_admin_back).setOnClickListener(view -> finish());
        findViewById(R.id.account_admin_add).setOnClickListener(view -> openEditor(null));
        retry.setOnClickListener(view -> loadAccounts());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (rows == null || !RoleGuard.requireManager(this)) return;
        openingEditor = false;
        loadAccounts();
    }

    private void openEditor(String username) {
        if (openingEditor) return;
        openingEditor = true;
        startActivity(AccountEditorActivity.intentFor(this, username));
    }

    private void loadAccounts() {
        if (loading) return;
        loading = true;
        retry.setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        users.listUsers(new UserRepository.Callback<List<UserRepository.Account>>() {
            @Override
            public void onSuccess(List<UserRepository.Account> result) {
                if (isFinishing() || isDestroyed()) return;
                loading = false;
                progress.setVisibility(View.GONE);
                accounts.clear();
                accounts.addAll(result);
                List<String> labels = new ArrayList<>(result.size());
                for (UserRepository.Account account : result) {
                    String role = account.role.isEmpty()
                            ? getString(R.string.account_unknown_role) : account.role;
                    labels.add(getString(R.string.account_list_item, account.displayName(), role));
                }
                rows.clear();
                rows.addAll(labels);
                if (result.isEmpty()) {
                    status.setText(R.string.account_list_empty);
                    status.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                loading = false;
                progress.setVisibility(View.GONE);
                status.setText(message);
                status.setVisibility(View.VISIBLE);
                retry.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    protected void onDestroy() {
        users.close();
        super.onDestroy();
    }
}

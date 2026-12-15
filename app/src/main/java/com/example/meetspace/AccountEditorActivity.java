package com.example.meetspace;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;

/** Account details and form shared by read/create/update/delete and self-service profile. */
public final class AccountEditorActivity extends AppCompatActivity {
    private static final String USERNAME = "account_username";
    private static final String DISPLAYED = "account_displayed";
    private static final String[] ROLES = {"", SessionManager.ROLE_EMPLOYEE, SessionManager.ROLE_MANAGER};

    private AccountEditorModel model;
    private EditText usernameInput;
    private EditText firstName;
    private EditText lastName;
    private EditText email;
    private EditText contact;
    private Spinner role;
    private EditText password;
    private TextView status;
    private View save;
    private View delete;
    private View form;
    private View retry;
    private View progress;
    private View back;
    private boolean creating;
    private boolean manager;
    private boolean ownAccount;
    private boolean displayed;
    private AlertDialog confirmDelete;

    static Intent intentFor(Context context, String username) {
        return new Intent(context, AccountEditorActivity.class).putExtra(USERNAME, username);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String username = getIntent().getStringExtra(USERNAME);
        SessionManager session = SessionManager.getInstance();
        creating = username == null;
        manager = session.isManager();
        ownAccount = session.getUsername().equals(username);
        if (!requireAccess()) return;

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_account_editor);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.account_editor_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });
        displayed = savedInstanceState != null && savedInstanceState.getBoolean(DISPLAYED);
        bindForm();
        model = new ViewModelProvider(this).get(AccountEditorModel.class);
        model.start(username);
        model.state.observe(this, this::render);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!model.current.writing) finish();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (model != null) requireAccess();
    }

    private boolean requireAccess() {
        return manager || !ownAccount ? RoleGuard.requireManager(this) : RoleGuard.requireEmployee(this);
    }

    private void bindForm() {
        usernameInput = findViewById(R.id.account_editor_username);
        firstName = findViewById(R.id.account_editor_first_name);
        lastName = findViewById(R.id.account_editor_last_name);
        email = findViewById(R.id.account_editor_email);
        contact = findViewById(R.id.account_editor_contact);
        role = findViewById(R.id.account_editor_role);
        password = findViewById(R.id.account_editor_password);
        status = findViewById(R.id.account_editor_status);
        save = findViewById(R.id.account_editor_save);
        delete = findViewById(R.id.account_editor_delete);
        form = findViewById(R.id.account_editor_form);
        retry = findViewById(R.id.account_editor_retry);
        progress = findViewById(R.id.account_editor_loading);
        back = findViewById(R.id.account_editor_back);

        int title = creating ? R.string.account_add
                : ownAccount ? R.string.account_edit : R.string.account_details;
        ((TextView) findViewById(R.id.account_editor_title)).setText(title);
        ((TextView) save).setText(creating ? R.string.account_add : R.string.account_save);
        ((TextView) findViewById(R.id.account_editor_password_label)).setText(
                creating ? R.string.account_password : R.string.account_new_password);
        findViewById(R.id.account_editor_password_hint).setVisibility(creating ? View.GONE : View.VISIBLE);

        String[] labels = {getString(R.string.account_choose_role), getString(R.string.account_employee_role),
                getString(R.string.account_manager_role)};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        role.setAdapter(adapter);
        if (creating) role.setSelection(1);

        retry.setOnClickListener(view -> model.load());
        back.setOnClickListener(view -> finish());
        save.setOnClickListener(view -> save());
        delete.setOnClickListener(view -> confirmDeletion());
    }

    private void render(EditorState state) {
        if (isFinishing() || isDestroyed()) return;
        if (state.result != 0) {
            Toast.makeText(this, state.result, Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
            return;
        }
        boolean showForm = creating || state.account != null;
        boolean busy = state.loading || state.writing;
        form.setVisibility(showForm ? View.VISIBLE : View.GONE);
        save.setVisibility(showForm ? View.VISIBLE : View.GONE);
        delete.setVisibility(showForm && !creating && manager && !ownAccount ? View.VISIBLE : View.GONE);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        retry.setVisibility(!showForm && state.error != null ? View.VISIBLE : View.GONE);
        status.setVisibility(state.error == null ? View.GONE : View.VISIBLE);
        status.setText(state.error);
        back.setEnabled(!state.writing);
        form.setEnabled(!busy);
        usernameInput.setEnabled(creating && !busy);
        firstName.setEnabled(!busy);
        lastName.setEnabled(!busy);
        email.setEnabled(!busy);
        contact.setEnabled(!busy);
        role.setEnabled(!busy && manager && !ownAccount);
        password.setEnabled(!busy);
        save.setEnabled(!busy);
        delete.setEnabled(!busy);

        if (state.account != null && !displayed) {
            usernameInput.setText(state.account.username);
            firstName.setText(state.account.firstName);
            lastName.setText(state.account.lastName);
            email.setText(state.account.email);
            contact.setText(state.account.contact);
            if (SessionManager.ROLE_EMPLOYEE.equals(state.account.role)) role.setSelection(1);
            if (SessionManager.ROLE_MANAGER.equals(state.account.role)) role.setSelection(2);
            displayed = true;
        }
    }

    private void save() {
        int rolePosition = Math.max(0, role.getSelectedItemPosition());
        String selectedRole = ROLES[rolePosition];
        UserRepository.Details details = new UserRepository.Details(
                usernameInput.getText().toString(), firstName.getText().toString(),
                lastName.getText().toString(), email.getText().toString(),
                contact.getText().toString(), selectedRole, password.getText().toString());
        model.save(details);
        password.getText().clear();
    }

    private void confirmDeletion() {
        UserRepository.Account account = model.current.account;
        if (account == null || model.current.writing || confirmDelete != null) return;
        confirmDelete = new AlertDialog.Builder(this)
                .setTitle(R.string.account_delete_title)
                .setMessage(getString(R.string.account_delete_message, account.username))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.account_delete, (dialog, which) -> model.delete())
                .create();
        confirmDelete.setOnDismissListener(dialog -> confirmDelete = null);
        confirmDelete.show();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(DISPLAYED, displayed);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (confirmDelete != null) confirmDelete.dismiss();
        if (password != null) password.getText().clear();
        super.onDestroy();
    }

    private static final class EditorState {
        final UserRepository.Account account;
        final boolean loading;
        final boolean writing;
        final String error;
        final int result;

        EditorState(UserRepository.Account account, boolean loading, boolean writing, String error, int result) {
            this.account = account;
            this.loading = loading;
            this.writing = writing;
            this.error = error;
            this.result = result;
        }
    }

    /** Holds in-flight work during configuration changes. Passwords only reach the request worker. */
    public static final class AccountEditorModel extends AndroidViewModel {
        private final UserRepository repository = new UserRepository();
        private final MutableLiveData<EditorState> state = new MutableLiveData<>();
        private EditorState current = new EditorState(null, false, false, null, 0);
        private String username;
        private boolean started;

        public AccountEditorModel(@NonNull Application application) {
            super(application);
        }

        void start(String username) {
            if (started) return;
            started = true;
            this.username = username;
            if (username == null) state.setValue(current);
            else load();
        }

        void load() {
            if (current.loading || current.writing || username == null) return;
            publish(null, true, false, null, 0);
            repository.readAccount(username, new UserRepository.Callback<UserRepository.Account>() {
                @Override
                public void onSuccess(UserRepository.Account account) {
                    publish(account, false, false, null, 0);
                }

                @Override
                public void onError(String message) {
                    publish(null, false, false, message, 0);
                }
            });
        }

        void save(UserRepository.Details details) {
            UserRepository.Account target = current.account;
            if (current.writing || current.loading || (username != null && target == null)) return;
            publish(target, false, true, null, 0);
            UserRepository.Callback<UserRepository.Account> callback = new UserRepository.Callback<UserRepository.Account>() {
                @Override
                public void onSuccess(UserRepository.Account updated) {
                    publish(updated, false, false, null, R.string.account_saved);
                }

                @Override
                public void onError(String message) {
                    publish(target, false, false, message, 0);
                }
            };
            if (username == null) repository.createAccount(getApplication(), details, callback);
            else repository.updateAccount(target, details, callback);
        }

        void delete() {
            UserRepository.Account account = current.account;
            if (current.writing || current.loading || account == null) return;
            publish(account, false, true, null, 0);
            repository.deleteAccount(getApplication(), account, new UserRepository.Callback<Void>() {
                @Override
                public void onSuccess(Void ignored) {
                    publish(null, false, false, null, R.string.account_deleted);
                }

                @Override
                public void onError(String message) {
                    publish(account, false, false, message, 0);
                }
            });
        }

        private void publish(UserRepository.Account account, boolean loading, boolean writing, String error,
                             int result) {
            current = new EditorState(account, loading, writing, error, result);
            state.setValue(current);
        }

        @Override
        protected void onCleared() {
            repository.close();
        }
    }
}

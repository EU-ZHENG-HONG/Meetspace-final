package com.example.meetspace;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.Lifecycle;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Manager request decisions and booking lists; all storage work uses the repository. */
public class ManagerDashboardActivity extends AppCompatActivity {
    private enum Mode { REQUESTS, ALL, OWN }
    private enum ReasonAction { REJECT_BOOKING, REJECT_CANCELLATION, CANCEL_BOOKING }

    private interface BookingCommand {
        void run(BookingRepository.Callback<BookingRepository.Booking> callback);
    }

    private BookingRepository repository;
    private LinearLayout bookingList;
    private TextView emptyText;
    private Mode mode = Mode.REQUESTS;
    private long nextRequestId = -1;
    private int loadVersion;
    private boolean actionInProgress;
    private final List<AlertDialog> openDialogs = new ArrayList<>();
    private final ActivityResultLauncher<Intent> newBooking = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null
                        || !canUpdateScreen()) return;
                changeMode(result.getData().getBooleanExtra(ManagerBookingActivity.EXTRA_OWN_BOOKING,
                        false) ? Mode.OWN : Mode.ALL);
            });

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!RoleGuard.requireManager(this)) return;
        repository = new BookingRepository(this);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_manager_dashboard);
        if (getSupportActionBar() != null) getSupportActionBar().hide();
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(true);
        bars.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.manager_root), (view, insets) -> {
            Insets padding = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom);
            return insets;
        });
        bookingList = findViewById(R.id.manager_list);
        emptyText = findViewById(R.id.manager_empty);
        if (state != null) {
            try {
                mode = Mode.valueOf(state.getString("manager_mode", Mode.REQUESTS.name()));
            } catch (IllegalArgumentException error) {
                mode = Mode.REQUESTS;
            }
        }
        ((TextView) findViewById(R.id.manager_username)).setText(getString(
                R.string.mgr_signed_in, SessionManager.getInstance().getUsername()));
        findViewById(R.id.manager_requests).setOnClickListener(view -> changeMode(Mode.REQUESTS));
        findViewById(R.id.manager_all).setOnClickListener(view -> changeMode(Mode.ALL));
        findViewById(R.id.manager_own).setOnClickListener(view -> changeMode(Mode.OWN));
        findViewById(R.id.manager_create_booking).setOnClickListener(view ->
                newBooking.launch(new Intent(this, ManagerBookingActivity.class)));
        findViewById(R.id.manager_accounts).setOnClickListener(view ->
                startActivity(new Intent(this, AccountAdminActivity.class)));
        findViewById(R.id.manager_sign_out).setOnClickListener(view -> confirmSignOut());
        updateModeButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!RoleGuard.requireManager(this)) return;
        if (bookingList != null) loadBookings();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putString("manager_mode", mode.name());
        super.onSaveInstanceState(state);
    }

    private boolean canUpdateScreen() {
        return !isFinishing() && !isDestroyed()
                && SessionManager.getInstance().isManager();
    }

    private boolean canShowDialog() {
        return canUpdateScreen() && getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.STARTED);
    }

    private void changeMode(Mode selected) {
        if (actionInProgress) return;
        mode = selected;
        updateModeButtons();
        loadBookings();
    }

    private void updateModeButtons() {
        styleTab(R.id.manager_requests, mode == Mode.REQUESTS);
        styleTab(R.id.manager_all, mode == Mode.ALL);
        styleTab(R.id.manager_own, mode == Mode.OWN);
        ((TextView) findViewById(R.id.manager_title)).setText(mode == Mode.REQUESTS
                ? R.string.mgr_queue_title : mode == Mode.ALL ? R.string.mgr_all_bookings
                                             : R.string.mgr_my_bookings);
        ((TextView) findViewById(R.id.manager_subtitle)).setText(mode == Mode.REQUESTS
                ? R.string.mgr_queue_hint : mode == Mode.ALL ? R.string.mgr_all_hint
                                            : R.string.mgr_own_hint);
    }

    private void styleTab(int id, boolean selected) {
        Button button = findViewById(id);
        button.setSelected(selected);
        button.setBackgroundTintList(null);
        button.setBackgroundResource(selected ? R.drawable.bg_coral : R.drawable.bg_card);
        button.setTextColor(ContextCompat.getColor(this, selected ? R.color.white : R.color.ink));
    }

    private void loadBookings() {
        if (repository == null || !canUpdateScreen()) return;
        final int version = ++loadVersion;
        final Mode requestedMode = mode;
        nextRequestId = -1;
        bookingList.removeAllViews();
        emptyText.setText(R.string.mgr_loading);
        emptyText.setVisibility(View.VISIBLE);
        BookingRepository.Callback<List<BookingRepository.Booking>> callback =
                new BookingRepository.Callback<List<BookingRepository.Booking>>() {
                    @Override
                    public void onSuccess(List<BookingRepository.Booking> bookings) {
                        if (!canUpdateScreen() || version != loadVersion || mode != requestedMode) return;
                        if (mode == Mode.REQUESTS && !bookings.isEmpty()) {
                            nextRequestId = bookings.get(0).id;
                        }
                        bookingList.removeAllViews();
                        emptyText.setText(mode == Mode.REQUESTS ? R.string.mgr_empty_requests
                                : mode == Mode.ALL ? R.string.mgr_empty_all : R.string.mgr_empty_own);
                        emptyText.setVisibility(bookings.isEmpty() ? View.VISIBLE : View.GONE);
                        for (BookingRepository.Booking booking : bookings) addBookingCard(booking);
                    }

                    @Override
                    public void onError(String message) {
                        if (!canUpdateScreen() || version != loadVersion) return;
                        emptyText.setText(message);
                        emptyText.setVisibility(View.VISIBLE);
                    }
                };
        if (mode == Mode.REQUESTS) repository.listPendingRequests(callback);
        else if (mode == Mode.ALL) repository.listAllBookings(callback);
        else repository.listMyBookings(callback);
    }

    private void addBookingCard(BookingRepository.Booking booking) {
        View card = getLayoutInflater().inflate(R.layout.item_manager_booking, bookingList, false);
        ((TextView) card.findViewById(R.id.manager_card_room)).setText(booking.roomName);
        ((TextView) card.findViewById(R.id.manager_card_owner)).setText(
                getString(R.string.mgr_owner, booking.ownerUsername));
        ((TextView) card.findViewById(R.id.manager_card_date)).setText(dateText(booking.start));
        ((TextView) card.findViewById(R.id.manager_card_time)).setText(
                getString(R.string.time_range, timeText(booking.start), timeText(booking.end)));
        ((TextView) card.findViewById(R.id.manager_card_request_time)).setText(
                getString(R.string.mgr_request_time, requestText(booking.requestAt)));
        TextView badge = card.findViewById(R.id.manager_card_status);
        badge.setText(statusLabel(booking.status));
        boolean confirmed = BookingDatabaseHelper.CONFIRMED.equals(booking.status);
        boolean inactive = BookingDatabaseHelper.CANCELLED.equals(booking.status)
                || BookingDatabaseHelper.REJECTED.equals(booking.status);
        badge.setBackgroundResource(confirmed ? R.drawable.bg_available
                : inactive ? R.drawable.bg_unavailable : R.drawable.bg_pending);
        badge.setTextColor(ContextCompat.getColor(this, confirmed ? R.color.available_ink
                : inactive ? R.color.muted : R.color.pending_ink));
        card.findViewById(R.id.manager_card_next).setVisibility(
                mode == Mode.REQUESTS && booking.id == nextRequestId ? View.VISIBLE : View.GONE);
        card.setContentDescription(booking.roomName + ". "
                + getString(R.string.mgr_owner, booking.ownerUsername) + ". "
                + dateText(booking.start) + ", " + timeText(booking.start) + ". "
                + getString(statusLabel(booking.status)));
        card.setOnClickListener(view -> loadDetails(booking.id));
        bookingList.addView(card);
    }

    private void loadDetails(long id) {
        if (actionInProgress || !canUpdateScreen()) return;
        setBusy(true);
        repository.getBooking(id, new BookingRepository.Callback<BookingRepository.Booking>() {
            @Override
            public void onSuccess(BookingRepository.Booking booking) {
                setBusy(false);
                if (canShowDialog()) showDetails(booking);
            }

            @Override
            public void onError(String message) {
                setBusy(false);
                if (!canUpdateScreen()) return;
                loadBookings();
                showError(message);
            }
        });
    }

    private void showDetails(BookingRepository.Booking booking) {
        boolean request = BookingDatabaseHelper.PENDING.equals(booking.status);
        boolean cancellation = BookingDatabaseHelper.CANCELLATION_PENDING.equals(booking.status);
        boolean canDecide = (request || cancellation)
                && mode == Mode.REQUESTS && booking.id == nextRequestId;
        String details = getString(R.string.mgr_details_text, booking.ownerUsername,
                dateText(booking.start), timeText(booking.start), timeText(booking.end),
                getString(statusLabel(booking.status)), requestText(booking.requestAt));
        if (!booking.createdByUsername.isEmpty() && !booking.createdById.equals(booking.ownerId)) {
            details += "\n" + getString(R.string.manager_booking_created_by, booking.createdByUsername);
        }
        if (!booking.managerReason.isEmpty()) {
            details += "\n\n" + getString(R.string.db_manager_reason, booking.managerReason);
        }
        if ("rejected".equals(booking.cancellationDecision)) {
            details += "\n\n" + getString(R.string.db_cancellation_refused);
        }
        if ((request || cancellation) && !canDecide) {
            details += "\n\n" + getString(mode == Mode.REQUESTS
                    ? R.string.mgr_process_oldest : R.string.mgr_use_requests);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(booking.roomName).setMessage(details)
                .setNeutralButton(R.string.mgr_close, null);
        if (canDecide) {
            builder.setPositiveButton(cancellation ? R.string.mgr_approve_cancel : R.string.mgr_approve, null);
            builder.setNegativeButton(cancellation ? R.string.mgr_reject_cancel : R.string.mgr_reject,
                    (window, which) -> showReasonDialog(booking, cancellation
                            ? ReasonAction.REJECT_CANCELLATION : ReasonAction.REJECT_BOOKING));
        } else if (BookingDatabaseHelper.CONFIRMED.equals(booking.status)) {
            builder.setNegativeButton(R.string.mgr_cancel,
                    (window, which) -> showReasonDialog(booking, ReasonAction.CANCEL_BOOKING));
        }
        AlertDialog dialog = builder.create();
        show(dialog);
        if (canDecide) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                BookingCommand command = callback -> {
                    if (cancellation) repository.decideCancellation(booking.id, true, "", callback);
                    else repository.approveBooking(booking.id, callback);
                };
                submit(command, dialog);
            });
        }
    }

    private void showReasonDialog(BookingRepository.Booking booking, ReasonAction action) {
        if (!canShowDialog()) return;
        boolean cancel = action == ReasonAction.CANCEL_BOOKING;
        EditText reasonInput = new EditText(this);
        reasonInput.setHint(cancel ? R.string.mgr_cancel_reason_hint : R.string.mgr_reason_hint);
        reasonInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        reasonInput.setMinLines(2);
        reasonInput.setMaxLines(5);
        reasonInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(reasonInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(cancel ? R.string.mgr_cancel_reason_title : R.string.mgr_reason_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(cancel ? R.string.mgr_confirm_cancel : R.string.mgr_confirm_reject, null)
                .create();
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String reason = reasonInput.getText().toString().trim();
            if (reason.isEmpty()) {
                reasonInput.setError(getString(R.string.mgr_reason_required));
                reasonInput.requestFocus();
                return;
            }
            BookingCommand command = callback -> {
                if (action == ReasonAction.CANCEL_BOOKING) repository.cancelBooking(booking.id, reason, callback);
                else if (action == ReasonAction.REJECT_CANCELLATION) {
                    repository.decideCancellation(booking.id, false, reason, callback);
                } else repository.rejectBooking(booking.id, reason, callback);
            };
            submit(command, dialog);
        });
    }

    private void submit(BookingCommand command, AlertDialog dialog) {
        if (actionInProgress || !canUpdateScreen()) return;
        setBusy(true);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE,
                AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(which);
            if (button != null) button.setEnabled(false);
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(R.string.mgr_processing);
        command.run(new BookingRepository.Callback<BookingRepository.Booking>() {
            @Override
            public void onSuccess(BookingRepository.Booking booking) {
                dialog.dismiss();
                setBusy(false);
                if (!canUpdateScreen()) return;
                loadBookings();
                Toast.makeText(ManagerDashboardActivity.this, R.string.mgr_saved, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                dialog.dismiss();
                setBusy(false);
                if (!canUpdateScreen()) return;
                loadBookings();
                showError(message);
            }
        });
    }

    private void setBusy(boolean busy) {
        actionInProgress = busy;
        for (int id : new int[]{R.id.manager_requests, R.id.manager_all, R.id.manager_own,
                R.id.manager_create_booking, R.id.manager_accounts, R.id.manager_sign_out}) {
            View button = findViewById(id);
            if (button != null) button.setEnabled(!busy);
        }
    }

    private void confirmSignOut() {
        if (actionInProgress || !canShowDialog()) return;
        show(new AlertDialog.Builder(this).setTitle(R.string.mgr_sign_out)
                .setMessage(R.string.mgr_sign_out_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.mgr_sign_out, (window, which) -> {
                    SessionManager.getInstance().clear();
                    startActivity(new Intent(this, MainActivity.class).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                }).create());
    }

    private void show(AlertDialog dialog) {
        if (!canShowDialog()) return;
        openDialogs.add(dialog);
        dialog.setOnDismissListener(window -> openDialogs.remove(dialog));
        dialog.show();
    }

    private void showError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int statusLabel(String status) {
        if (BookingDatabaseHelper.CONFIRMED.equals(status)) return R.string.my_confirmed;
        if (BookingDatabaseHelper.CANCELLATION_PENDING.equals(status)) return R.string.my_cancellation_pending;
        if (BookingDatabaseHelper.REJECTED.equals(status)) return R.string.db_status_rejected;
        if (BookingDatabaseHelper.CANCELLED.equals(status)) return R.string.db_status_cancelled;
        return R.string.my_pending;
    }

    private String dateText(long millis) {
        return new SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH).format(new Date(millis));
    }

    private String timeText(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.ENGLISH).format(new Date(millis));
    }

    private String requestText(long millis) {
        return new SimpleDateFormat("d MMM yyyy, HH:mm:ss", Locale.ENGLISH).format(new Date(millis));
    }

    @Override
    protected void onDestroy() {
        loadVersion++;
        if (repository != null) repository.close();
        for (AlertDialog dialog : new ArrayList<>(openDialogs)) dialog.dismiss();
        openDialogs.clear();
        super.onDestroy();
    }
}

package com.example.meetspace;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.lifecycle.Lifecycle;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** An Employee's SQLite bookings, withdrawal and cancellation requests. */
public class MyBookingsActivity extends AppCompatActivity {
    // Retained for the existing sign-in and Profile screen's account label only.
    private static final String PREFS = "com.example.meetspace.DEMO";
    private LinearLayout bookingList;
    private TextView emptyText;
    private BookingRepository bookingRepository;
    private final List<AlertDialog> openDialogs = new ArrayList<>();
    private int loadVersion;
    private boolean actionInProgress;

    public static void setEmployee(Context context, String email) {
        String value = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("employee", value).apply();
    }

    public static String getEmployee(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("employee", "");
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!RoleGuard.requireEmployee(this)) return;
        bookingRepository = new BookingRepository(this);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_my_bookings);
        if (getSupportActionBar() != null) getSupportActionBar().hide();
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.my_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        bookingList = findViewById(R.id.my_list);
        emptyText = findViewById(R.id.my_empty);
        findViewById(R.id.my_back).setOnClickListener(view -> goHome());
        findViewById(R.id.nav_home).setOnClickListener(view -> goHome());
        findViewById(R.id.open_my_bookings).setSelected(true);
        AppNavigation.bind(this, R.id.open_my_bookings);
    }

    private void goHome() {
        startActivity(new Intent(this, RoomReservationActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!RoleGuard.requireEmployee(this)) return;
        if (bookingList != null) displayBookings();
    }

    private boolean canUpdateScreen() {
        return !isFinishing() && !isDestroyed()
                && SessionManager.getInstance().isEmployee();
    }

    private String dateText(long millis) {
        return new SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH).format(new Date(millis));
    }

    private String timeText(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.ENGLISH).format(new Date(millis));
    }

    private String timeRange(BookingRepository.Booking booking) {
        return getString(R.string.time_range, timeText(booking.start), timeText(booking.end));
    }

    private int statusLabel(String status) {
        if (BookingDatabaseHelper.CONFIRMED.equals(status)) return R.string.my_confirmed;
        if (BookingDatabaseHelper.CANCELLATION_PENDING.equals(status)) {
            return R.string.my_cancellation_pending;
        }
        if (BookingDatabaseHelper.REJECTED.equals(status)) return R.string.db_status_rejected;
        if (BookingDatabaseHelper.CANCELLED.equals(status)) return R.string.db_status_cancelled;
        return R.string.my_pending;
    }

    private void styleStatus(TextView badge, String status) {
        boolean confirmed = BookingDatabaseHelper.CONFIRMED.equals(status);
        boolean inactive = BookingDatabaseHelper.REJECTED.equals(status)
                || BookingDatabaseHelper.CANCELLED.equals(status);
        badge.setText(statusLabel(status));
        badge.setBackgroundResource(confirmed ? R.drawable.bg_available
                : inactive ? R.drawable.bg_unavailable : R.drawable.bg_pending);
        badge.setTextColor(ContextCompat.getColor(this,
                confirmed ? R.color.available_ink : inactive ? R.color.muted : R.color.pending_ink));
    }

    private String bookingDetails(BookingRepository.Booking booking) {
        return getString(R.string.my_details, booking.roomName, dateText(booking.start),
                timeText(booking.start), timeText(booking.end), getString(statusLabel(booking.status)));
    }

    private void displayBookings() {
        if (bookingRepository == null || !canUpdateScreen()) return;
        final int version = ++loadVersion;
        bookingList.removeAllViews();
        emptyText.setText(R.string.db_loading_bookings);
        emptyText.setVisibility(View.VISIBLE);
        bookingRepository.listMyBookings(
                new BookingRepository.Callback<List<BookingRepository.Booking>>() {
                    @Override
                    public void onSuccess(List<BookingRepository.Booking> bookings) {
                        if (!canUpdateScreen() || version != loadVersion) return;
                        bookingList.removeAllViews();
                        emptyText.setText(getString(R.string.my_empty)
                                + "\n\n" + getString(R.string.my_empty_hint));
                        emptyText.setVisibility(bookings.isEmpty() ? View.VISIBLE : View.GONE);
                        for (BookingRepository.Booking booking : bookings) {
                            View card = getLayoutInflater().inflate(
                                    R.layout.item_my_booking, bookingList, false);
                            ((TextView) card.findViewById(R.id.my_card_room)).setText(booking.roomName);
                            ((TextView) card.findViewById(R.id.my_card_date)).setText(dateText(booking.start));
                            ((TextView) card.findViewById(R.id.my_card_time)).setText(timeRange(booking));
                            styleStatus(card.findViewById(R.id.my_card_status), booking.status);
                            card.setContentDescription(bookingDetails(booking)
                                    + ". " + getString(R.string.view_details));
                            card.setOnClickListener(view -> loadBookingDetails(booking.id));
                            bookingList.addView(card);
                        }
                    }

                    @Override
                    public void onError(String message) {
                        if (!canUpdateScreen() || version != loadVersion) return;
                        emptyText.setText(message);
                        emptyText.setVisibility(View.VISIBLE);
                    }
                });
    }

    private void loadBookingDetails(long id) {
        if (actionInProgress) return;
        actionInProgress = true;
        bookingRepository.getBooking(id, new BookingRepository.Callback<BookingRepository.Booking>() {
            @Override
            public void onSuccess(BookingRepository.Booking booking) {
                actionInProgress = false;
                if (!canUpdateScreen()) return;
                BookingDialog dialog = new BookingDialog(
                        R.string.booking_details_title, booking, 0, true, false);
                dialog.secondary(R.string.my_close);
                if (BookingDatabaseHelper.PENDING.equals(booking.status)) {
                    dialog.primary(R.string.db_withdraw, () -> confirmCancellation(booking));
                } else if (BookingDatabaseHelper.CONFIRMED.equals(booking.status)) {
                    dialog.primary(R.string.my_request_cancel, () -> confirmCancellation(booking));
                }
                dialog.show();
            }

            @Override
            public void onError(String message) {
                actionInProgress = false;
                if (!canUpdateScreen()) return;
                displayBookings();
                showError(message);
            }
        });
    }

    private void confirmCancellation(BookingRepository.Booking booking) {
        boolean withdraw = BookingDatabaseHelper.PENDING.equals(booking.status);
        BookingDialog dialog = new BookingDialog(
                withdraw ? R.string.db_withdraw_title : R.string.my_cancel_title,
                booking, withdraw ? R.string.db_withdraw_explanation : R.string.my_cancel_explanation,
                false, false);
        dialog.secondary(R.string.my_keep);
        dialog.primary(withdraw ? R.string.db_withdraw : R.string.my_send_cancel_short,
                () -> changeBooking(booking, withdraw));
        dialog.show();
    }

    private void changeBooking(BookingRepository.Booking booking, boolean withdraw) {
        if (actionInProgress || !canUpdateScreen()) return;
        actionInProgress = true;
        if (withdraw) {
            bookingRepository.withdrawRequest(booking.id, new BookingRepository.Callback<Void>() {
                @Override
                public void onSuccess(Void ignored) {
                    actionInProgress = false;
                    if (!canUpdateScreen()) return;
                    displayBookings();
                    Toast.makeText(MyBookingsActivity.this, R.string.db_withdrawn, Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(String message) {
                    actionFailed(message);
                }
            });
        } else {
            bookingRepository.requestCancellation(booking.id,
                    new BookingRepository.Callback<BookingRepository.Booking>() {
                        @Override
                        public void onSuccess(BookingRepository.Booking changed) {
                            actionInProgress = false;
                            if (!canUpdateScreen()) return;
                            displayBookings();
                            BookingDialog dialog = new BookingDialog(R.string.my_cancel_sent,
                                    changed, R.string.my_cancel_waiting, true, true);
                            dialog.primary(android.R.string.ok, null);
                            dialog.show();
                        }

                        @Override
                        public void onError(String message) {
                            actionFailed(message);
                        }
                    });
        }
    }

    private void actionFailed(String message) {
        actionInProgress = false;
        if (!canUpdateScreen()) return;
        displayBookings();
        showError(message);
    }

    private void showError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private final class BookingDialog {
        private final AlertDialog dialog;
        private final View content;

        BookingDialog(int title, BookingRepository.Booking booking, int message,
                      boolean showStatus, boolean success) {
            content = getLayoutInflater().inflate(R.layout.dialog_my_booking, null);
            ((TextView) content.findViewById(R.id.booking_dialog_title)).setText(title);
            ((TextView) content.findViewById(R.id.booking_dialog_room)).setText(booking.roomName);
            ((TextView) content.findViewById(R.id.booking_dialog_date)).setText(dateText(booking.start));
            ((TextView) content.findViewById(R.id.booking_dialog_time)).setText(timeRange(booking));
            if (showStatus) {
                TextView badge = content.findViewById(R.id.booking_dialog_status);
                styleStatus(badge, booking.status);
                badge.setVisibility(View.VISIBLE);
            }
            String explanation = message == 0 ? "" : getString(message);
            if ("rejected".equals(booking.cancellationDecision)) {
                explanation += (explanation.isEmpty() ? "" : "\n\n")
                        + getString(R.string.db_cancellation_refused);
            }
            if (!booking.managerReason.isEmpty()) {
                explanation += (explanation.isEmpty() ? "" : "\n\n")
                        + getString(R.string.db_manager_reason, booking.managerReason);
            }
            if (!explanation.isEmpty()) {
                TextView text = content.findViewById(R.id.booking_dialog_message);
                text.setText(explanation);
                text.setVisibility(View.VISIBLE);
            }
            content.findViewById(R.id.booking_dialog_icon).setVisibility(success ? View.VISIBLE : View.GONE);
            dialog = new AlertDialog.Builder(MyBookingsActivity.this).setView(content).create();
            dialog.setOnDismissListener(window -> openDialogs.remove(dialog));
        }

        void primary(int label, Runnable action) {
            Button button = content.findViewById(R.id.booking_dialog_primary);
            button.setText(label);
            button.setVisibility(View.VISIBLE);
            button.setOnClickListener(view -> {
                dialog.dismiss();
                if (action != null) action.run();
            });
        }

        void secondary(int label) {
            Button button = content.findViewById(R.id.booking_dialog_secondary);
            button.setText(label);
            button.setVisibility(View.VISIBLE);
            button.setOnClickListener(view -> dialog.dismiss());
        }

        void show() {
            if (!canUpdateScreen() || !getLifecycle().getCurrentState()
                    .isAtLeast(Lifecycle.State.STARTED)) return;
            boolean both = content.findViewById(R.id.booking_dialog_primary).getVisibility() == View.VISIBLE
                    && content.findViewById(R.id.booking_dialog_secondary).getVisibility() == View.VISIBLE;
            content.findViewById(R.id.booking_dialog_gap).setVisibility(both ? View.VISIBLE : View.GONE);
            openDialogs.add(dialog);
            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) {
                float density = getResources().getDisplayMetrics().density;
                int width = Math.min(getResources().getDisplayMetrics().widthPixels - Math.round(48 * density),
                        Math.round(480 * density));
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        }
    }

    @Override
    protected void onDestroy() {
        loadVersion++;
        if (bookingRepository != null) bookingRepository.close();
        for (AlertDialog dialog : new ArrayList<>(openDialogs)) dialog.dismiss();
        openDialogs.clear();
        super.onDestroy();
    }
}

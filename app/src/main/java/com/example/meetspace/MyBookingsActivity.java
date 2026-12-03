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
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** Existing local requests with Calendar First cards and cancellation dialogs. */
public class MyBookingsActivity extends AppCompatActivity {
    // Keep these keys and JSON fields compatible with the original app.
    private static final String PREFS = "com.example.meetspace.DEMO";
    private LinearLayout bookingList;
    private TextView emptyText;

    public static void setEmployee(Context context, String email) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("employee", email.trim().toLowerCase(Locale.ROOT)).apply();
    }

    public static String getEmployee(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("employee", "");
    }

    private static String userKey(Context context) {
        return "bookings_" + getEmployee(context);
    }

    private static JSONArray readBookings(Context context) throws JSONException {
        return new JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(userKey(context), "[]"));
    }

    private static void writeBookings(Context context, JSONArray bookings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(userKey(context), bookings.toString()).apply();
    }

    public static boolean saveBooking(Context context, String room, long start, long end) {
        if (getEmployee(context).isEmpty() || end <= start || start <= System.currentTimeMillis()
                || ScheduleActions.hasConflict(context, room, start, end)) return false;
        try {
            JSONArray bookings = readBookings(context);
            JSONObject booking = new JSONObject();
            booking.put("id", UUID.randomUUID().toString());
            booking.put("room", room);
            booking.put("start", start);
            booking.put("end", end);
            booking.put("status", "pending");
            bookings.put(booking);
            writeBookings(context, bookings);
            return true;
        } catch (JSONException exception) {
            return false;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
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
        displayBookings();
    }

    private String dateText(long millis) {
        return new SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH).format(new Date(millis));
    }

    private String timeText(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.ENGLISH).format(new Date(millis));
    }

    private String timeRange(JSONObject booking) throws JSONException {
        return getString(R.string.time_range, timeText(booking.getLong("start")),
                timeText(booking.getLong("end")));
    }

    private int statusLabel(String status) {
        if ("confirmed".equals(status)) return R.string.my_confirmed;
        if ("cancellation_pending".equals(status)) return R.string.my_cancellation_pending;
        return R.string.my_pending;
    }

    private void styleStatus(TextView badge, String status) {
        boolean confirmed = "confirmed".equals(status);
        badge.setText(statusLabel(status));
        badge.setBackgroundResource(confirmed ? R.drawable.bg_available : R.drawable.bg_pending);
        badge.setTextColor(ContextCompat.getColor(this,
                confirmed ? R.color.available_ink : R.color.pending_ink));
    }

    private String bookingDetails(JSONObject booking) throws JSONException {
        return getString(R.string.my_details, booking.getString("room"),
                dateText(booking.getLong("start")), timeText(booking.getLong("start")),
                timeText(booking.getLong("end")), getString(statusLabel(booking.getString("status"))));
    }

    private void displayBookings() {
        bookingList.removeAllViews();
        try {
            JSONArray bookings = readBookings(this);
            emptyText.setText(getString(R.string.my_empty) + "\n\n" + getString(R.string.my_empty_hint));
            emptyText.setVisibility(bookings.length() == 0 ? View.VISIBLE : View.GONE);
            for (int i = bookings.length() - 1; i >= 0; i--) {
                JSONObject booking = bookings.getJSONObject(i);
                View card = getLayoutInflater().inflate(R.layout.item_my_booking, bookingList, false);
                ((TextView) card.findViewById(R.id.my_card_room)).setText(booking.getString("room"));
                ((TextView) card.findViewById(R.id.my_card_date)).setText(dateText(booking.getLong("start")));
                ((TextView) card.findViewById(R.id.my_card_time)).setText(timeRange(booking));
                styleStatus(card.findViewById(R.id.my_card_status), booking.getString("status"));
                card.setContentDescription(bookingDetails(booking) + ". " + getString(R.string.view_details));
                card.setOnClickListener(view -> showBookingDetails(booking));
                bookingList.addView(card);
            }
        } catch (JSONException exception) {
            bookingList.removeAllViews();
            emptyText.setText(R.string.my_error);
            emptyText.setVisibility(View.VISIBLE);
        }
    }

    private void showBookingDetails(JSONObject booking) {
        try {
            BookingDialog dialog = new BookingDialog(R.string.booking_details_title, booking, 0, true, false);
            dialog.secondary(R.string.my_close);
            String status = booking.getString("status");
            if ("pending".equals(status) || "confirmed".equals(status)) {
                dialog.primary(R.string.my_request_cancel, () -> confirmCancellation(booking));
            }
            dialog.show();
        } catch (JSONException exception) {
            showError();
        }
    }

    private void confirmCancellation(JSONObject booking) {
        try {
            String id = booking.getString("id");
            BookingDialog dialog = new BookingDialog(R.string.my_cancel_title, booking,
                    R.string.my_cancel_explanation, false, false);
            dialog.secondary(R.string.my_keep);
            dialog.primary(R.string.my_send_cancel_short, () -> requestCancellation(id));
            dialog.show();
        } catch (JSONException exception) {
            showError();
        }
    }

    private void requestCancellation(String id) {
        try {
            // Re-read the current employee's records before applying the status transition.
            JSONArray bookings = readBookings(this);
            JSONObject changed = null;
            for (int i = 0; i < bookings.length(); i++) {
                JSONObject booking = bookings.getJSONObject(i);
                if (!id.equals(booking.getString("id"))) continue;
                String status = booking.getString("status");
                if ("pending".equals(status) || "confirmed".equals(status)) {
                    booking.put("status", "cancellation_pending");
                    changed = booking;
                }
                break;
            }
            if (changed == null) {
                displayBookings();
                return;
            }
            writeBookings(this, bookings);
            displayBookings();
            BookingDialog dialog = new BookingDialog(R.string.my_cancel_sent, changed,
                    R.string.my_cancel_waiting, true, true);
            dialog.primary(android.R.string.ok, null);
            dialog.show();
        } catch (JSONException exception) {
            showError();
        }
    }

    private void showError() {
        Toast.makeText(this, R.string.my_error, Toast.LENGTH_LONG).show();
    }

    /** One reusable rounded dialog layout for details, confirmation and pending feedback. */
    private final class BookingDialog {
        private final AlertDialog dialog;
        private final View content;

        BookingDialog(int title, JSONObject booking, int message,
                      boolean showStatus, boolean success) throws JSONException {
            content = getLayoutInflater().inflate(R.layout.dialog_my_booking, null);
            ((TextView) content.findViewById(R.id.booking_dialog_title)).setText(title);
            ((TextView) content.findViewById(R.id.booking_dialog_room)).setText(booking.getString("room"));
            ((TextView) content.findViewById(R.id.booking_dialog_date)).setText(dateText(booking.getLong("start")));
            ((TextView) content.findViewById(R.id.booking_dialog_time)).setText(timeRange(booking));
            if (showStatus) {
                TextView badge = content.findViewById(R.id.booking_dialog_status);
                styleStatus(badge, booking.getString("status"));
                badge.setVisibility(View.VISIBLE);
            }
            if (message != 0) {
                TextView text = content.findViewById(R.id.booking_dialog_message);
                text.setText(message);
                text.setVisibility(View.VISIBLE);
            }
            content.findViewById(R.id.booking_dialog_icon).setVisibility(success ? View.VISIBLE : View.GONE);
            dialog = new AlertDialog.Builder(MyBookingsActivity.this).setView(content).create();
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
            boolean both = content.findViewById(R.id.booking_dialog_primary).getVisibility() == View.VISIBLE
                    && content.findViewById(R.id.booking_dialog_secondary).getVisibility() == View.VISIBLE;
            content.findViewById(R.id.booking_dialog_gap).setVisibility(both ? View.VISIBLE : View.GONE);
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
}

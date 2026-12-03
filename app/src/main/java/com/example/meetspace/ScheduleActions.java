package com.example.meetspace;

import android.content.Intent;
import android.content.Context;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import android.text.format.DateFormat;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Date;

/** The original review, submit and pending-approval flow, reused by both screens. */
public final class ScheduleActions {
    private ScheduleActions() { }

    /** Reads the original local booking format without changing its preference keys. */
    public static boolean hasConflict(Context context, String room, long start, long end) {
        if (end <= start) return true;
        try {
            for (Map.Entry<String, ?> entry : context.getSharedPreferences(
                    "com.example.meetspace.DEMO", Context.MODE_PRIVATE).getAll().entrySet()) {
                if (!entry.getKey().startsWith("bookings_") || !(entry.getValue() instanceof String)) continue;
                JSONArray bookings = new JSONArray((String) entry.getValue());
                for (int i = 0; i < bookings.length(); i++) {
                    JSONObject booking = bookings.getJSONObject(i);
                    String status = booking.getString("status");
                    boolean reservesRoom = "pending".equals(status) || "confirmed".equals(status)
                            || "cancellation_pending".equals(status);
                    if (reservesRoom && room.equals(booking.getString("room"))
                            && start < booking.getLong("end") && end > booking.getLong("start"))
                        return true;
                }
            }
            return false;
        } catch (JSONException exception) {
            return true;
        }
    }

    public static void review(AppCompatActivity activity, String room, long start, long end,
                              Runnable refresh) {
        if (start <= System.currentTimeMillis() || end <= start) {
            message(activity, R.string.booking_error_past);
            refresh.run();
            return;
        }
        if (hasConflict(activity, room, start, end)) {
            message(activity, R.string.booking_conflict);
            refresh.run();
            return;
        }
        String period = activity.getString(R.string.booking_period,
                DateFormat.getDateFormat(activity).format(new Date(start)),
                DateFormat.getTimeFormat(activity).format(new Date(start)),
                DateFormat.getTimeFormat(activity).format(new Date(end)));
        String details = activity.getString(R.string.booking_selected_detail, room, period);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.request_review_title).setMessage(details)
                .setNegativeButton(R.string.request_back, null)
                .setPositiveButton(R.string.request_submit, (dialog, which) -> {
                    // Recheck after the review dialog: selection may have become stale.
                    if (start <= System.currentTimeMillis()) {
                        message(activity, R.string.booking_error_past);
                        refresh.run();
                        return;
                    }
                    if (hasConflict(activity, room, start, end)) {
                        message(activity, R.string.booking_conflict);
                        refresh.run();
                        return;
                    }
                    if (!MyBookingsActivity.saveBooking(activity, room, start, end)) {
                        message(activity, R.string.my_error);
                        return;
                    }
                    refresh.run();
                    new AlertDialog.Builder(activity).setTitle(R.string.request_sent_title)
                            .setMessage(activity.getString(R.string.request_sent_message, details))
                            .setNegativeButton(android.R.string.ok, null)
                            .setPositiveButton(R.string.my_view, (window, action) ->
                                    activity.startActivity(new Intent(activity, MyBookingsActivity.class)))
                            .show();
                }).show();
    }

    private static void message(AppCompatActivity activity, int text) {
        new AlertDialog.Builder(activity).setMessage(text)
                .setPositiveButton(android.R.string.ok, null).show();
    }
}

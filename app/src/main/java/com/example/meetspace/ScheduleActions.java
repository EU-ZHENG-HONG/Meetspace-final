package com.example.meetspace;

import android.content.Intent;
import android.text.format.DateFormat;
import android.widget.Button;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;

import java.util.Date;

/** Review and submission flow shared by the two Employee booking screens. */
public final class ScheduleActions implements AutoCloseable {
    private final AppCompatActivity activity;
    private final BookingRepository repository;
    private final Runnable refresh;
    private AlertDialog activeDialog;
    private boolean submitting;
    private boolean closed;

    public ScheduleActions(AppCompatActivity activity, BookingRepository repository,
                           Runnable refresh) {
        this.activity = activity;
        this.repository = repository;
        this.refresh = refresh;
    }

    public void review(BookingRepository.Room room, long start, long end) {
        if (!canShowDialog() || submitting
                || (activeDialog != null && activeDialog.isShowing())) return;
        if (start <= System.currentTimeMillis() || end <= start) {
            showMessage(R.string.db_request_failed,
                    activity.getString(R.string.booking_error_past));
            refresh.run();
            return;
        }
        String period = activity.getString(R.string.booking_period,
                DateFormat.getDateFormat(activity).format(new Date(start)),
                DateFormat.getTimeFormat(activity).format(new Date(start)),
                DateFormat.getTimeFormat(activity).format(new Date(end)));
        String details = activity.getString(R.string.booking_selected_detail, room.name, period);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.request_review_title)
                .setMessage(details)
                .setNegativeButton(R.string.request_back, null)
                .setPositiveButton(R.string.request_submit, null)
                .create();
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (submitting) return;
            submitting = true;
            Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            submit.setEnabled(false);
            submit.setText(R.string.db_sending);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            dialog.setCancelable(false);
            dialog.setCanceledOnTouchOutside(false);
            repository.requestBooking(room.id, start, end,
                    new BookingRepository.Callback<BookingRepository.Booking>() {
                        @Override
                        public void onSuccess(BookingRepository.Booking booking) {
                            if (closed) return;
                            submitting = false;
                            dialog.dismiss();
                            refresh.run();
                            if (!canShowDialog()) return;
                            show(new AlertDialog.Builder(activity)
                                    .setTitle(R.string.request_sent_title)
                                    .setMessage(activity.getString(R.string.request_sent_message, details))
                                    .setNegativeButton(android.R.string.ok, null)
                                    .setPositiveButton(R.string.my_view, (window, action) ->
                                            activity.startActivity(new Intent(activity, MyBookingsActivity.class)
                                                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP)))
                                    .create());
                        }

                        @Override
                        public void onError(String message) {
                            if (closed) return;
                            submitting = false;
                            dialog.dismiss();
                            refresh.run();
                            showMessage(R.string.db_request_failed, message);
                        }
                    });
        });
    }

    private boolean canShowDialog() {
        return !closed && !activity.isFinishing() && !activity.isDestroyed()
                && SessionManager.getInstance().isEmployee()
                && activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    private void showMessage(int title, String message) {
        if (!canShowDialog()) return;
        show(new AlertDialog.Builder(activity).setTitle(title).setMessage(message)
                .setPositiveButton(android.R.string.ok, null).create());
    }

    private void show(AlertDialog dialog) {
        if (activeDialog != null) activeDialog.dismiss();
        activeDialog = dialog;
        dialog.setOnDismissListener(window -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        dialog.show();
    }

    @Override
    public void close() {
        closed = true;
        if (activeDialog != null) activeDialog.dismiss();
        activeDialog = null;
    }
}

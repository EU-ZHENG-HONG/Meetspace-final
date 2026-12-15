package com.example.meetspace;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import androidx.annotation.NonNull;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;

import java.util.Calendar;

public class RoomReservationActivity extends AppCompatActivity {

    private final List<BookingRepository.Room> rooms = new ArrayList<>();
    private final List<BookingRepository.TimeRange> reservedPeriods = new ArrayList<>();
    private BookingRepository bookingRepository;
    private ScheduleActions bookingActions;
    private boolean scheduleReady;
    private String scheduleError;
    private int loadVersion;
    private int selectedRoom = 0;
    private int year = -1;
    private int month = -1;
    private int day = -1;
    private int startMinutes = -1;
    private int endMinutes = -1;
    private Button dateButton;
    private Button startButton;
    private Button endButton;
    private TextView errorText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!RoleGuard.requireEmployee(this)) return;
        bookingRepository = new BookingRepository(this);
        bookingActions = new ScheduleActions(this, bookingRepository, this::reloadSchedule);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_room_reservation);
        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.reservation_root),
                (view, insets) -> {
                    Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout());
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                    return insets;
                });
        Calendar today = Calendar.getInstance();
        year = today.get(Calendar.YEAR);
        month = today.get(Calendar.MONTH);
        day = today.get(Calendar.DAY_OF_MONTH);

        dateButton = findViewById(R.id.booking_date);
        startButton = findViewById(R.id.booking_start);
        endButton = findViewById(R.id.booking_end);
        errorText = findViewById(R.id.booking_error);

        if (savedInstanceState != null) {
            selectedRoom = Math.max(0, savedInstanceState.getInt("room", 0));
            year = savedInstanceState.getInt("year", year);
            month = savedInstanceState.getInt("month", month);
            day = savedInstanceState.getInt("day", day);
            startMinutes = savedInstanceState.getInt("start", -1);
            endMinutes = savedInstanceState.getInt("end", -1);
        }
        updateButtons();
        findViewById(R.id.nav_home).setSelected(true);
        findViewById(R.id.open_my_bookings).setOnClickListener(v ->
                startActivity(new Intent(this, MyBookingsActivity.class)));
        AppNavigation.bind(this, R.id.nav_home);

        dateButton.setOnClickListener(view -> {
            if (getSupportFragmentManager().findFragmentByTag("date_picker") == null) {
                new BookingDatePicker().show(getSupportFragmentManager(), "date_picker");
            }
        });
        startButton.setOnClickListener(view -> showTimePicker(true));
        endButton.setOnClickListener(view -> showTimePicker(false));
        findViewById(R.id.booking_search).setOnClickListener(view -> viewRooms());
        findViewById(R.id.week_previous).setOnClickListener(v -> moveWeek(-1));
        findViewById(R.id.week_next).setOnClickListener(v -> moveWeek(1));
        findViewById(R.id.request_selected).setOnClickListener(v -> {
            if (!scheduleReady || rooms.isEmpty()
                    || startMinutes < 0 || endMinutes <= startMinutes) return;
            long start = atMinutes(startMinutes);
            long end = atMinutes(endMinutes);
            if (start > System.currentTimeMillis() && end > start) {
                bookingActions.review(rooms.get(selectedRoom), start, end);
            } else {
                updateButtons();
            }
        });
    }


    private void showTimePicker(boolean isStart) {
        if (getSupportFragmentManager().findFragmentByTag("time_picker") != null) {
            return;
        }
        Bundle args = new Bundle();
        args.putBoolean("is_start", isStart);
        BookingTimePicker picker = new BookingTimePicker();
        picker.setArguments(args);
        picker.show(getSupportFragmentManager(), "time_picker");
    }

    private void updateButtons() {
        if (year >= 0) {
            Calendar date = Calendar.getInstance();
            date.clear();
            date.set(year, month, day);
            dateButton.setText(new SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).format(date.getTime()));
            dateButton.setContentDescription(getString(R.string.pick_date) + ", "
                    + DateFormat.getLongDateFormat(this).format(date.getTime()));
            ((TextView) findViewById(R.id.schedule_date_label)).setText(
                    DateFormat.getLongDateFormat(this).format(date.getTime()));
        }
        if (startMinutes >= 0) {
            startButton.setText(formatTime(startMinutes));
        }
        if (endMinutes >= 0) {
            endButton.setText(formatTime(endMinutes));
        }
        errorText.setVisibility(View.GONE);
        startButton.setContentDescription(getString(R.string.booking_start_label) + ", " + startButton.getText());
        endButton.setContentDescription(getString(R.string.booking_end_label) + ", " + endButton.getText());
        renderCalendar();
        renderRooms();
        renderSlots();
        long start = atMinutes(startMinutes);
        long end = atMinutes(endMinutes);
        boolean invalidClock = (startMinutes >= 0 && start == BookingTimes.INVALID)
                || (endMinutes >= 0 && end == BookingTimes.INVALID);
        boolean valid = !invalidClock && start > System.currentTimeMillis() && end > start;
        boolean conflict = valid && scheduleReady && isReserved(start, end);
        findViewById(R.id.request_selected).setEnabled(
                valid && scheduleReady && !rooms.isEmpty() && !conflict);
        TextView summary = findViewById(R.id.selection_summary);
        summary.setText(!rooms.isEmpty() && startMinutes >= 0 && endMinutes >= 0
                ? getString(R.string.selected_period, rooms.get(selectedRoom).name, formatTime(startMinutes), formatTime(endMinutes))
                : getString(R.string.selected_prompt));
        if (invalidClock)
            showError(R.string.booking_error_invalid_time);
        else if (startMinutes >= 0 && endMinutes >= 0 && end <= start)
            showError(R.string.booking_error_order);
        else if (startMinutes >= 0 && start <= System.currentTimeMillis())
            showError(R.string.booking_error_past);
        else if (conflict) showError(R.string.booking_conflict);
        else if (!scheduleReady) {
            errorText.setText(scheduleError == null ? getString(R.string.db_loading_rooms) : scheduleError);
            errorText.setVisibility(View.VISIBLE);
        }
    }

    private String formatTime(int minutes) {
        Calendar value = Calendar.getInstance();
        value.set(2000, Calendar.JANUARY, 1, minutes / 60, minutes % 60, 0);
        return DateFormat.getTimeFormat(this).format(value.getTime());
    }

    private void showError(int message) {
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
    }

    private void viewRooms() {
        if (year < 0) {
            showError(R.string.booking_error_date);
            return;
        }
        if (startMinutes < 0) {
            showError(R.string.booking_error_start);
            return;
        }
        if (endMinutes < 0) {
            showError(R.string.booking_error_end);
            return;
        }
        long start = atMinutes(startMinutes);
        long end = atMinutes(endMinutes);
        if (start == BookingTimes.INVALID || end == BookingTimes.INVALID) {
            showError(R.string.booking_error_invalid_time);
            return;
        }
        if (end <= start) {
            showError(R.string.booking_error_order);
            return;
        }
        if (start <= System.currentTimeMillis()) {
            showError(R.string.booking_error_past);
            return;
        }
        Intent intent = new Intent(this, AvailableRoomsActivity.class);
        intent.putExtra(AvailableRoomsActivity.EXTRA_START, start);
        intent.putExtra(AvailableRoomsActivity.EXTRA_END, end);
        startActivity(intent);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt("room", selectedRoom);
        outState.putInt("year", year);
        outState.putInt("month", month);
        outState.putInt("day", day);
        outState.putInt("start", startMinutes);
        outState.putInt("end", endMinutes);
        super.onSaveInstanceState(outState);
    }


    @Override protected void onResume() {
        super.onResume();
        if (!RoleGuard.requireEmployee(this)) return;
        if (dateButton != null) reloadSchedule();
    }

    private Calendar selectedDate() {
        Calendar date = Calendar.getInstance();
        date.clear();
        date.set(year, month, day);
        return date;
    }

    private long atMinutes(int minutes) {
        return BookingTimes.onDate(TimeZone.getDefault(), year, month, day, minutes);
    }

    private Calendar today() {
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0); today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0); today.set(Calendar.MILLISECOND, 0);
        return today;
    }

    private void setDate(Calendar date) {
        year = date.get(Calendar.YEAR); month = date.get(Calendar.MONTH);
        day = date.get(Calendar.DAY_OF_MONTH);
        reloadSchedule();
    }

    private void moveWeek(int amount) {
        Calendar date = selectedDate();
        date.add(Calendar.DAY_OF_MONTH, amount * 7);
        Calendar minimum = today();
        setDate(date.before(minimum) ? minimum : date);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private AppCompatButton chip(String label, boolean selected) {
        AppCompatButton button = new AppCompatButton(this);
        button.setAllCaps(false); button.setText(label); button.setTextSize(14);
        button.setBackgroundTintList(null);
        button.setBackgroundResource(selected ? R.drawable.bg_coral : R.drawable.bg_soft);
        button.setTextColor(ContextCompat.getColor(this, selected ? R.color.white : R.color.ink));
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setSelected(selected); button.setStateListAnimator(null);
        return button;
    }

    private void renderCalendar() {
        LinearLayout strip = findViewById(R.id.date_strip);
        strip.removeAllViews();
        Calendar first = selectedDate();
        first.add(Calendar.DAY_OF_MONTH, -((first.get(Calendar.DAY_OF_WEEK) + 5) % 7));
        Calendar minimum = today();
        Calendar previous = (Calendar) first.clone();
        previous.add(Calendar.DAY_OF_MONTH, -1);
        findViewById(R.id.week_previous).setEnabled(!previous.before(minimum));
        for (int i = 0; i < 7; i++) {
            Calendar date = (Calendar) first.clone();
            date.add(Calendar.DAY_OF_MONTH, i);
            boolean selected = date.get(Calendar.YEAR) == year && date.get(Calendar.MONTH) == month
                    && date.get(Calendar.DAY_OF_MONTH) == day;
            AppCompatButton cell = chip(new SimpleDateFormat("EEE\nd", Locale.ENGLISH).format(date.getTime()), selected);
            cell.setMinWidth(dp(54));
            cell.setMinHeight(dp(72));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(dp(6));
            cell.setContentDescription(DateFormat.getLongDateFormat(this).format(date.getTime()));
            cell.setEnabled(!date.before(minimum));
            if (!cell.isEnabled()) cell.setAlpha(0.4f);
            cell.setOnClickListener(v -> setDate(date));
            strip.addView(cell, params);
            if (selected) {
                HorizontalScrollView scroll = (HorizontalScrollView) strip.getParent();
                cell.post(() -> scroll.smoothScrollTo(Math.max(0, cell.getLeft() - dp(100)), 0));
            }
        }
    }

    private void renderRooms() {
        LinearLayout tabs = findViewById(R.id.room_tabs);
        tabs.removeAllViews();
        for (int i = 0; i < rooms.size(); i++) {
            final int index = i;
            AppCompatButton tab = chip(rooms.get(i).name, i == selectedRoom);
            tab.setMinHeight(dp(48));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(dp(8));
            tab.setOnClickListener(v -> { selectedRoom = index; reloadSchedule(); });
            tabs.addView(tab, params);
        }
    }

    private void renderSlots() {
        LinearLayout list = findViewById(R.id.slot_list);
        list.removeAllViews();
        // Shortcut slots; custom start/end controls also support other same-day times.
        for (int hour = 9; hour < 18; hour++) {
            final int from = hour * 60, to = from + 60;
            long start = atMinutes(from), end = atMinutes(to);
            boolean invalid = start == BookingTimes.INVALID || end == BookingTimes.INVALID;
            boolean past = !invalid && start <= System.currentTimeMillis();
            boolean reserved = scheduleReady && !past && !invalid && isReserved(start, end);
            boolean available = scheduleReady && !rooms.isEmpty() && !past && !reserved && !invalid;
            boolean selected = available && startMinutes == from && endMinutes == to;
            View row = getLayoutInflater().inflate(R.layout.item_schedule_slot, list, false);
            String range = getString(R.string.time_range, formatTime(from), formatTime(to));
            ((TextView) row.findViewById(R.id.slot_time)).setText(range);
            TextView badge = row.findViewById(R.id.slot_status);
            int status = !scheduleReady ? R.string.db_loading_short
                    : past ? R.string.past_slot : reserved || invalid ? R.string.unavailable : R.string.available;
            badge.setText(status);
            badge.setBackgroundResource(available ? R.drawable.bg_available : R.drawable.bg_unavailable);
            badge.setTextColor(ContextCompat.getColor(this, available ? R.color.available_ink : R.color.muted));
            row.setBackgroundResource(selected ? R.drawable.bg_selected : R.drawable.bg_card);
            row.setSelected(selected);
            row.setContentDescription(getString(R.string.slot_accessibility, range, getString(status)));
            row.setFocusable(available); row.setEnabled(available);
            if (past) row.setAlpha(0.55f);
            if (available) row.setOnClickListener(v -> {
                startMinutes = from; endMinutes = to; updateButtons();
            });
            list.addView(row);
        }
    }

    private boolean canUpdateScreen() {
        return !isFinishing() && !isDestroyed()
                && SessionManager.getInstance().isEmployee();
    }

    private boolean isReserved(long start, long end) {
        for (BookingRepository.TimeRange period : reservedPeriods) {
            if (start < period.end && end > period.start) return true;
        }
        return false;
    }

    private void reloadSchedule() {
        if (bookingRepository == null || !canUpdateScreen()) return;
        final int version = ++loadVersion;
        scheduleReady = false;
        scheduleError = null;
        reservedPeriods.clear();
        updateButtons();
        Calendar first = selectedDate();
        Calendar next = (Calendar) first.clone();
        next.add(Calendar.DAY_OF_MONTH, 1);
        long start = first.getTimeInMillis();
        long end = next.getTimeInMillis();
        bookingRepository.listRooms(start, end,
                new BookingRepository.Callback<List<BookingRepository.Room>>() {
                    @Override
                    public void onSuccess(List<BookingRepository.Room> result) {
                        if (!canUpdateScreen() || version != loadVersion) return;
                        rooms.clear();
                        rooms.addAll(result);
                        if (rooms.isEmpty()) {
                            scheduleError = getString(R.string.db_no_rooms);
                            updateButtons();
                            return;
                        }
                        selectedRoom = Math.min(selectedRoom, rooms.size() - 1);
                        bookingRepository.listRoomSchedule(rooms.get(selectedRoom).id, start, end,
                                new BookingRepository.Callback<List<BookingRepository.TimeRange>>() {
                                    @Override
                                    public void onSuccess(List<BookingRepository.TimeRange> periods) {
                                        if (!canUpdateScreen() || version != loadVersion) return;
                                        reservedPeriods.clear();
                                        reservedPeriods.addAll(periods);
                                        scheduleReady = true;
                                        updateButtons();
                                    }

                                    @Override
                                    public void onError(String message) {
                                        if (!canUpdateScreen() || version != loadVersion) return;
                                        scheduleError = message;
                                        updateButtons();
                                    }
                                });
                    }

                    @Override
                    public void onError(String message) {
                        if (!canUpdateScreen() || version != loadVersion) return;
                        scheduleError = message;
                        updateButtons();
                    }
                });
    }

    @Override
    protected void onDestroy() {
        loadVersion++;
        if (bookingActions != null) bookingActions.close();
        if (bookingRepository != null) bookingRepository.close();
        super.onDestroy();
    }

    public static class BookingDatePicker extends DialogFragment {
        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            RoomReservationActivity owner = (RoomReservationActivity) requireActivity();
            Calendar initial = Calendar.getInstance();
            if (owner.year >= 0) {
                initial.set(owner.year, owner.month, owner.day);
            }
            DatePickerDialog dialog = new DatePickerDialog(owner,
                    (picker, pickedYear, pickedMonth, pickedDay) -> {
                        owner.year = pickedYear;
                        owner.month = pickedMonth;
                        owner.day = pickedDay;
                        owner.reloadSchedule();
                    }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH),
                    initial.get(Calendar.DAY_OF_MONTH));
            Calendar today = Calendar.getInstance();
            today.set(Calendar.HOUR_OF_DAY, 0);
            today.set(Calendar.MINUTE, 0);
            today.set(Calendar.SECOND, 0);
            today.set(Calendar.MILLISECOND, 0);
            dialog.getDatePicker().setMinDate(today.getTimeInMillis());
            return dialog;
        }
    }

    public static class BookingTimePicker extends DialogFragment {
        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            RoomReservationActivity owner = (RoomReservationActivity) requireActivity();
            boolean isStart = requireArguments().getBoolean("is_start");
            int initial = isStart ? owner.startMinutes : owner.endMinutes;
            if (initial < 0) {
                initial = isStart ? 9 * 60 : Math.min(
                        owner.startMinutes >= 0 ? owner.startMinutes + 60 : 10 * 60, 1439);
            }
            return new TimePickerDialog(owner, (picker, hour, minute) -> {
                if (isStart) {
                    owner.startMinutes = hour * 60 + minute;
                } else {
                    owner.endMinutes = hour * 60 + minute;
                }
                owner.updateButtons();
            }, initial / 60, initial % 60, DateFormat.is24HourFormat(owner));
        }
    }
}

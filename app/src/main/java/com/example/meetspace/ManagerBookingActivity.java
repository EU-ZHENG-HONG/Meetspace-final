package com.example.meetspace;

import android.app.Application;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/** Manager reservation form. The repository checks the selected account and availability again. */
public final class ManagerBookingActivity extends AppCompatActivity {
    static final String EXTRA_OWN_BOOKING = "own_booking";

    private final Calendar day = Calendar.getInstance();
    private int startMinute = 9 * 60;
    private int endMinute = 10 * 60;
    private String ownerId;
    private String ownerUsername;
    private String ownerLabel;
    private boolean requestedRooms;
    private boolean loadingRooms;
    private boolean loadingOwners;
    private int roomRequest;
    private long reviewRoomId = -1;
    private final UserRepository users = new UserRepository();
    private BookingModel model;
    private LinearLayout roomList;
    private TextView status;
    private Dialog openDialog;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!RoleGuard.requireManager(this)) return;
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_manager_booking);
        if (getSupportActionBar() != null) getSupportActionBar().hide();
        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.manager_booking_root), (view, insets) -> {
                    Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout());
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                    return insets;
                });
        model = new ViewModelProvider(this).get(BookingModel.class);
        roomList = findViewById(R.id.manager_booking_rooms);
        status = findViewById(R.id.manager_booking_status);
        if (state == null) {
            day.add(Calendar.DATE, 1);
        } else {
            day.setTimeInMillis(state.getLong("day"));
            startMinute = state.getInt("start");
            endMinute = state.getInt("end");
            ownerId = state.getString("owner_id");
            ownerUsername = state.getString("owner_username");
            ownerLabel = state.getString("owner_label");
            requestedRooms = state.getBoolean("requested_rooms");
            reviewRoomId = state.getLong("review_room", -1);
        }
        findViewById(R.id.manager_booking_back).setOnClickListener(view -> finish());
        findViewById(R.id.manager_booking_owner).setOnClickListener(view -> chooseOwner());
        findViewById(R.id.manager_booking_date).setOnClickListener(view -> chooseDate());
        findViewById(R.id.manager_booking_start).setOnClickListener(view -> chooseTime(true));
        findViewById(R.id.manager_booking_end).setOnClickListener(view -> chooseTime(false));
        findViewById(R.id.manager_booking_search).setOnClickListener(view -> loadRooms());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!model.isSaving()) finish();
            }
        });
        model.submission.observe(this, this::renderSubmission);
        renderForm();
        if (requestedRooms && !model.isSaving()) loadRooms();
    }

    @Override
    protected void onResume() {
        super.onResume();
        RoleGuard.requireManager(this);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putLong("day", day.getTimeInMillis());
        state.putInt("start", startMinute);
        state.putInt("end", endMinute);
        state.putString("owner_id", ownerId);
        state.putString("owner_username", ownerUsername);
        state.putString("owner_label", ownerLabel);
        state.putBoolean("requested_rooms", requestedRooms);
        state.putLong("review_room", reviewRoomId);
        super.onSaveInstanceState(state);
    }

    private void chooseDate() {
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, date) -> {
            day.set(year, month, date);
            periodChanged();
        }, day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH));
        picker.getDatePicker().setMinDate(System.currentTimeMillis());
        showDialog(picker);
    }

    private void chooseTime(boolean start) {
        int minutes = start ? startMinute : endMinute;
        TimePickerDialog picker = new TimePickerDialog(this, (view, hour, minute) -> {
            if (start) startMinute = hour * 60 + minute;
            else endMinute = hour * 60 + minute;
            periodChanged();
        }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(this));
        picker.setTitle(start ? R.string.booking_start_label : R.string.booking_end_label);
        showDialog(picker);
    }

    private void periodChanged() {
        roomRequest++;
        loadingRooms = false;
        requestedRooms = false;
        reviewRoomId = -1;
        roomList.removeAllViews();
        status.setVisibility(View.GONE);
        renderForm();
    }

    private void chooseOwner() {
        if (!canUpdateScreen() || model.isSaving() || loadingOwners) return;
        showDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.manager_booking_choose_owner)
                .setItems(new CharSequence[]{
                        getString(R.string.manager_booking_self, SessionManager.getInstance().getUsername()),
                        getString(R.string.manager_booking_other)
                }, (dialog, choice) -> {
                    if (choice == 0) setOwner(null);
                    else loadOwners();
                })
                .create());
    }

    private void loadOwners() {
        loadingOwners = true;
        renderForm();
        users.listUsers(new UserRepository.Callback<List<UserRepository.Account>>() {
            @Override
            public void onSuccess(List<UserRepository.Account> accounts) {
                if (!canUpdateScreen()) return;
                loadingOwners = false;
                renderForm();
                String myUsername = SessionManager.getInstance().getUsername();
                List<UserRepository.Account> choices = new ArrayList<>();
                List<CharSequence> labels = new ArrayList<>();
                for (UserRepository.Account account : accounts) {
                    if (myUsername.equals(account.username)
                            || (!SessionManager.ROLE_EMPLOYEE.equals(account.role)
                            && !SessionManager.ROLE_MANAGER.equals(account.role))) continue;
                    choices.add(account);
                    labels.add(account.displayName());
                }
                AlertDialog.Builder dialog = new AlertDialog.Builder(ManagerBookingActivity.this)
                        .setTitle(R.string.manager_booking_other)
                        .setNegativeButton(android.R.string.cancel, null);
                if (choices.isEmpty()) dialog.setMessage(R.string.manager_booking_no_users);
                else dialog.setItems(labels.toArray(new CharSequence[0]),
                        (window, index) -> setOwner(choices.get(index)));
                showDialog(dialog.create());
            }

            @Override
            public void onError(String message) {
                if (!canUpdateScreen()) return;
                loadingOwners = false;
                renderForm();
                showDialog(new AlertDialog.Builder(ManagerBookingActivity.this)
                        .setTitle(R.string.manager_booking_users_error)
                        .setMessage(message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.manager_booking_retry, (window, which) -> loadOwners())
                        .create());
            }
        });
    }

    private void setOwner(UserRepository.Account account) {
        ownerId = account == null ? null : account.id;
        ownerUsername = account == null ? null : account.username;
        ownerLabel = account == null ? null : account.displayName();
        renderForm();
    }

    private void loadRooms() {
        if (model.isSaving() || loadingRooms) return;
        roomList.removeAllViews();
        final long start = localTime(startMinute);
        final long end = localTime(endMinute);
        if (start == BookingTimes.INVALID || end == BookingTimes.INVALID) {
            showStatus(getString(R.string.booking_error_invalid_time));
            return;
        }
        if (end <= start) {
            showStatus(getString(R.string.booking_error_order));
            return;
        }
        if (start <= System.currentTimeMillis()) {
            showStatus(getString(R.string.booking_error_past));
            return;
        }

        requestedRooms = true;
        loadingRooms = true;
        final int request = ++roomRequest;
        showStatus(getString(R.string.db_loading_rooms));
        renderForm();
        model.repository.listRooms(start, end, new BookingRepository.Callback<List<BookingRepository.Room>>() {
            @Override
            public void onSuccess(List<BookingRepository.Room> rooms) {
                if (!canUpdateScreen() || request != roomRequest) return;
                loadingRooms = false;
                renderForm();
                status.setVisibility(View.GONE);
                BookingRepository.Room restoreReview = null;
                for (BookingRepository.Room room : rooms) {
                    addRoom(room, start, end);
                    if (room.available && room.id == reviewRoomId) restoreReview = room;
                }
                reviewRoomId = -1;
                if (restoreReview != null) review(restoreReview, start, end);
            }

            @Override
            public void onError(String message) {
                if (!canUpdateScreen() || request != roomRequest) return;
                loadingRooms = false;
                reviewRoomId = -1;
                showStatus(message);
                renderForm();
            }
        });
    }

    private void addRoom(BookingRepository.Room room, long start, long end) {
        View card = getLayoutInflater().inflate(R.layout.item_room_card, roomList, false);
        ((TextView) card.findViewById(R.id.room_title)).setText(room.name);
        TextView availability = card.findViewById(R.id.room_status);
        if (!room.available) {
            availability.setText(R.string.unavailable);
            availability.setBackgroundResource(R.drawable.bg_unavailable);
            availability.setTextColor(ContextCompat.getColor(this, R.color.muted));
        }
        ((TextView) card.findViewById(R.id.room_period)).setText(periodText(start, end));
        Button button = card.findViewById(R.id.room_request);
        button.setVisibility(room.available ? View.VISIBLE : View.GONE);
        button.setText(R.string.manager_booking_review);
        button.setContentDescription(getString(R.string.manager_booking_review_room, room.name));
        button.setOnClickListener(view -> review(room, start, end));
        roomList.addView(card);
    }

    private void review(BookingRepository.Room room, long start, long end) {
        if (!canUpdateScreen() || model.isSaving() || loadingOwners) return;
        if (start <= System.currentTimeMillis()) {
            loadRooms();
            return;
        }
        reviewRoomId = room.id;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.manager_booking_review)
                .setMessage(getString(R.string.manager_booking_details,
                        ownerLabel == null ? SessionManager.getInstance().getUsername() : ownerLabel,
                        room.name, periodText(start, end)))
                .setNegativeButton(R.string.request_back, null)
                .setPositiveButton(R.string.manager_booking_confirm, (window, which) ->
                        model.confirm(room.id, start, end, ownerId, ownerUsername))
                .create();
        showDialog(dialog);
        dialog.setOnDismissListener(window -> {
            reviewRoomId = -1;
            if (openDialog == dialog) openDialog = null;
        });
    }

    private void renderSubmission(BookingModel.Submission submission) {
        if (!canUpdateScreen()) return;
        renderForm();
        if (submission == null) return;
        if (submission.saving) {
            roomList.removeAllViews();
            showStatus(getString(R.string.mgr_processing));
        } else if (submission.booking != null) {
            Toast.makeText(this, R.string.manager_booking_saved, Toast.LENGTH_SHORT).show();
            boolean own = SessionManager.getInstance().getUserId().equals(submission.booking.ownerId);
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_OWN_BOOKING, own));
            finish();
        } else {
            model.submission.setValue(null);
            loadRooms();
            showDialog(new AlertDialog.Builder(this)
                    .setTitle(R.string.manager_booking_failed)
                    .setMessage(submission.error)
                    .setPositiveButton(android.R.string.ok, null)
                    .create());
        }
    }

    private void renderForm() {
        String name = ownerLabel == null
                ? getString(R.string.manager_booking_self, SessionManager.getInstance().getUsername())
                : ownerLabel;
        Button owner = findViewById(R.id.manager_booking_owner);
        owner.setText(loadingOwners ? getString(R.string.manager_booking_loading_users)
                : getString(R.string.mgr_owner, name));
        boolean editable = !model.isSaving();
        owner.setEnabled(editable && !loadingOwners);
        ((Button) findViewById(R.id.manager_booking_date)).setText(getString(
                R.string.manager_booking_date_value, DateFormat.getMediumDateFormat(this).format(day.getTime())));
        ((Button) findViewById(R.id.manager_booking_start)).setText(getString(
                R.string.manager_booking_start_value, formatClock(startMinute)));
        ((Button) findViewById(R.id.manager_booking_end)).setText(getString(
                R.string.manager_booking_end_value, formatClock(endMinute)));
        for (int id : new int[]{R.id.manager_booking_date, R.id.manager_booking_start,
                R.id.manager_booking_end, R.id.manager_booking_back}) {
            findViewById(id).setEnabled(editable);
        }
        findViewById(R.id.manager_booking_search).setEnabled(editable && !loadingRooms);
    }

    private String formatClock(int minutes) {
        Calendar clock = Calendar.getInstance();
        clock.set(2000, Calendar.JANUARY, 1, minutes / 60, minutes % 60, 0);
        return DateFormat.getTimeFormat(this).format(clock.getTime());
    }

    private String periodText(long start, long end) {
        return getString(R.string.booking_period,
                DateFormat.getMediumDateFormat(this).format(new Date(start)),
                DateFormat.getTimeFormat(this).format(new Date(start)),
                DateFormat.getTimeFormat(this).format(new Date(end)));
    }

    private long localTime(int minutes) {
        return BookingTimes.onDate(day.getTimeZone(), day.get(Calendar.YEAR),
                day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH), minutes);
    }

    private void showStatus(String message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private boolean canUpdateScreen() {
        return !isFinishing() && !isDestroyed() && SessionManager.getInstance().isManager();
    }

    private void showDialog(Dialog dialog) {
        if (!canUpdateScreen()) return;
        if (openDialog != null) openDialog.dismiss();
        openDialog = dialog;
        dialog.setOnDismissListener(window -> {
            if (openDialog == dialog) openDialog = null;
        });
        dialog.show();
    }

    @Override
    protected void onDestroy() {
        roomRequest++;
        users.close();
        if (openDialog != null) openDialog.dismiss();
        super.onDestroy();
    }

    public static final class BookingModel extends AndroidViewModel {
        private static final class Submission {
            final boolean saving;
            final BookingRepository.Booking booking;
            final String error;

            Submission(boolean saving, BookingRepository.Booking booking, String error) {
                this.saving = saving;
                this.booking = booking;
                this.error = error;
            }
        }

        final BookingRepository repository;
        final MutableLiveData<Submission> submission = new MutableLiveData<>();

        public BookingModel(@NonNull Application application) {
            super(application);
            repository = new BookingRepository(application);
        }

        boolean isSaving() {
            Submission current = submission.getValue();
            return current != null && current.saving;
        }

        void confirm(long roomId, long start, long end, String ownerId, String ownerUsername) {
            if (isSaving()) return;
            submission.setValue(new Submission(true, null, null));
            repository.createManagerBooking(roomId, start, end, ownerId, ownerUsername,
                    new BookingRepository.Callback<BookingRepository.Booking>() {
                        @Override
                        public void onSuccess(BookingRepository.Booking booking) {
                            submission.setValue(new Submission(false, booking, null));
                        }

                        @Override
                        public void onError(String message) {
                            submission.setValue(new Submission(false, null, message));
                        }
                    });
        }

        @Override
        protected void onCleared() {
            repository.close();
        }
    }
}

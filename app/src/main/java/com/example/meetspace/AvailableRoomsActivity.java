package com.example.meetspace;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Available rooms for the chosen period, using the original device-local requests. */
public class AvailableRoomsActivity extends AppCompatActivity {
    public static final String EXTRA_START = "com.example.meetspace.START_TIME";
    public static final String EXTRA_END = "com.example.meetspace.END_TIME";

    private long startMillis;
    private long endMillis;
    private String period;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_available_rooms);

        if (getSupportActionBar() != null) getSupportActionBar().hide();
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rooms_root), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        startMillis = getIntent().getLongExtra(EXTRA_START, -1L);
        endMillis = getIntent().getLongExtra(EXTRA_END, -1L);
        if (startMillis < 0 || endMillis <= startMillis) {
            finish();
            return;
        }

        SimpleDateFormat dateFormat = new SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH);
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.ENGLISH);
        Date start = new Date(startMillis);
        Date end = new Date(endMillis);
        period = getString(R.string.booking_period, dateFormat.format(start),
                timeFormat.format(start), timeFormat.format(end));
        ((TextView) findViewById(R.id.rooms_period)).setText(period);

        findViewById(R.id.rooms_change_time).setOnClickListener(view -> finish());
        findViewById(R.id.nav_home).setSelected(true);
        findViewById(R.id.nav_home).setOnClickListener(view -> {
            startActivity(new Intent(this, RoomReservationActivity.class).addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });
        findViewById(R.id.open_my_bookings).setOnClickListener(view ->
                startActivity(new Intent(this, MyBookingsActivity.class).addFlags(
                        Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        AppNavigation.bind(this, R.id.nav_home);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (period != null) displayRooms();
    }

    private void displayRooms() {
        LinearLayout list = findViewById(R.id.rooms_list);
        TextView empty = findViewById(R.id.rooms_empty);
        list.removeAllViews();
        empty.setText(R.string.rooms_empty);

        if (startMillis <= System.currentTimeMillis()) {
            empty.setText(R.string.booking_error_past);
            empty.setVisibility(View.VISIBLE);
            return;
        }

        for (String room : getResources().getStringArray(R.array.booking_demo_available_rooms)) {
            if (ScheduleActions.hasConflict(this, room, startMillis, endMillis)) continue;

            View card = getLayoutInflater().inflate(R.layout.item_room_card, list, false);
            ((TextView) card.findViewById(R.id.room_title)).setText(room);
            ((TextView) card.findViewById(R.id.room_period)).setText(period);

            View request = card.findViewById(R.id.room_request);
            request.setContentDescription(getString(R.string.request_booking)
                    + ", " + room + ", " + period);
            request.setOnClickListener(view -> ScheduleActions.review(
                    this, room, startMillis, endMillis, this::displayRooms));
            list.addView(card);
        }

        empty.setVisibility(list.getChildCount() == 0 ? View.VISIBLE : View.GONE);
    }
}

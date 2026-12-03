package com.example.meetspace;

import android.content.Intent;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;

/** Working Home / Bookings / Profile navigation shared by the employee screens. */
public final class AppNavigation {
    private AppNavigation() { }

    public static void bind(AppCompatActivity activity, int selectedItem) {
        bindItem(activity, R.id.nav_home, RoomReservationActivity.class, selectedItem);
        bindItem(activity, R.id.open_my_bookings, MyBookingsActivity.class, selectedItem);
        bindItem(activity, R.id.nav_profile, ProfileActivity.class, selectedItem);
    }

    private static void bindItem(AppCompatActivity activity, int id,
                                 Class<? extends AppCompatActivity> destination, int selectedItem) {
        View item = activity.findViewById(id);
        if (item == null) return;
        item.setEnabled(true);
        item.setAlpha(1f);
        item.setSelected(id == selectedItem);
        item.setOnClickListener(view -> {
            if (destination.isInstance(activity)) return;
            activity.startActivity(new Intent(activity, destination).addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        });
    }
}

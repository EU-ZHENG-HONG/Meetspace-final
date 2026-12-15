package com.example.meetspace;

import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;

@RunWith(AndroidJUnit4.class)
public class ManagerBookingFlowTest {
    @Before
    public void signInAsManagerFixture() throws Exception {
        SessionManager.getInstance().startSession(new JSONObject()
                .put("_id", "ui-manager-fixture")
                .put("username", "ui-manager")
                .put("usertype", SessionManager.ROLE_MANAGER));
    }

    @After
    public void clearSession() {
        SessionManager.getInstance().clear();
    }

    @Test
    public void sevenRoomsAndReviewSurviveActivityRecreation() {
        try (ActivityScenario<ManagerBookingActivity> scenario = ActivityScenario.launch(ManagerBookingActivity.class)) {
            onView(withId(R.id.manager_booking_search)).perform(scrollTo(), click());
            assertRoomList(scenario);
            onView(withContentDescription("Review booking for Meeting Room 1")).perform(scrollTo(), click());
            onView(withText(R.string.manager_booking_confirm)).inRoot(isDialog()).check(matches(isDisplayed()));

            scenario.recreate();
            assertRoomList(scenario);
            onView(withText(R.string.manager_booking_confirm)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.request_back)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.manager_booking_search)).perform(scrollTo()).check(matches(isDisplayed()));
        }
    }

    private static void assertRoomList(ActivityScenario<ManagerBookingActivity> scenario) {
        Set<String> names = new HashSet<>();
        long deadline = SystemClock.uptimeMillis() + 8_000L;
        do {
            scenario.onActivity(activity -> {
                LinearLayout rooms = activity.findViewById(R.id.manager_booking_rooms);
                names.clear();
                for (int i = 0; i < rooms.getChildCount(); i++) {
                    View room = rooms.getChildAt(i);
                    TextView name = room.findViewById(R.id.room_title);
                    names.add(name.getText().toString());
                }
            });
            if (names.size() == 7) break;
            SystemClock.sleep(50L);
        } while (SystemClock.uptimeMillis() < deadline);
        assertEquals(new HashSet<>(Arrays.asList("Meeting Room 1", "Meeting Room 2", "Meeting Room 3",
                "Meeting Room 4", "Meeting Room 5", "Seminar Room 1", "Seminar Room 2")), names);
    }
}

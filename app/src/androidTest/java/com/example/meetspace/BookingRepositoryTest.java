package com.example.meetspace;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.example.meetspace.BookingDatabaseHelper.CANCELLED;
import static com.example.meetspace.BookingDatabaseHelper.CANCELLATION_PENDING;
import static com.example.meetspace.BookingDatabaseHelper.CONFIRMED;
import static com.example.meetspace.BookingDatabaseHelper.PENDING;
import static com.example.meetspace.BookingDatabaseHelper.REJECTED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class BookingRepositoryTest {
    private static final long HOUR = TimeUnit.HOURS.toMillis(1);
    private Context context;
    private String databaseName;
    private BookingDatabaseHelper database;
    private BookingRepository repository;
    private long start;
    private long end;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        databaseName = "booking-test-" + UUID.randomUUID() + ".db";
        openRepository();
        start = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(2);
        end = start + HOUR;
    }

    @After
    public void tearDown() {
        SessionManager.getInstance().clear();
        repository.close();
        database.close();
        context.deleteDatabase(databaseName);
    }

    @Test
    public void managerBookingKeepsOwnerAndCreatorAndPersistsAcrossReopen() throws Exception {
        signIn("manager", "manager-id", SessionManager.ROLE_MANAGER);
        BookingRepository.Booking self = await(callback ->
                repository.createManagerBooking(1, start, end, null, null, callback));
        BookingRepository.Booking behalf = await(callback ->
                repository.createManagerBooking(2, start, end, "employee-id", "employee", callback));
        assertEquals(CONFIRMED, self.status);
        assertEquals("manager-id", self.ownerId);
        assertEquals(CONFIRMED, behalf.status);
        assertEquals("employee-id", behalf.ownerId);
        assertEquals("employee", behalf.ownerUsername);
        assertEquals("manager-id", behalf.createdById);
        assertEquals("manager", behalf.createdByUsername);
        assertEquals(1, myBookings().size());
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.createManagerBooking(3, start, end, "stale-id", "employee", callback))
                .contains("account changed"));

        repository.close();
        database.close();
        openRepository();
        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        assertEquals(behalf.id, myBookings().get(0).id);
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.getBooking(self.id, callback)).contains("only view your own"));
        assertTrue(error(repository::listAllBookings).contains("Manager access"));
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.createManagerBooking(3, start, end, null, null, callback))
                .contains("Manager access"));

        signIn("another", "another-id", SessionManager.ROLE_EMPLOYEE);
        assertTrue(myBookings().isEmpty());
    }

    @Test
    public void requestsFollowSubmissionOrderAndKeepRoomUntilCancellationApproval() throws Exception {
        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        long confirmedId = request(1, start, end).id;
        signIn("manager", "manager-id", SessionManager.ROLE_MANAGER);
        assertEquals(CONFIRMED, this.<BookingRepository.Booking>await(
                callback -> repository.approveBooking(confirmedId, callback)).status);

        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        long earliestRequest = request(2, start, end).id;
        assertEquals(CANCELLATION_PENDING, this.<BookingRepository.Booking>await(
                callback -> repository.requestCancellation(confirmedId, callback)).status);
        // Force a timestamp tie where the cancellation has the lower original booking ID.
        database.getWritableDatabase().execSQL("UPDATE bookings SET request_at = 123");

        signIn("manager", "manager-id", SessionManager.ROLE_MANAGER);
        List<BookingRepository.Booking> requests = await(repository::listPendingRequests);
        assertEquals(2, requests.size());
        assertEquals(earliestRequest, requests.get(0).id);
        assertEquals(confirmedId, requests.get(1).id);
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.decideCancellation(confirmedId, true, "", callback)).contains("oldest"));
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.rejectBooking(earliestRequest, "  ", callback)).contains("reason"));
        assertEquals(REJECTED, this.<BookingRepository.Booking>await(callback ->
                repository.rejectBooking(earliestRequest, "Choose a later time.", callback)).status);
        assertFalse(availability().get(0).available);
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.createManagerBooking(1, start, end, null, null, callback))
                .contains("already reserved"));
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.decideCancellation(confirmedId, false, "", callback)).contains("reason"));
        assertEquals(CONFIRMED, this.<BookingRepository.Booking>await(callback ->
                repository.decideCancellation(confirmedId, false, "The meeting is going ahead.", callback))
                .status);

        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        assertEquals("Choose a later time.", booking(earliestRequest).managerReason);
        assertEquals("The meeting is going ahead.", booking(confirmedId).managerReason);
        assertFalse(availability().get(0).available);
        await((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.requestCancellation(confirmedId, callback));

        signIn("manager", "manager-id", SessionManager.ROLE_MANAGER);
        assertEquals(CANCELLED, this.<BookingRepository.Booking>await(callback ->
                repository.decideCancellation(confirmedId, true, "", callback)).status);
        assertTrue(availability().get(0).available);
    }

    @Test
    public void overlappingRequestsCannotBothSucceedAndBackToBackIsAvailable() throws Exception {
        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        List<BookingRepository.Room> before = availability();
        assertEquals(7, before.size());
        assertEquals(5L, before.stream().filter(room -> "Meeting".equals(room.type)).count());
        assertEquals(2L, before.stream().filter(room -> "Seminar".equals(room.type)).count());

        CompletableFuture<BookingRepository.Booking> first = submit(callback ->
                repository.requestBooking(1, start, end, callback));
        CompletableFuture<BookingRepository.Booking> overlapping = submit(callback ->
                repository.requestBooking(1, start + HOUR / 2, end + HOUR, callback));
        long id = first.get(10, TimeUnit.SECONDS).id;
        assertTrue(error(overlapping).contains("already reserved"));
        assertFalse(availability().get(0).available);
        assertEquals(PENDING, request(1, end, end + HOUR).status);
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.requestBooking(3, end, start, callback)).contains("end time"));
        long now = System.currentTimeMillis();
        assertTrue(error((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.requestBooking(3, now - HOUR, now, callback)).contains("future"));
        await((BookingRepository.Callback<Void> callback) -> repository.withdrawRequest(id, callback));
        assertTrue(availability().get(0).available);
        assertEquals(1, myBookings().size());
    }

    @Test
    public void deletionIsBlockedForBookingOwnersAndCreators() throws Exception {
        signIn("manager", "manager-id", SessionManager.ROLE_MANAGER);
        await((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.createManagerBooking(3, start, end, "employee-id", "employee", callback));
        IllegalArgumentException owner = assertThrows(IllegalArgumentException.class, () ->
                repository.withUnbookedAccount("employee-id", "employee", () -> null));
        IllegalArgumentException creator = assertThrows(IllegalArgumentException.class, () ->
                repository.withUnbookedAccount("manager-id", "manager", () -> null));
        assertTrue(owner.getMessage().contains("booking history"));
        assertTrue(creator.getMessage().contains("booking history"));
        assertTrue(repository.withUnbookedAccount("disposable-id", "disposable", () -> true));
        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        assertTrue(assertThrows(IllegalArgumentException.class, () ->
                repository.withUnbookedAccount("disposable-id", "disposable", () -> null))
                .getMessage().contains("Manager access"));
    }

    @Test
    public void acceptedWriteSurvivesScreenRecreation() throws Exception {
        signIn("employee", "employee-id", SessionManager.ROLE_EMPLOYEE);
        submit((BookingRepository.Callback<BookingRepository.Booking> callback) ->
                repository.requestBooking(1, start, end, callback));
        repository.close();
        repository = new BookingRepository(database, username -> null);
        assertEquals(PENDING, myBookings().get(0).status);
    }

    @Test
    public void upgradesExistingRequestOrderWithoutDeletingRows() {
        try (SQLiteDatabase versionOne = context.openOrCreateDatabase(databaseName, 0, null)) {
            versionOne.execSQL("CREATE TABLE bookings (_id INTEGER PRIMARY KEY, " +
                    "status TEXT NOT NULL, request_at INTEGER NOT NULL)");
            versionOne.execSQL("CREATE INDEX bookings_queue_index ON bookings(status, request_at, _id)");
            versionOne.execSQL("INSERT INTO bookings VALUES (1, 'cancellation_pending', 80), " +
                    "(2, 'pending', 50), (3, 'pending', 80), (4, 'confirmed', 10)");
            versionOne.setVersion(1);
        }
        try (Cursor migrated = database.getWritableDatabase().rawQuery(
                "SELECT _id, request_order FROM bookings ORDER BY request_order, _id", null)) {
            assertEquals(4, migrated.getCount());
            assertTrue(migrated.moveToNext());
            assertEquals(4, migrated.getLong(0));
            assertEquals(0, migrated.getLong(1));
            for (int id : new int[]{2, 1, 3}) {
                assertTrue(migrated.moveToNext());
                assertEquals(id, migrated.getInt(0));
            }
        }
    }

    private void openRepository() {
        database = new BookingDatabaseHelper(context, databaseName);
        repository = new BookingRepository(database, username -> "employee".equals(username)
                ? new BookingRepository.BookingOwner("employee-id", "employee") : null);
    }

    private static void signIn(String username, String id, String role) throws JSONException {
        SessionManager.getInstance().startSession(new JSONObject()
                .put("username", username).put("_id", id).put("usertype", role));
    }

    private BookingRepository.Booking request(long roomId, long from, long to) throws Exception {
        return await(callback -> repository.requestBooking(roomId, from, to, callback));
    }

    private BookingRepository.Booking booking(long id) throws Exception {
        return await(callback -> repository.getBooking(id, callback));
    }

    private List<BookingRepository.Booking> myBookings() throws Exception {
        return await(repository::listMyBookings);
    }

    private List<BookingRepository.Room> availability() throws Exception {
        return await(callback -> repository.listRooms(start, end, callback));
    }

    private <T> T await(Consumer<BookingRepository.Callback<T>> action) throws Exception {
        return submit(action).get(10, TimeUnit.SECONDS);
    }

    private <T> String error(Consumer<BookingRepository.Callback<T>> action) {
        return error(submit(action));
    }

    private String error(CompletableFuture<?> operation) {
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> operation.get(10, TimeUnit.SECONDS));
        return error.getCause().getMessage();
    }

    private <T> CompletableFuture<T> submit(Consumer<BookingRepository.Callback<T>> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        action.accept(new BookingRepository.Callback<T>() {
            @Override
            public void onSuccess(T value) {
                result.complete(value);
            }

            @Override
            public void onError(String message) {
                result.completeExceptionally(new IllegalStateException(message));
            }
        });
        return result;
    }
}

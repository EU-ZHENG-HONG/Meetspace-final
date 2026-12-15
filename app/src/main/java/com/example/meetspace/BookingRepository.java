package com.example.meetspace;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static com.example.meetspace.BookingDatabaseHelper.ACTIVE_STATUSES;
import static com.example.meetspace.BookingDatabaseHelper.BOOKINGS;
import static com.example.meetspace.BookingDatabaseHelper.CANCELLED;
import static com.example.meetspace.BookingDatabaseHelper.CANCELLATION_PENDING;
import static com.example.meetspace.BookingDatabaseHelper.CONFIRMED;
import static com.example.meetspace.BookingDatabaseHelper.PENDING;
import static com.example.meetspace.BookingDatabaseHelper.REJECTED;
import static com.example.meetspace.BookingDatabaseHelper.REQUEST_STATUSES;

/** Booking rules and database work shared by the Employee and Manager screens. */
public final class BookingRepository implements AutoCloseable {

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }

    public static final class Room {
        public final long id;
        public final String name;
        public final String type;
        public final boolean available;

        private Room(Cursor cursor) {
            id = number(cursor, "_id");
            name = text(cursor, "name");
            type = text(cursor, "room_type");
            available = number(cursor, "available") == 1;
        }
    }

    public static final class Booking {
        public final long id;
        public final long roomId;
        public final String roomName;
        public final String ownerId;
        public final String ownerUsername;
        public final String createdById;
        public final String createdByUsername;
        public final long start;
        public final long end;
        public final String status;
        public final String managerReason;
        public final String cancellationDecision;
        public final long createdAt;
        public final long requestAt;
        public final long updatedAt;

        private Booking(Cursor cursor) {
            id = number(cursor, "_id");
            roomId = number(cursor, "room_id");
            roomName = text(cursor, "room_name");
            ownerId = text(cursor, "owner_id");
            ownerUsername = text(cursor, "owner_username");
            createdById = text(cursor, "created_by_id");
            createdByUsername = text(cursor, "created_by_username");
            start = number(cursor, "start_time");
            end = number(cursor, "end_time");
            status = text(cursor, "status");
            managerReason = text(cursor, "manager_reason");
            cancellationDecision = text(cursor, "cancellation_decision");
            createdAt = number(cursor, "created_at");
            requestAt = number(cursor, "request_at");
            updatedAt = number(cursor, "updated_at");
        }
    }

    /** Occupied periods without another user's identity or booking details. */
    public static final class TimeRange {
        public final long start;
        public final long end;

        private TimeRange(Cursor cursor) {
            start = number(cursor, "start_time");
            end = number(cursor, "end_time");
        }
    }

    private interface Work<T> {
        T run(SQLiteDatabase db, Actor actor);
    }

    interface OwnerLookup {
        BookingOwner find(String username);
    }

    static final class BookingOwner {
        final String id;
        final String username;

        BookingOwner(String id, String username) {
            this.id = id;
            this.username = username;
        }
    }

    private static final class Actor {
        final String id;
        final String username;
        final String role;
        final long generation;

        Actor(SessionManager session) {
            id = session.getUserId();
            username = session.getUsername();
            role = session.getRole();
            generation = session.getGeneration();
        }

        boolean isManager() {
            return SessionManager.ROLE_MANAGER.equals(role);
        }

        boolean isCurrent() {
            SessionManager session = SessionManager.getInstance();
            synchronized (session) {
                return session.isSignedIn() && generation == session.getGeneration();
            }
        }
    }

    private static final ExecutorService DATABASE_WORKER =
            Executors.newSingleThreadExecutor();
    private static final Object ACCOUNT_BOOKING_LOCK = new Object();

    private static final String BOOKING_SELECT =
            "SELECT b.*, r.name AS room_name FROM bookings b " +
            "JOIN rooms r ON r._id = b.room_id ";
    private static final String PENDING_QUEUE =
            "WHERE b.status IN " + REQUEST_STATUSES + " ORDER BY b.request_order, b._id";

    private static final String ROOM_AVAILABILITY_SELECT =
            "SELECT r.*, NOT EXISTS (SELECT 1 FROM bookings b " +
            "WHERE b.room_id = r._id AND b.status IN " + ACTIVE_STATUSES +
            " AND b.start_time < ? AND b.end_time > ?) AS available " +
            "FROM rooms r ORDER BY r._id";

    private final BookingDatabaseHelper helper;
    private final OwnerLookup ownerLookup;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Future<?>> reads = new ArrayList<>();
    private volatile boolean closed;

    public BookingRepository(Context context) {
        this(BookingDatabaseHelper.getInstance(context), username -> {
            UserRepository.Account account = UserRepository.resolveBookingOwner(username);
            return new BookingOwner(account.id, account.username);
        });
    }

    BookingRepository(BookingDatabaseHelper helper, OwnerLookup ownerLookup) {
        this.helper = helper;
        this.ownerLookup = ownerLookup;
    }

    /** Returns all seven rooms and their availability for the selected period. */
    public void listRooms(long start, long end, Callback<List<Room>> callback) {
        execute(false, false, callback, (db, actor) -> {
            validatePeriod(start, end, false);
            List<Room> rooms = new ArrayList<>();
            try (Cursor cursor = db.rawQuery(ROOM_AVAILABILITY_SELECT,
                    new String[]{String.valueOf(end), String.valueOf(start)})) {
                while (cursor.moveToNext()) rooms.add(new Room(cursor));
            }
            return rooms;
        });
    }

    public void listMyBookings(Callback<List<Booking>> callback) {
        execute(false, false, callback, (db, actor) ->
                queryBookings(db, "WHERE b.owner_id = ? OR " +
                        "(b.owner_id = b.owner_username AND b.owner_username = ?) " +
                        "ORDER BY b.created_at DESC, b._id DESC",
                        new String[]{actor.id, actor.username}));
    }

    public void listRoomSchedule(long roomId, long start, long end,
                                 Callback<List<TimeRange>> callback) {
        execute(false, false, callback, (db, actor) -> {
            validatePeriod(start, end, false);
            require(roomId > 0, "Choose a valid room.");
            List<TimeRange> periods = new ArrayList<>();
            String sql = "SELECT start_time, end_time FROM bookings " +
                    "WHERE room_id = ? AND status IN " + ACTIVE_STATUSES +
                    " AND start_time < ? AND end_time > ? ORDER BY start_time";
            try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(roomId),
                    String.valueOf(end), String.valueOf(start)})) {
                while (cursor.moveToNext()) periods.add(new TimeRange(cursor));
            }
            return periods;
        });
    }

    public void listAllBookings(Callback<List<Booking>> callback) {
        execute(true, false, callback, (db, actor) ->
                queryBookings(db, "ORDER BY b.start_time, b._id", null));
    }

    /** Oldest request first; cancellation requests use their own submission time. */
    public void listPendingRequests(Callback<List<Booking>> callback) {
        execute(true, false, callback, (db, actor) ->
                queryBookings(db, PENDING_QUEUE, null));
    }

    public void getBooking(long bookingId, Callback<Booking> callback) {
        execute(false, false, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            require(actor.isManager() || owns(actor, booking),
                    "You can only view your own bookings.");
            return booking;
        });
    }

    public void requestBooking(long roomId, long start, long end,
                               Callback<Booking> callback) {
        execute(false, true, callback, (db, actor) -> {
            require(SessionManager.ROLE_EMPLOYEE.equals(actor.role),
                    "Use the Manager booking screen for this account.");
            synchronized (ACCOUNT_BOOKING_LOCK) {
                return inTransaction(db, actor, (transaction, session) ->
                        insertBooking(transaction, session, actor.id, actor.username,
                                roomId, start, end, PENDING));
            }
        });
    }

    /** A null ID and username book for the Manager. Other accounts are verified before saving. */
    public void createManagerBooking(long roomId, long start, long end,
                                     String ownerId, String ownerUsername,
                                     Callback<Booking> callback) {
        execute(true, true, callback, (db, actor) -> {
            synchronized (ACCOUNT_BOOKING_LOCK) {
                require(actor.isCurrent(), "Please sign in again.");
                validatePeriod(start, end, true);
                BookingOwner owner = ownerId == null && ownerUsername == null
                        ? new BookingOwner(actor.id, actor.username)
                        : verifySelectedOwner(ownerId, ownerUsername);
                return inTransaction(db, actor, (transaction, session) ->
                        insertBooking(transaction, session, owner.id, owner.username,
                                roomId, start, end, CONFIRMED));
            }
        });
    }

    private BookingOwner verifySelectedOwner(String ownerId, String ownerUsername) {
        require(!clean(ownerId).isEmpty() && !clean(ownerUsername).isEmpty(),
                "Choose a valid booking owner.");
        BookingOwner current = ownerLookup.find(ownerUsername);
        require(current != null && ownerId.equals(current.id) && ownerUsername.equals(current.username),
                "The selected account changed. Choose the account again.");
        return current;
    }

    /** Runs on the account worker so booking creation and guarded deletion cannot race locally. */
    <T> T withUnbookedAccount(String accountId, String username, Supplier<T> delete) {
        Actor actor = currentActor();
        require(actor.isManager(), "Manager access is required.");
        require(!clean(accountId).isEmpty() && !clean(username).isEmpty(),
                "Choose a valid account.");
        synchronized (ACCOUNT_BOOKING_LOCK) {
            require(actor.isCurrent(), "Please sign in again.");
            try (Cursor references = helper.getReadableDatabase().rawQuery(
                    "SELECT 1 FROM bookings WHERE owner_id = ? OR owner_username = ? " +
                            "OR created_by_id = ? OR created_by_username = ? LIMIT 1",
                    new String[]{accountId, username, accountId, username})) {
                require(!references.moveToFirst(),
                        "This username is linked to booking history on this device.");
            } catch (SQLiteException error) {
                throw new IllegalArgumentException("Unable to check booking history. Please try again.");
            }
            require(actor.isCurrent(), "Please sign in again.");
            return delete.get();
        }
    }

    /** Withdrawing an unapproved request removes that request directly. */
    public void withdrawRequest(long bookingId, Callback<Void> callback) {
        executeWrite(false, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            requireOwner(actor, booking);
            require(PENDING.equals(booking.status),
                    "Only a pending booking request can be withdrawn.");
            int deleted = db.delete(BOOKINGS,
                    "_id = ? AND status = ?",
                    new String[]{String.valueOf(bookingId), PENDING});
            require(deleted == 1, "The request changed. Refresh and try again.");
            return null;
        });
    }

    /** The room stays reserved until the Manager approves cancellation. */
    public void requestCancellation(long bookingId, Callback<Booking> callback) {
        executeWrite(false, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            requireOwner(actor, booking);
            require(CONFIRMED.equals(booking.status),
                    "Only a confirmed booking can request cancellation.");
            ContentValues values = decisionValues(CANCELLATION_PENDING, "", "");
            values.put("request_at", System.currentTimeMillis());
            values.put("request_order", nextRequestOrder(db));
            return updateBooking(db, booking, values);
        });
    }

    public void approveBooking(long bookingId, Callback<Booking> callback) {
        executeWrite(true, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            require(PENDING.equals(booking.status), "This request is no longer pending.");
            requireFirstRequest(db, bookingId);
            validatePeriod(booking.start, booking.end, true);
            return updateBooking(db, booking, decisionValues(CONFIRMED, "", ""));
        });
    }

    public void rejectBooking(long bookingId, String reason,
                              Callback<Booking> callback) {
        executeWrite(true, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            require(PENDING.equals(booking.status), "This request is no longer pending.");
            requireFirstRequest(db, bookingId);
            return updateBooking(db, booking,
                    decisionValues(REJECTED, requiredReason(reason), ""));
        });
    }

    public void decideCancellation(long bookingId, boolean approve, String reason,
                                   Callback<Booking> callback) {
        executeWrite(true, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            require(CANCELLATION_PENDING.equals(booking.status),
                    "This cancellation request has already changed.");
            requireFirstRequest(db, bookingId);
            String decisionReason = approve ? clean(reason) : requiredReason(reason);
            return updateBooking(db, booking, decisionValues(
                    approve ? CANCELLED : CONFIRMED,
                    decisionReason, approve ? "approved" : "rejected"));
        });
    }

    public void cancelBooking(long bookingId, String reason,
                              Callback<Booking> callback) {
        executeWrite(true, callback, (db, actor) -> {
            Booking booking = readBooking(db, bookingId);
            require(CONFIRMED.equals(booking.status)
                            || CANCELLATION_PENDING.equals(booking.status),
                    "Only a reserved booking can be cancelled.");
            boolean cancellationRequested = CANCELLATION_PENDING.equals(booking.status);
            if (cancellationRequested) requireFirstRequest(db, bookingId);
            return updateBooking(db, booking,
                    decisionValues(CANCELLED, clean(reason), cancellationRequested ? "approved" : ""));
        });
    }

    private static Booking insertBooking(SQLiteDatabase db, Actor actor,
                                          String ownerId, String ownerUsername,
                                          long roomId, long start, long end, String status) {
        validatePeriod(start, end, true);
        require(roomId > 0, "Choose a room.");
        String id = clean(ownerId);
        String username = clean(ownerUsername);
        require(!id.isEmpty() && !username.isEmpty(), "Choose a valid booking owner.");

        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("room_id", roomId);
        values.put("owner_id", id);
        values.put("owner_username", username);
        values.put("created_by_id", actor.id);
        values.put("created_by_username", actor.username);
        values.put("start_time", start);
        values.put("end_time", end);
        values.put("status", status);
        values.put("created_at", now);
        values.put("request_at", now);
        if (PENDING.equals(status)) values.put("request_order", nextRequestOrder(db));
        values.put("updated_at", now);
        long bookingId = db.insertOrThrow(BOOKINGS, null, values);
        return readBooking(db, bookingId);
    }

    private static ContentValues decisionValues(String status, String reason, String decision) {
        ContentValues values = new ContentValues();
        values.put("status", status);
        values.put("manager_reason", reason);
        values.put("cancellation_decision", decision);
        values.put("updated_at", System.currentTimeMillis());
        return values;
    }

    private static Booking updateBooking(SQLiteDatabase db, Booking before, ContentValues values) {
        int updated = db.update(BOOKINGS, values, "_id = ? AND status = ?",
                new String[]{String.valueOf(before.id), before.status});
        require(updated == 1, "The booking changed. Refresh and try again.");
        return readBooking(db, before.id);
    }

    private static Booking readBooking(SQLiteDatabase db, long bookingId) {
        List<Booking> found = queryBookings(db, "WHERE b._id = ?",
                new String[]{String.valueOf(bookingId)});
        require(!found.isEmpty(), "This booking no longer exists.");
        return found.get(0);
    }

    private static List<Booking> queryBookings(SQLiteDatabase db, String suffix, String[] args) {
        List<Booking> bookings = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(BOOKING_SELECT + suffix, args)) {
            while (cursor.moveToNext()) bookings.add(new Booking(cursor));
        }
        return bookings;
    }

    private static void requireOwner(Actor actor, Booking booking) {
        require(owns(actor, booking), "You can only change your own requests.");
    }

    private static boolean owns(Actor actor, Booking booking) {
        return actor.id.equals(booking.ownerId)
                || (booking.ownerId.equals(booking.ownerUsername)
                && actor.username.equals(booking.ownerUsername));
    }

    private static long nextRequestOrder(SQLiteDatabase db) {
        return DatabaseUtils.longForQuery(db,
                "SELECT COALESCE(MAX(request_order), 0) + 1 FROM bookings", null);
    }

    private static void requireFirstRequest(SQLiteDatabase db, long id) {
        long firstId = DatabaseUtils.longForQuery(db, "SELECT b._id FROM bookings b " +
                PENDING_QUEUE + " LIMIT 1", null);
        require(id == firstId, "Process the oldest request in the queue first.");
    }

    private static void validatePeriod(long start, long end, boolean futureRequired) {
        require(start >= 0 && end > start, "Choose an end time after the start time.");
        if (futureRequired) {
            require(start > System.currentTimeMillis(), "Choose a future date and time.");
        }
    }

    private static String requiredReason(String reason) {
        String result = clean(reason);
        require(!result.isEmpty(), "Enter a reason for rejecting this request.");
        return result;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private static String text(Cursor cursor, String column) {
        return cursor.getString(cursor.getColumnIndexOrThrow(column));
    }

    private static long number(Cursor cursor, String column) {
        return cursor.getLong(cursor.getColumnIndexOrThrow(column));
    }

    private static Actor currentActor() {
        SessionManager session = SessionManager.getInstance();
        synchronized (session) {
            require(session.isSignedIn() && !session.getUserId().isEmpty(), "Please sign in again.");
            return new Actor(session);
        }
    }

    private static <T> T inTransaction(SQLiteDatabase db, Actor actor, Work<T> work) {
        db.beginTransaction();
        try {
            require(actor.isCurrent(), "Please sign in again.");
            T result = work.run(db, actor);
            require(actor.isCurrent(), "Please sign in again.");
            db.setTransactionSuccessful();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    private <T> void executeWrite(boolean managerOnly, Callback<T> callback, Work<T> work) {
        execute(managerOnly, true, callback, (db, actor) -> inTransaction(db, actor, work));
    }

    private synchronized <T> void execute(boolean managerOnly, boolean mutation,
                                          Callback<T> callback, Work<T> work) {
        if (closed) return;
        final Actor actor;
        try {
            actor = currentActor();
        } catch (IllegalArgumentException error) {
            sendError(callback, error.getMessage());
            return;
        }

        Future<?> task = DATABASE_WORKER.submit(() -> {
            if (closed && !mutation) return;
            try {
                require(actor.isCurrent(), "Please sign in again.");
                require(!managerOnly || actor.isManager(), "Manager access is required.");
                SQLiteDatabase db = helper.getWritableDatabase();
                require(actor.isCurrent(), "Please sign in again.");
                T result = work.run(db, actor);
                mainHandler.post(() -> {
                    if (closed) return;
                    if (actor.isCurrent()) callback.onSuccess(result);
                    else callback.onError("Please sign in again.");
                });
            } catch (IllegalArgumentException error) {
                sendError(callback, error.getMessage());
            } catch (SQLiteConstraintException error) {
                String detail = error.getMessage();
                if (detail != null && detail.contains("room_time_overlap")) {
                    sendError(callback, "That room is already reserved. Choose another room or time.");
                } else {
                    Log.e("BookingRepository", "Booking constraint failed", error);
                    sendError(callback, "The booking could not be saved. Check its details.");
                }
            } catch (SQLiteException error) {
                Log.e("BookingRepository", "Database operation failed", error);
                sendError(callback, "Unable to open or update bookings. Please try again.");
            } catch (RuntimeException error) {
                Log.e("BookingRepository", "Unexpected booking error", error);
                sendError(callback, "Unable to complete this booking action.");
            }
        });
        if (!mutation) {
            reads.removeIf(Future::isDone);
            reads.add(task);
        }
    }

    private <T> void sendError(Callback<T> callback, String message) {
        mainHandler.post(() -> {
            if (!closed) callback.onError(message);
        });
    }

    /** Detaches this screen while allowing submitted mutations to finish across recreation. */
    @Override
    public synchronized void close() {
        closed = true;
        for (Future<?> task : reads) task.cancel(false);
        reads.clear();
        mainHandler.removeCallbacksAndMessages(null);
    }
}

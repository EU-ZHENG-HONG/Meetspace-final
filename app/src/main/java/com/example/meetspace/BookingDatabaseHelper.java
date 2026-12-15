package com.example.meetspace;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;

public final class BookingDatabaseHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "meetspace_bookings.db";
    private static final int DATABASE_VERSION = 2;
    private static BookingDatabaseHelper instance;

    public static final String ROOMS = "rooms";
    public static final String BOOKINGS = "bookings";

    public static final String PENDING = "pending";
    public static final String CONFIRMED = "confirmed";
    public static final String REJECTED = "rejected";
    public static final String CANCELLATION_PENDING = "cancellation_pending";
    public static final String CANCELLED = "cancelled";

    static final String ACTIVE_STATUSES =
            "('pending','confirmed','cancellation_pending')";
    static final String REQUEST_STATUSES = "('pending','cancellation_pending')";

    private static final String CREATE_QUEUE_INDEX =
            "CREATE INDEX bookings_queue_index ON bookings(request_order, _id) " +
                    "WHERE status IN " + REQUEST_STATUSES;

    private static final String CREATE_ROOMS =
            "CREATE TABLE rooms (" +
                    "_id INTEGER PRIMARY KEY," +
                    "name TEXT NOT NULL UNIQUE," +
                    "room_type TEXT NOT NULL " +
                    "CHECK(room_type IN ('Meeting','Seminar')))";

    private static final String CREATE_BOOKINGS =
            "CREATE TABLE bookings (" +
                    "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "room_id INTEGER NOT NULL REFERENCES rooms(_id)," +
                    "owner_id TEXT NOT NULL CHECK(length(trim(owner_id)) > 0)," +
                    "owner_username TEXT NOT NULL " +
                    "CHECK(length(trim(owner_username)) > 0)," +
                    "created_by_id TEXT NOT NULL " +
                    "CHECK(length(trim(created_by_id)) > 0)," +
                    "created_by_username TEXT NOT NULL " +
                    "CHECK(length(trim(created_by_username)) > 0)," +
                    "start_time INTEGER NOT NULL CHECK(start_time >= 0)," +
                    "end_time INTEGER NOT NULL CHECK(end_time > start_time)," +
                    "status TEXT NOT NULL CHECK(status IN " +
                    "('pending','confirmed','rejected','cancellation_pending','cancelled'))," +
                    "manager_reason TEXT NOT NULL DEFAULT ''," +
                    "cancellation_decision TEXT NOT NULL DEFAULT '' " +
                    "CHECK(cancellation_decision IN ('','approved','rejected'))," +
                    "created_at INTEGER NOT NULL," +
                    "request_at INTEGER NOT NULL," +
                    "request_order INTEGER NOT NULL DEFAULT 0," +
                    "updated_at INTEGER NOT NULL," +
                    "CHECK(status != 'rejected' OR length(trim(manager_reason)) > 0))";

    private static final String PREVENT_INSERT_OVERLAP =
            "CREATE TRIGGER prevent_booking_insert_overlap " +
                    "BEFORE INSERT ON bookings " +
                    "WHEN NEW.status IN " + ACTIVE_STATUSES + " " +
                    "BEGIN " +
                    "SELECT RAISE(ABORT, 'room_time_overlap') WHERE EXISTS (" +
                    "SELECT 1 FROM bookings b " +
                    "WHERE b.room_id = NEW.room_id " +
                    "AND b.status IN " + ACTIVE_STATUSES + " " +
                    "AND NEW.start_time < b.end_time " +
                    "AND NEW.end_time > b.start_time); " +
                    "END";

    private static final String PREVENT_UPDATE_OVERLAP =
            "CREATE TRIGGER prevent_booking_update_overlap " +
                    "BEFORE UPDATE OF room_id, start_time, end_time, status ON bookings " +
                    "WHEN NEW.status IN " + ACTIVE_STATUSES + " " +
                    "BEGIN " +
                    "SELECT RAISE(ABORT, 'room_time_overlap') WHERE EXISTS (" +
                    "SELECT 1 FROM bookings b " +
                    "WHERE b._id != NEW._id " +
                    "AND b.room_id = NEW.room_id " +
                    "AND b.status IN " + ACTIVE_STATUSES + " " +
                    "AND NEW.start_time < b.end_time " +
                    "AND NEW.end_time > b.start_time); " +
                    "END";

    public static synchronized BookingDatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new BookingDatabaseHelper(context.getApplicationContext());
        }
        return instance;
    }

    private BookingDatabaseHelper(Context context) {
        this(context, DATABASE_NAME);
    }

    BookingDatabaseHelper(Context context, String name) {
        super(context, name, null, DATABASE_VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(CREATE_ROOMS);
        db.execSQL(CREATE_BOOKINGS);

        db.execSQL("CREATE INDEX bookings_owner_index " +
                "ON bookings(owner_id, start_time)");
        db.execSQL("CREATE INDEX bookings_room_index " +
                "ON bookings(room_id, status, start_time, end_time)");
        db.execSQL(CREATE_QUEUE_INDEX);

        db.execSQL(PREVENT_INSERT_OVERLAP);
        db.execSQL(PREVENT_UPDATE_OVERLAP);

        for (int number = 1; number <= 5; number++) {
            insertRoom(db, number, "Meeting Room " + number, "Meeting");
        }

        for (int number = 1; number <= 2; number++) {
            insertRoom(db, number + 5, "Seminar Room " + number, "Seminar");
        }
    }

    private void insertRoom(SQLiteDatabase db, int id, String name, String type) {
        ContentValues values = new ContentValues();
        values.put("_id", id);
        values.put("name", name);
        values.put("room_type", type);
        db.insertOrThrow(ROOMS, null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion != 1 || newVersion != 2) {
            throw new SQLiteException("Missing database migration from " +
                    oldVersion + " to " + newVersion);
        }

        db.execSQL("ALTER TABLE bookings ADD COLUMN request_order INTEGER NOT NULL DEFAULT 0");
        try (Cursor requests = db.rawQuery("SELECT _id FROM bookings WHERE status IN " +
                REQUEST_STATUSES + " ORDER BY request_at, _id", null)) {
            long order = 0;
            while (requests.moveToNext()) {
                db.execSQL("UPDATE bookings SET request_order = ? WHERE _id = ?",
                        new Object[]{++order, requests.getLong(0)});
            }
        }
        db.execSQL("DROP INDEX bookings_queue_index");
        db.execSQL(CREATE_QUEUE_INDEX);
    }
}

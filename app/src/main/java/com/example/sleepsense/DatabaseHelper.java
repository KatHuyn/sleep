package com.example.sleepsense;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public class DatabaseHelper extends SQLiteOpenHelper {

    public static final String DATABASE_NAME = "SleepData.db";
    public static final int DATABASE_VERSION = 8; // Incremented version - force recreation to ensure proper phase data

    // Sleep Sessions table
    public static final String TABLE_SLEEP_SESSIONS = "sleep_sessions";
    public static final String COLUMN_SESSION_ID = "_id";
    public static final String COLUMN_START_TIME = "start_time";
    public static final String COLUMN_END_TIME = "end_time";
    public static final String COLUMN_SLEEP_SCORE = "sleep_score";

    // Sleep Data table
    public static final String TABLE_SLEEP_DATA = "sleep_data";
    public static final String COLUMN_DATA_ID = "_id";
    public static final String COLUMN_SESSION_ID_FK = "session_id";
    public static final String COLUMN_TIMESTAMP = "timestamp";
    public static final String COLUMN_ACCEL_X = "accel_x";
    public static final String COLUMN_ACCEL_Y = "accel_y";
    public static final String COLUMN_ACCEL_Z = "accel_z";

    // Sleep Phases table (NEW)
    public static final String TABLE_SLEEP_PHASES = "sleep_phases";
    public static final String COLUMN_PHASE_ID = "_id";
    public static final String COLUMN_PHASE_TYPE = "phase_type"; // LIGHT, DEEP, REM
    public static final String COLUMN_PHASE_START = "phase_start";
    public static final String COLUMN_PHASE_END = "phase_end";
    public static final String COLUMN_PHASE_DURATION = "phase_duration"; // in milliseconds

    // Audio Events table
    public static final String TABLE_AUDIO_EVENTS = "audio_events";
    public static final String COLUMN_AUDIO_EVENT_ID = "_id";
    public static final String COLUMN_AUDIO_TIMESTAMP = "timestamp";
    public static final String COLUMN_AUDIO_EVENT_TYPE = "event_type"; // The top classification
    public static final String COLUMN_AUDIO_FILE_PATH = "file_path";
    public static final String COLUMN_AUDIO_DETAILS = "details"; // New column for top 3 results
    public static final String COLUMN_AUDIO_CONFIDENCE = "confidence";

    private static final String TABLE_CREATE_SLEEP_SESSIONS = "CREATE TABLE "
            + TABLE_SLEEP_SESSIONS + "(" + COLUMN_SESSION_ID
            + " INTEGER PRIMARY KEY AUTOINCREMENT, " + COLUMN_START_TIME
            + " INTEGER NOT NULL, " + COLUMN_END_TIME + " INTEGER, " + COLUMN_SLEEP_SCORE + " REAL);";

    private static final String TABLE_CREATE_SLEEP_DATA = "CREATE TABLE "
            + TABLE_SLEEP_DATA + "(" + COLUMN_DATA_ID
            + " INTEGER PRIMARY KEY AUTOINCREMENT, " + COLUMN_SESSION_ID_FK
            + " INTEGER NOT NULL, " + COLUMN_TIMESTAMP + " INTEGER NOT NULL, "
            + COLUMN_ACCEL_X + " REAL, " + COLUMN_ACCEL_Y + " REAL, " + COLUMN_ACCEL_Z + " REAL, "
            + "FOREIGN KEY(" + COLUMN_SESSION_ID_FK + ") REFERENCES " + TABLE_SLEEP_SESSIONS + "(" + COLUMN_SESSION_ID + "));";

    private static final String TABLE_CREATE_SLEEP_PHASES = "CREATE TABLE "
            + TABLE_SLEEP_PHASES + "(" + COLUMN_PHASE_ID
            + " INTEGER PRIMARY KEY AUTOINCREMENT, " + COLUMN_SESSION_ID_FK
            + " INTEGER NOT NULL, " + COLUMN_PHASE_TYPE + " TEXT, "
            + COLUMN_PHASE_START + " INTEGER NOT NULL, "
            + COLUMN_PHASE_END + " INTEGER, "
            + COLUMN_PHASE_DURATION + " INTEGER, "
            + "FOREIGN KEY(" + COLUMN_SESSION_ID_FK + ") REFERENCES " + TABLE_SLEEP_SESSIONS + "(" + COLUMN_SESSION_ID + "));";

    private static final String TABLE_CREATE_AUDIO_EVENTS = "CREATE TABLE "
            + TABLE_AUDIO_EVENTS + "(" + COLUMN_AUDIO_EVENT_ID
            + " INTEGER PRIMARY KEY AUTOINCREMENT, " + COLUMN_SESSION_ID_FK
            + " INTEGER NOT NULL, " + COLUMN_AUDIO_TIMESTAMP + " INTEGER NOT NULL, "
            + COLUMN_AUDIO_EVENT_TYPE + " TEXT, "
            + COLUMN_AUDIO_FILE_PATH + " TEXT, "
            + COLUMN_AUDIO_DETAILS + " TEXT, "
            + COLUMN_AUDIO_CONFIDENCE + " REAL, "
            + "FOREIGN KEY(" + COLUMN_SESSION_ID_FK + ") REFERENCES " + TABLE_SLEEP_SESSIONS + "(" + COLUMN_SESSION_ID + "));";


    public DatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(TABLE_CREATE_SLEEP_SESSIONS);
        db.execSQL(TABLE_CREATE_SLEEP_DATA);
        db.execSQL(TABLE_CREATE_SLEEP_PHASES);
        db.execSQL(TABLE_CREATE_AUDIO_EVENTS);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_AUDIO_EVENTS);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_SLEEP_PHASES);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_SLEEP_DATA);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_SLEEP_SESSIONS);
        onCreate(db);
    }
}
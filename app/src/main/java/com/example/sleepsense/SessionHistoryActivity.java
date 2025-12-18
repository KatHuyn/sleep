package com.example.sleepsense;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class SessionHistoryActivity extends AppCompatActivity implements SessionAdapter.OnSessionDeleteListener {

    private DatabaseHelper dbHelper;
    private SQLiteDatabase database;
    private SessionAdapter adapter;
    private List<SessionAdapter.SleepSession> sessionList = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_session_history);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Lịch sử Ngủ");
        }

        RecyclerView recyclerView = findViewById(R.id.sessionRecyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        dbHelper = new DatabaseHelper(this);
        database = dbHelper.getWritableDatabase();

        adapter = new SessionAdapter(this, sessionList, this);
        recyclerView.setAdapter(adapter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSessions();
        adapter.notifyDataSetChanged();
    }

    private void loadSessions() {
        sessionList.clear();
        Cursor cursor = database.query(DatabaseHelper.TABLE_SLEEP_SESSIONS, null, null, null, null, null, DatabaseHelper.COLUMN_START_TIME + " DESC");

        if (cursor.moveToFirst()) {
            do {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_SESSION_ID));
                long startTime = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_START_TIME));
                long endTime = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_END_TIME));

                // We no longer calculate score here for performance reasons.
                SessionAdapter.SleepSession session = new SessionAdapter.SleepSession(id, startTime, endTime);
                sessionList.add(session);
            } while (cursor.moveToNext());
        }
        cursor.close();
    }

    @Override
    public void onSessionDelete(long sessionId, int position) {
        String whereClause = DatabaseHelper.COLUMN_SESSION_ID_FK + " = ?";
        String[] whereArgs = {String.valueOf(sessionId)};

        database.beginTransaction();
        try {
            database.delete(DatabaseHelper.TABLE_AUDIO_EVENTS, whereClause, whereArgs);
            database.delete(DatabaseHelper.TABLE_SLEEP_DATA, whereClause, whereArgs);
            database.delete(DatabaseHelper.TABLE_SLEEP_SESSIONS, DatabaseHelper.COLUMN_SESSION_ID + " = ?", new String[]{String.valueOf(sessionId)});
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }

        sessionList.remove(position);
        adapter.notifyItemRemoved(position);
        adapter.notifyItemRangeChanged(position, sessionList.size());
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (database != null) {
            database.close();
        }
    }
}
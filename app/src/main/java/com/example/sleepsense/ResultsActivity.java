package com.example.sleepsense;

import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.hardware.SensorManager;
import android.media.MediaPlayer;
import android.os.AsyncTask;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;

import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.github.mikephil.charting.formatter.ValueFormatter;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

public class ResultsActivity extends AppCompatActivity {

    private static final String TAG = "ResultsActivity";
    private static final double STILL_THRESHOLD = 0.1;
    private static final int DOWNSAMPLE_FACTOR = 10;

    private LineChart chart;
    private DatabaseHelper dbHelper;
    private MediaPlayer mediaPlayer;
    private long currentSessionId = -1;

    private TextView sleepScoreTextView, totalSleepTimeTextView, movementAnalysisTextView;
    private ProgressBar progressBar;
    private LinearLayout audioEventsContainer, mainContent;
    private TextView audioEventsTitle;
    private Button detailedReportButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_results);

        chart = findViewById(R.id.chart);
        sleepScoreTextView = findViewById(R.id.sleepScoreTextView);
        totalSleepTimeTextView = findViewById(R.id.totalSleepTimeTextView);
        movementAnalysisTextView = findViewById(R.id.movementAnalysisTextView);
        progressBar = findViewById(R.id.progressBar);
        audioEventsContainer = findViewById(R.id.audioEventsContainer);
        audioEventsTitle = findViewById(R.id.audioEventsTitle);
        mainContent = findViewById(R.id.mainContent);
        detailedReportButton = findViewById(R.id.detailedReportButton);

        dbHelper = new DatabaseHelper(this);
        currentSessionId = getIntent().getLongExtra("SESSION_ID", -1);
        
        detailedReportButton.setOnClickListener(v -> {
            if (currentSessionId != -1) {
                Intent intent = new Intent(ResultsActivity.this, DetailedReportActivity.class);
                intent.putExtra("session_id", currentSessionId);
                startActivity(intent);
            } else {
                Toast.makeText(ResultsActivity.this, "Không tìm thấy phiên làm việc", Toast.LENGTH_SHORT).show();
            }
        });
        
        new LoadAndAnalyzeDataTask(this).execute(currentSessionId);
    }

    private static class LoadAndAnalyzeDataTask extends AsyncTask<Long, Void, AnalysisResult> {
        private final WeakReference<ResultsActivity> activityReference;

        LoadAndAnalyzeDataTask(ResultsActivity context) {
            activityReference = new WeakReference<>(context);
        }

        @Override
        protected void onPreExecute() {
            ResultsActivity activity = activityReference.get();
            if (activity == null || activity.isFinishing()) return;
            activity.progressBar.setVisibility(View.VISIBLE);
            activity.mainContent.setVisibility(View.INVISIBLE);
        }

        @Override
        protected AnalysisResult doInBackground(Long... params) {
            ResultsActivity activity = activityReference.get();
            if (activity == null) return null;

            long sessionId = params[0];
            if (sessionId == -1) {
                sessionId = activity.getLatestSessionId();
            }
            if (sessionId == -1) return new AnalysisResult();

            SQLiteDatabase database = activity.dbHelper.getReadableDatabase();
            String selection = DatabaseHelper.COLUMN_SESSION_ID_FK + " = ?";
            String[] selectionArgs = {String.valueOf(sessionId)};

            List<Entry> movementEntries = new ArrayList<>();
            long firstTimestamp = 0, lastTimestamp = 0;
            int stillCount = 0;
            int dataPointCount = 0;

            Cursor movementCursor = database.query(DatabaseHelper.TABLE_SLEEP_DATA, null, selection, selectionArgs, null, null, DatabaseHelper.COLUMN_TIMESTAMP + " ASC");
            if (movementCursor.moveToFirst()) {
                firstTimestamp = movementCursor.getLong(movementCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_TIMESTAMP));
                do {
                    if (dataPointCount % DOWNSAMPLE_FACTOR == 0) {
                        long timestamp = movementCursor.getLong(movementCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_TIMESTAMP));
                        lastTimestamp = timestamp;
                        float accelX = movementCursor.getFloat(movementCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_ACCEL_X));
                        float accelY = movementCursor.getFloat(movementCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_ACCEL_Y));
                        float accelZ = movementCursor.getFloat(movementCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_ACCEL_Z));
                        double magnitude = Math.sqrt(accelX * accelX + accelY * accelY + accelZ * accelZ);
                        double movement = Math.abs(magnitude - SensorManager.GRAVITY_EARTH);
                        movementEntries.add(new Entry(timestamp - firstTimestamp, (float) movement));

                        if (movement < STILL_THRESHOLD) {
                            stillCount++;
                        }
                    }
                    dataPointCount++;
                } while (movementCursor.moveToNext());
            }
            movementCursor.close();

            List<SleepEvent> audioEvents = activity.loadAudioEvents(database, sessionId);
            
            // Query sleep_score from database
            float sleepScore = 0;
            Cursor scoreCursor = database.query(
                DatabaseHelper.TABLE_SLEEP_SESSIONS,
                new String[]{DatabaseHelper.COLUMN_SLEEP_SCORE},
                DatabaseHelper.COLUMN_SESSION_ID + " = ?",
                new String[]{String.valueOf(sessionId)},
                null, null, null
            );
            if (scoreCursor.moveToFirst()) {
                int scoreIndex = scoreCursor.getColumnIndex(DatabaseHelper.COLUMN_SLEEP_SCORE);
                if (scoreIndex >= 0) {
                    sleepScore = scoreCursor.getFloat(scoreIndex);
                }
            }
            scoreCursor.close();
            database.close();

            return new AnalysisResult(movementEntries, audioEvents, firstTimestamp, lastTimestamp, stillCount, Math.max(1, dataPointCount / DOWNSAMPLE_FACTOR), sessionId, sleepScore);
        }

        @Override
        protected void onPostExecute(AnalysisResult result) {
            ResultsActivity activity = activityReference.get();
            if (activity == null || activity.isFinishing()) return;

            activity.progressBar.setVisibility(View.GONE);

            // Update the activity's currentSessionId with the session actually used by the task
            if (result != null) {
                activity.currentSessionId = result.usedSessionId;
            }

            if (result == null || result.firstTimestamp == 0) {
                activity.sleepScoreTextView.setText("-");
                activity.totalSleepTimeTextView.setText("-");
                activity.movementAnalysisTextView.setText("-");
                activity.audioEventsTitle.setText("Không có dữ liệu cho phiên ngủ này.");
                activity.chart.clear();
                activity.chart.invalidate();
                activity.mainContent.setVisibility(View.VISIBLE);
                return;
            }

            activity.setupChart();
            activity.analyzeAndDisplaySummary(result);
            activity.populateChart(result.movementEntries);
            activity.displayAudioEvents(result.audioEvents);
            activity.mainContent.setVisibility(View.VISIBLE);
        }
    }

    public void setupChart() {
        chart.getDescription().setEnabled(false);
        chart.setDrawGridBackground(false);

        XAxis xAxis = chart.getXAxis();
        xAxis.setValueFormatter(new ValueFormatter() {
            private final SimpleDateFormat mFormat = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

            @Override
            public String getFormattedValue(float value) {
                mFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                return mFormat.format(new Date((long) value));
            }
        });
    }

    public long getLatestSessionId() {
        SQLiteDatabase database = dbHelper.getReadableDatabase();
        Cursor cursor = database.query(DatabaseHelper.TABLE_SLEEP_SESSIONS, new String[]{DatabaseHelper.COLUMN_SESSION_ID}, null, null, null, null, DatabaseHelper.COLUMN_START_TIME + " DESC", "1");
        if (cursor != null && cursor.moveToFirst()) {
            long id = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_SESSION_ID));
            cursor.close();
            return id;
        }
        if (cursor != null) {
            cursor.close();
        }
        return -1;
    }

    public List<SleepEvent> loadAudioEvents(SQLiteDatabase database, long sessionId) {
        List<SleepEvent> events = new ArrayList<>();
        String selection = DatabaseHelper.COLUMN_SESSION_ID_FK + " = ?";
        String[] selectionArgs = {String.valueOf(sessionId)};

        Cursor audioCursor = database.query(DatabaseHelper.TABLE_AUDIO_EVENTS, null, selection, selectionArgs, null, null, DatabaseHelper.COLUMN_AUDIO_TIMESTAMP + " ASC");
        if (audioCursor.moveToFirst()) {
            do {
                long timestamp = audioCursor.getLong(audioCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_AUDIO_TIMESTAMP));
                String eventType = audioCursor.getString(audioCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_AUDIO_EVENT_TYPE));
                String audioPath = audioCursor.getString(audioCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_AUDIO_FILE_PATH));
                String details = audioCursor.getString(audioCursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_AUDIO_DETAILS));

                if (audioPath != null) {
                    events.add(new SleepEvent(timestamp, eventType, audioPath, details));
                }
            } while (audioCursor.moveToNext());
        }
        audioCursor.close();
        return events;
    }

    public void analyzeAndDisplaySummary(AnalysisResult result) {
        long totalSleepMillis = result.lastTimestamp - result.firstTimestamp;
        String totalSleepTime = String.format(Locale.getDefault(), "%dh %dm", TimeUnit.MILLISECONDS.toHours(totalSleepMillis), TimeUnit.MILLISECONDS.toMinutes(totalSleepMillis) % 60);
        totalSleepTimeTextView.setText(totalSleepTime);

        float stillPercent = (result.totalDownsampledMovements > 0) ? (float) result.stillCount / result.totalDownsampledMovements * 100 : 0;
        movementAnalysisTextView.setText(String.format(Locale.getDefault(), "%.0f%%", stillPercent));

        // Display sleep score from database (calculated by SleepScoringEngine)
        // This ensures consistency with DetailedReportActivity
        int sleepScore = (int) result.sleepScore;
        sleepScoreTextView.setText(String.valueOf(sleepScore));
    }

    public void displayAudioEvents(List<SleepEvent> audioEvents) {
        audioEventsContainer.removeAllViews();

        if (audioEvents.isEmpty()) {
            audioEventsTitle.setText("Không có sự kiện âm thanh nào được ghi lại.");
            return;
        }

        audioEventsTitle.setText("Sự kiện âm thanh đã ghi lại");
        LayoutInflater inflater = LayoutInflater.from(this);

        // Group events by type
        Map<String, List<SleepEvent>> grouped = new LinkedHashMap<>();
        for (SleepEvent ev : audioEvents) {
            String t = ev.eventType != null ? ev.eventType : "Unknown";
            List<SleepEvent> list = grouped.get(t);
            if (list == null) {
                list = new ArrayList<>();
                grouped.put(t, list);
            }
            list.add(ev);
        }

        // Render each group as a collapsible section
        for (Map.Entry<String, List<SleepEvent>> entry : grouped.entrySet()) {
            String type = entry.getKey();
            List<SleepEvent> list = entry.getValue();

            // Header
            TextView header = new TextView(this);
            header.setText(type + " (" + list.size() + ")");
            header.setTextSize(16);
            header.setPadding(12, 12, 12, 12);
            header.setBackgroundColor(0xFFEFEFEF);

            // Container for instances
            LinearLayout container = new LinearLayout(this);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setVisibility(View.GONE);

            header.setOnClickListener(v -> {
                container.setVisibility(container.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
            });

            // Add each event row inside container
            SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            for (SleepEvent ev : list) {
                View audioEventView = inflater.inflate(R.layout.list_item_audio_instance, container, false);

                TextView eventTypeTextView = audioEventView.findViewById(R.id.instanceEventTypeTextView);
                TextView eventDetailsTextView = audioEventView.findViewById(R.id.instanceDetailsTextView);
                TextView eventTimestampTextView = audioEventView.findViewById(R.id.instanceTimestampTextView);
                ImageButton playButton = audioEventView.findViewById(R.id.instancePlayButton);

                eventTypeTextView.setText(ev.eventType);
                eventDetailsTextView.setText(ev.details != null ? ev.details : "");
                eventTimestampTextView.setText(timeFormat.format(new Date(ev.timestamp)));
                playButton.setOnClickListener(v -> playAudio(ev.audioPath));

                container.addView(audioEventView);
            }

            audioEventsContainer.addView(header);
            audioEventsContainer.addView(container);
        }
    }

    private void playAudio(String path) {
        if (mediaPlayer != null && mediaPlayer.isPlaying()) {
            mediaPlayer.stop();
            mediaPlayer.release();
        }

        mediaPlayer = new MediaPlayer();
        try {
            mediaPlayer.setDataSource(path);
            mediaPlayer.prepare();
            mediaPlayer.start();
            Toast.makeText(this, "Đang phát: " + path.substring(path.lastIndexOf('/') + 1), Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Log.e(TAG, "Failed to play audio: " + path, e);
            Toast.makeText(this, "Không thể phát âm thanh.", Toast.LENGTH_SHORT).show();
        }
    }

    public void populateChart(List<Entry> movementEntries) {
        chart.setData(null);
        chart.invalidate();
        if (!movementEntries.isEmpty()) {
            LineDataSet dataSet = new LineDataSet(movementEntries, "Chuyển động");
            dataSet.setColor(Color.BLUE);
            dataSet.setDrawValues(false);
            dataSet.setDrawCircles(false);
            LineData lineData = new LineData(dataSet);
            chart.setData(lineData);
        }
        chart.invalidate();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }

    private static class AnalysisResult {
        List<Entry> movementEntries;
        List<SleepEvent> audioEvents;
        long firstTimestamp, lastTimestamp;
        int stillCount, totalDownsampledMovements;
        long usedSessionId;
        float sleepScore;

        AnalysisResult() {
            this.movementEntries = new ArrayList<>();
            this.audioEvents = new ArrayList<>();
            this.usedSessionId = -1;
            this.sleepScore = 0;
        }
        AnalysisResult(List<Entry> entries, List<SleepEvent> events, long first, long last, int still, int total) {
            this.movementEntries = entries;
            this.audioEvents = events;
            this.firstTimestamp = first;
            this.lastTimestamp = last;
            this.stillCount = still;
            this.totalDownsampledMovements = total;
            this.usedSessionId = -1;
            this.sleepScore = 0;
        }

        AnalysisResult(List<Entry> entries, List<SleepEvent> events, long first, long last, int still, int total, long usedSessionId) {
            this.movementEntries = entries;
            this.audioEvents = events;
            this.firstTimestamp = first;
            this.lastTimestamp = last;
            this.stillCount = still;
            this.totalDownsampledMovements = total;
            this.usedSessionId = usedSessionId;
            this.sleepScore = 0;
        }

        AnalysisResult(List<Entry> entries, List<SleepEvent> events, long first, long last, int still, int total, long usedSessionId, float sleepScore) {
            this.movementEntries = entries;
            this.audioEvents = events;
            this.firstTimestamp = first;
            this.lastTimestamp = last;
            this.stillCount = still;
            this.totalDownsampledMovements = total;
            this.usedSessionId = usedSessionId;
            this.sleepScore = sleepScore;
        }
    }

    private static class SleepEvent {
        long timestamp;
        String eventType;
        String audioPath;
        String details;

        SleepEvent(long timestamp, String eventType, String audioPath, String details) {
            this.timestamp = timestamp;
            this.eventType = eventType;
            this.audioPath = audioPath;
            this.details = details;
        }
    }
}
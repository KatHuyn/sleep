package com.example.sleepsense;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import org.tensorflow.lite.support.audio.TensorAudio;
import org.tensorflow.lite.support.label.Category;
import org.tensorflow.lite.task.audio.classifier.AudioClassifier;
import org.tensorflow.lite.task.audio.classifier.Classifications;

import java.io.IOException;
import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;

public class SleepTrackingService extends Service implements SensorEventListener {

    private static final String TAG = "SleepTrackingService";
    public static final String ACTION_STOP_SERVICE = "ACTION_STOP_SERVICE";
    private static final int NOTIFICATION_ID = 1;
    private static final String CHANNEL_ID = "SleepTrackingServiceChannel";
    private static final String YAMNET_MODEL = "yamnet.tflite";
    private static final float MINIMUM_CONFIDENCE = 0.5f; // Raised to 0.5 to reduce false positives
        private static final Set<String> TARGET_SOUNDS = new HashSet<>(Arrays.asList(
            "Snore", "Cough", "Speech", "Breathing", "Sigh", "Gasp", "Sneeze",
            "Crying, sobbing", "Baby cry, infant cry", "Yell", "Screaming", "Knock",
            "Alarm clock", "Ringtone", "Music", "Cat"
        ));
    private static final int AUDIO_RECORDING_DURATION = 10000;
    private static final int AUDIO_BITRATE = 192000; // 192 kbps for good quality
    private static final int AUDIO_SAMPLE_RATE = 48000; // 48 kHz (smartphone standard)

    public static boolean isServiceRunning = false;

    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor gyroscope;
    private Sensor lightSensor;
    private PowerManager.WakeLock wakeLock;
    private DatabaseHelper dbHelper;
    private SQLiteDatabase database;
    private long currentSessionId = -1;
    private long sessionStartTime = 0;

    // New analyzers
    private SensorDataAnalyzer sensorAnalyzer;
    private SleepScoringEngine sleepScoringEngine;
    private SnoreDetectionAnalyzer snoreDetectionAnalyzer;
    private SleepPhaseClassifier sleepPhaseClassifier;
    private SleepPhaseClassifier.SleepPhase lastPhase = null;
    private long lastPhaseStartTime = 0;
    
    // Debounce phase changes - only commit when same phase detected 2 times in a row
    private SleepPhaseClassifier.SleepPhase pendingPhase = null;
    private int pendingPhaseCount = 0;
    private static final int PHASE_STABILITY_THRESHOLD = 2; // Require 2 consecutive detections (60s)

    private AudioClassifier audioClassifier;
    private Timer audioClassificationTimer;
    private AudioRecord audioRecord;
    private MediaRecorder eventRecorder;
    private boolean isRecordingEvent = false;
    private Timer phaseClassificationTimer;

    @Override
    public void onCreate() {
        super.onCreate();
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SleepSense::WakelockTag");
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        dbHelper = new DatabaseHelper(this);

        // Initialize analyzers
        sensorAnalyzer = new SensorDataAnalyzer();
        sleepScoringEngine = new SleepScoringEngine(sensorAnalyzer);
        snoreDetectionAnalyzer = new SnoreDetectionAnalyzer();
        sleepPhaseClassifier = new SleepPhaseClassifier();

        try {
            audioClassifier = AudioClassifier.createFromFile(this, YAMNET_MODEL);
        } catch (Exception e) {
            Log.e(TAG, "Failed to create audio classifier. Audio features will be disabled.", e);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (ACTION_STOP_SERVICE.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        isServiceRunning = true;
        createNotificationChannel();

        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent, PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("SleepSense Đang Chạy")
                .setContentText("Nhấn để mở ứng dụng.")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pendingIntent)
                .build();

        startForeground(NOTIFICATION_ID, notification);

        database = dbHelper.getWritableDatabase();
        sessionStartTime = System.currentTimeMillis();
        startNewSession();
        wakeLock.acquire();
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_NORMAL);
        if (gyroscope != null) {
            sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_NORMAL);
        }
        if (lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        }
        startAudioClassification();
        startPhaseClassification();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isServiceRunning = false;
        sensorManager.unregisterListener(this);
        if (wakeLock.isHeld()) {
            wakeLock.release();
        }
        stopAudioClassification();
        stopPhaseClassification();
        if (isRecordingEvent) {
            stopEventRecording(null, null, 0);
        }
        endCurrentSession();
        if (database != null) {
            database.close();
        }
        Log.d(TAG, "Service destroyed and session ended.");
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (currentSessionId == -1) return;

        switch (event.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER:
                sensorAnalyzer.addAccelerometerData(event.values[0], event.values[1], event.values[2]);
                // Also save to database
                ContentValues accelValues = new ContentValues();
                accelValues.put(DatabaseHelper.COLUMN_SESSION_ID_FK, currentSessionId);
                accelValues.put(DatabaseHelper.COLUMN_TIMESTAMP, System.currentTimeMillis());
                accelValues.put(DatabaseHelper.COLUMN_ACCEL_X, event.values[0]);
                accelValues.put(DatabaseHelper.COLUMN_ACCEL_Y, event.values[1]);
                accelValues.put(DatabaseHelper.COLUMN_ACCEL_Z, event.values[2]);
                database.insert(DatabaseHelper.TABLE_SLEEP_DATA, null, accelValues);
                break;

            case Sensor.TYPE_GYROSCOPE:
                sensorAnalyzer.addGyroscopeData(event.values[0], event.values[1], event.values[2]);
                break;

            case Sensor.TYPE_LIGHT:
                sensorAnalyzer.addLightSensorData(event.values[0]);
                break;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Sleep Tracking Service", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void startNewSession() {
        ContentValues v = new ContentValues();
        v.put(DatabaseHelper.COLUMN_START_TIME, System.currentTimeMillis());
        currentSessionId = database.insert(DatabaseHelper.TABLE_SLEEP_SESSIONS, null, v);
        lastPhase = null;
        lastPhaseStartTime = System.currentTimeMillis();
        pendingPhase = null;
        pendingPhaseCount = 0;
        Log.d(TAG, "New sleep session started with ID: " + currentSessionId);
    }

    private void endCurrentSession() {
        if (currentSessionId != -1) {
            long sessionEndTime = System.currentTimeMillis();
            long sessionDuration = sessionEndTime - sessionStartTime;

            // Save the last phase with duration before ending session
            if (lastPhase != null && lastPhaseStartTime > 0) {
                long phaseDuration = sessionEndTime - lastPhaseStartTime;
                ContentValues lastPhaseValues = new ContentValues();
                lastPhaseValues.put(DatabaseHelper.COLUMN_SESSION_ID_FK, currentSessionId);
                lastPhaseValues.put(DatabaseHelper.COLUMN_PHASE_TYPE, lastPhase.toString());
                lastPhaseValues.put(DatabaseHelper.COLUMN_PHASE_START, lastPhaseStartTime);
                lastPhaseValues.put(DatabaseHelper.COLUMN_PHASE_END, sessionEndTime);
                lastPhaseValues.put(DatabaseHelper.COLUMN_PHASE_DURATION, phaseDuration);
                database.insert(DatabaseHelper.TABLE_SLEEP_PHASES, null, lastPhaseValues);
                
                Log.d(TAG, "Final phase saved: " + lastPhase + " (duration: " + phaseDuration + "ms)");
            }

            // Update sleep score
            sleepScoringEngine.updateSessionDuration(sessionDuration);
            float sleepScore = sleepScoringEngine.calculateOverallSleepScore();

            ContentValues v = new ContentValues();
            v.put(DatabaseHelper.COLUMN_END_TIME, sessionEndTime);
            v.put(DatabaseHelper.COLUMN_SLEEP_SCORE, sleepScore);
            database.update(DatabaseHelper.TABLE_SLEEP_SESSIONS, v, DatabaseHelper.COLUMN_SESSION_ID + "=?", new String[]{String.valueOf(currentSessionId)});

            // Save sleep phase distribution
            SleepPhaseClassifier.SleepPhaseDistribution distribution = sleepPhaseClassifier.getPhaseDistribution();

            Log.d(TAG, String.format(
                "Session ended. Score: %.1f, Deep: %.1f%%, REM: %.1f%%, Light: %.1f%%",
                sleepScore, distribution.deepPercentage, distribution.remPercentage, distribution.lightPercentage
            ));
        }
    }

    private void stopAudioClassification() {
        if (audioClassificationTimer != null) {
            audioClassificationTimer.cancel();
            audioClassificationTimer = null;
        }
        if (audioRecord != null) {
            try {
                if(audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop();
                }
                audioRecord.release();
            } catch (Exception e) {
                 Log.e(TAG, "Failed to stop audio record", e);
            }
            audioRecord = null;
        }
    }

    private void startAudioClassification() {
        if (audioClassifier == null || audioRecord != null) {
            return;
        }

        try {
            audioRecord = audioClassifier.createAudioRecord();
            audioRecord.startRecording();

            audioClassificationTimer = new Timer();
            TimerTask classificationTask = new TimerTask() {
                @Override
                public void run() {
                    if (isRecordingEvent) return;
                    try {
                        TensorAudio tensor = audioClassifier.createInputTensorAudio();
                        tensor.load(audioRecord);
                        List<Classifications> output = audioClassifier.classify(tensor);

                        for (Classifications classifications : output) {
                            if (classifications.getCategories().isEmpty()) continue;

                            Category topCategory = classifications.getCategories().get(0);
                            float score = topCategory.getScore();
                            String label = topCategory.getLabel();
                            
                            // Log all detected sounds with confidence for debugging
                            Log.d(TAG, "Detected: " + label + " (score: " + String.format("%.3f", score) + ")");
                            
                            // Only record if: (1) in target list AND (2) high confidence
                            if (TARGET_SOUNDS.contains(label)) {
                                if (score >= MINIMUM_CONFIDENCE) {
                                    final String eventType = label;
                                    Log.d(TAG, "✓ WILL RECORD: " + eventType + " (score >= " + MINIMUM_CONFIDENCE + ")");
                                    new Handler(Looper.getMainLooper()).post(() -> triggerEventRecording(eventType));
                                    break;
                                } else {
                                    // Log why we're NOT recording
                                    Log.d(TAG, "✗ SKIP: " + label + " (score " + String.format("%.3f", score) + " < threshold " + MINIMUM_CONFIDENCE + ")");
                                }
                            }
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error during audio classification task.", e);
                    }
                }
            };
            // Run audio classification less frequently to reduce CPU/energy on Android 11 devices
            // Start after 2 seconds, then repeat every 5 seconds
            audioClassificationTimer.schedule(classificationTask, 2000, 5000);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start audio classification.", e);
        }
    }

    private void triggerEventRecording(String eventType) {
        if (isRecordingEvent) return;

        stopAudioClassification();
        isRecordingEvent = true;

        String filePath = getExternalFilesDir(null).getAbsolutePath() + "/" + System.currentTimeMillis() + ".mp4";
        long timestamp = System.currentTimeMillis();

        try {
            // Release previous recorder if any
            if (eventRecorder != null) {
                try {
                    eventRecorder.release();
                } catch (Exception ignored) {}
            }

            eventRecorder = new MediaRecorder();
            eventRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            eventRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            eventRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            eventRecorder.setAudioEncodingBitRate(AUDIO_BITRATE); // Better quality
            eventRecorder.setAudioSamplingRate(AUDIO_SAMPLE_RATE); // 48kHz
            eventRecorder.setOutputFile(filePath);

            eventRecorder.prepare();
            eventRecorder.start();
            Log.d(TAG, "Started recording " + eventType + " to: " + filePath);

            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                stopEventRecording(eventType, filePath, timestamp);
            }, AUDIO_RECORDING_DURATION);

        } catch (IOException | IllegalStateException e) {
            Log.e(TAG, "Failed to start event recording: " + e.getMessage(), e);
            isRecordingEvent = false;
            if (eventRecorder != null) {
                try {
                    eventRecorder.release();
                } catch (Exception ignored) {}
                eventRecorder = null;
            }
            startAudioClassification();
        }
    }

    private void stopEventRecording(String eventType, String filePath, long timestamp) {
        if (eventRecorder == null) {
            isRecordingEvent = false;
            startAudioClassification();
            return;
        }
        
        try {
            // Stop recording
            eventRecorder.stop();
            Log.d(TAG, "Stopped recording for " + eventType);
            
            // Save the event to database
            if (eventType != null && !eventType.isEmpty()) {
                saveAudioEvent(eventType, filePath, timestamp);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to stop event recorder: " + e.getMessage(), e);
            // Try to delete corrupted file
            try {
                new File(filePath).delete();
                Log.d(TAG, "Deleted corrupted audio file: " + filePath);
            } catch (Exception ignored) {}
        } finally {
            // Always clean up recorder state
            if (eventRecorder != null) {
                try {
                    eventRecorder.release();
                } catch (Exception e) {
                    Log.e(TAG, "Error releasing recorder: " + e.getMessage());
                }
                eventRecorder = null;
            }
            isRecordingEvent = false;
            startAudioClassification();
        }
    }

    private void saveAudioEvent(String eventType, String filePath, long timestamp) {
        if (currentSessionId == -1) return;
        
        // Analyze audio event for snore detection
        float confidence = 0.75f; // Confidence from classification
        
        // Process different audio event types
        if ("Snore".equals(eventType)) {
            snoreDetectionAnalyzer.recordSnoreEvent(confidence);
            sleepScoringEngine.recordSnoreEvent();
        } else if ("Cough".equals(eventType) || "Sneeze".equals(eventType)) {
            snoreDetectionAnalyzer.analyzeAudioEvent(eventType, confidence);
            sleepScoringEngine.recordAudioEvent();
        } else if ("Breathing".equals(eventType) || "Gasp".equals(eventType) || "Sigh".equals(eventType)) {
            snoreDetectionAnalyzer.analyzeAudioEvent(eventType, confidence);
            sleepScoringEngine.recordAudioEvent();
        } else {
            // For other detected sounds, record them too
            snoreDetectionAnalyzer.analyzeAudioEvent(eventType, confidence);
            sleepScoringEngine.recordAudioEvent();
        }

        ContentValues values = new ContentValues();
        values.put(DatabaseHelper.COLUMN_SESSION_ID_FK, currentSessionId);
        values.put(DatabaseHelper.COLUMN_AUDIO_TIMESTAMP, timestamp);
        values.put(DatabaseHelper.COLUMN_AUDIO_EVENT_TYPE, eventType);
        values.put(DatabaseHelper.COLUMN_AUDIO_FILE_PATH, filePath);
        values.put(DatabaseHelper.COLUMN_AUDIO_DETAILS, "Detected by YAMNet audio classifier");
        values.put(DatabaseHelper.COLUMN_AUDIO_CONFIDENCE, confidence);
        database.insert(DatabaseHelper.TABLE_AUDIO_EVENTS, null, values);
        
        Log.d(TAG, "Audio event saved: " + eventType + " at " + timestamp);
    }

    /**
     * Start periodic sleep phase classification
     */
    private void startPhaseClassification() {
        phaseClassificationTimer = new Timer();
        // lastPhase and lastPhaseStartTime should already be initialized in startNewSession
        
        TimerTask phaseTask = new TimerTask() {
            @Override
            public void run() {
                try {
                    // Classify current sleep phase every 30 seconds
                    SleepPhaseClassifier.SleepPhase currentPhase = sleepPhaseClassifier.classifyPhase(sensorAnalyzer);
                    long currentTime = System.currentTimeMillis();
                    
                    // Debounce: only commit phase change when same phase detected PHASE_STABILITY_THRESHOLD times in a row
                    if (currentPhase.equals(pendingPhase)) {
                        pendingPhaseCount++;
                        Log.d(TAG, "Phase stability count: " + pendingPhaseCount + "/" + PHASE_STABILITY_THRESHOLD + " for " + currentPhase);
                    } else {
                        // Phase changed from pending, reset debounce
                        pendingPhase = currentPhase;
                        pendingPhaseCount = 1;
                        Log.d(TAG, "Phase candidate changed to: " + currentPhase + " (resetting count)");
                    }
                    
                    // If pending phase is now stable
                    if (pendingPhaseCount >= PHASE_STABILITY_THRESHOLD) {
                        // Phase is confirmed; check if it's different from the last committed phase
                        if (lastPhase != null && !lastPhase.equals(currentPhase)) {
                            // Save the previous phase with duration
                            long phaseDuration = currentTime - lastPhaseStartTime;
                            ContentValues prevPhaseValues = new ContentValues();
                            prevPhaseValues.put(DatabaseHelper.COLUMN_SESSION_ID_FK, currentSessionId);
                            prevPhaseValues.put(DatabaseHelper.COLUMN_PHASE_TYPE, lastPhase.toString());
                            prevPhaseValues.put(DatabaseHelper.COLUMN_PHASE_START, lastPhaseStartTime);
                            prevPhaseValues.put(DatabaseHelper.COLUMN_PHASE_END, currentTime);
                            prevPhaseValues.put(DatabaseHelper.COLUMN_PHASE_DURATION, phaseDuration);
                            database.insert(DatabaseHelper.TABLE_SLEEP_PHASES, null, prevPhaseValues);

                            // Start the new phase now
                            lastPhase = currentPhase;
                            lastPhaseStartTime = currentTime;
                            pendingPhaseCount = 0; // Reset debounce counter

                            Log.d(TAG, "COMMITTED phase transition: " + lastPhase + " -> " + currentPhase + " (duration: " + phaseDuration + "ms)");
                        } else if (lastPhase == null) {
                            // First phase classification - initialize and commit
                            lastPhase = currentPhase;
                            lastPhaseStartTime = currentTime;
                            pendingPhaseCount = 0;
                            Log.d(TAG, "COMMITTED first sleep phase: " + currentPhase + " at " + currentTime);
                        }
                        // else: phase is same as last committed, no action needed
                    }
                    
                } catch (Exception e) {
                    Log.e(TAG, "Error during phase classification", e);
                }
            }
        };
        phaseClassificationTimer.schedule(phaseTask, 5000, 30000); // Start after 5 seconds, then every 30 seconds
    }

    /**
     * Stop periodic sleep phase classification
     */
    private void stopPhaseClassification() {
        if (phaseClassificationTimer != null) {
            phaseClassificationTimer.cancel();
            phaseClassificationTimer = null;
        }
    }
}
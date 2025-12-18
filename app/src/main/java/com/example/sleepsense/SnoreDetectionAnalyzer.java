package com.example.sleepsense;

/**
 * Analyzes audio events detected by YAMNet to classify snoring and other sleep-related sounds.
 * Provides detailed information about audio events during sleep.
 */
public class SnoreDetectionAnalyzer {

    private int snoreCount = 0;
    private int coughCount = 0;
    private int breathingCount = 0;
    private int otherEventCount = 0;
    private long totalSnoreDuration = 0;
    private float averageSnoreConfidence = 0;

    // Thresholds for sound classification
    private static final float SNORE_CONFIDENCE_THRESHOLD = 0.3f;
    private static final float DISRUPTIVE_EVENT_THRESHOLD = 0.2f;

    /**
     * Analyze audio classification result
     */
    public void analyzeAudioEvent(String eventLabel, float confidence) {
        if (confidence < DISRUPTIVE_EVENT_THRESHOLD) {
            return; // Ignore low confidence events
        }

        switch (eventLabel.toLowerCase()) {
            case "snore":
                recordSnoreEvent(confidence);
                break;
            case "cough":
            case "sneeze":
                coughCount++;
                break;
            case "breathing":
            case "sigh":
            case "gasp":
                breathingCount++;
                break;
            default:
                otherEventCount++;
                break;
        }
    }

    /**
     * Record a snoring event
     */
    public void recordSnoreEvent(float confidence) {
        snoreCount++;
        
        // Update average confidence
        float totalConfidence = averageSnoreConfidence * (snoreCount - 1) + confidence;
        averageSnoreConfidence = totalConfidence / snoreCount;
    }

    /**
     * Record snoring duration in milliseconds
     */
    public void addSnoreDuration(long durationMs) {
        totalSnoreDuration += durationMs;
    }

    /**
     * Get total number of snoring events detected
     */
    public int getSnoreEventCount() {
        return snoreCount;
    }

    /**
     * Get snoring severity level (0-100)
     * Based on frequency and confidence
     */
    public float getSnoringSeverity(long sessionDurationMs) {
        if (sessionDurationMs == 0) {
            return 0;
        }

        // Calculate snore events per hour
        float snorePerHour = (snoreCount / (sessionDurationMs / 3600000f));

        // Calculate severity: 0 events = 0%, 30+ events per hour = 100%
        float severity = (snorePerHour / 30) * 100;
        return Math.min(100, severity);
    }

    /**
     * Get average confidence of snoring detection
     */
    public float getAverageSnoreConfidence() {
        return averageSnoreConfidence;
    }

    /**
     * Get total snoring duration in seconds
     */
    public long getTotalSnoreDuration() {
        return totalSnoreDuration / 1000;
    }

    /**
     * Get snoring classification
     */
    public String getSnoreClassification() {
        float severity = getSnoringSeverity(1); // Placeholder
        if (severity == 0) return "Không có";
        if (severity < 20) return "Hiếm";
        if (severity < 50) return "Thỉnh thoảng";
        if (severity < 80) return "Thường xuyên";
        return "Liên tục";
    }

    /**
     * Get cough/sneeze count
     */
    public int getCoughCount() {
        return coughCount;
    }

    /**
     * Get breathing event count
     */
    public int getBreathingEventCount() {
        return breathingCount;
    }

    /**
     * Get other audio event count
     */
    public int getOtherEventCount() {
        return otherEventCount;
    }

    /**
     * Get total audio event count
     */
    public int getTotalEventCount() {
        return snoreCount + coughCount + breathingCount + otherEventCount;
    }

    /**
     * Get summary of audio analysis
     */
    public AudioAnalysisSummary getSummary(long sessionDurationMs) {
        return new AudioAnalysisSummary(
            snoreCount,
            coughCount,
            breathingCount,
            otherEventCount,
            getSnoringSeverity(sessionDurationMs),
            averageSnoreConfidence,
            totalSnoreDuration / 1000
        );
    }

    /**
     * Reset all counters
     */
    public void reset() {
        snoreCount = 0;
        coughCount = 0;
        breathingCount = 0;
        otherEventCount = 0;
        totalSnoreDuration = 0;
        averageSnoreConfidence = 0;
    }

    /**
     * Inner class for audio analysis summary
     */
    public static class AudioAnalysisSummary {
        public int snoreEvents;
        public int coughEvents;
        public int breathingEvents;
        public int otherEvents;
        public float snoreSeverity;
        public float averageConfidence;
        public long snoreDurationSeconds;

        public AudioAnalysisSummary(int snore, int cough, int breathing, int other,
                                  float severity, float confidence, long duration) {
            this.snoreEvents = snore;
            this.coughEvents = cough;
            this.breathingEvents = breathing;
            this.otherEvents = other;
            this.snoreSeverity = severity;
            this.averageConfidence = confidence;
            this.snoreDurationSeconds = duration;
        }
    }
}

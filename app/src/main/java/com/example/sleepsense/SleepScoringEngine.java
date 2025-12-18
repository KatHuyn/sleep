package com.example.sleepsense;

/**
 * Calculates Sleep Score based on various factors:
 * - Motion and restlessness (lower is better)
 * - Environmental factors (dark environment is better)
 * - Audio events (snoring frequency)
 * - Sleep duration
 * - Sleep phase distribution
 *
 * Score range: 0-100 where higher is better sleep quality
 */
public class SleepScoringEngine {

    private static final float MOTION_WEIGHT = 0.25f;
    private static final float ENVIRONMENT_WEIGHT = 0.15f;
    private static final float AUDIO_EVENTS_WEIGHT = 0.20f;
    private static final float CONTINUITY_WEIGHT = 0.20f;
    private static final float PHASE_DISTRIBUTION_WEIGHT = 0.20f;

    private SensorDataAnalyzer sensorAnalyzer;
    private int snoreEventCount = 0;
    private int totalAudioEvents = 0;
    private long sessionDuration = 0;
    private float deepSleepPercentage = 0;
    private float remSleepPercentage = 0;
    private float lightSleepPercentage = 0;

    public SleepScoringEngine(SensorDataAnalyzer sensorAnalyzer) {
        this.sensorAnalyzer = sensorAnalyzer;
    }

    /**
     * Update sleep session duration
     */
    public void updateSessionDuration(long durationMs) {
        this.sessionDuration = durationMs;
    }

    /**
     * Record snoring event
     */
    public void recordSnoreEvent() {
        snoreEventCount++;
        totalAudioEvents++;
    }

    /**
     * Record other audio event (cough, breathing, etc.)
     */
    public void recordAudioEvent() {
        totalAudioEvents++;
    }

    /**
     * Update sleep phase distribution
     */
    public void updateSleepPhases(float deepPercentage, float remPercentage, float lightPercentage) {
        this.deepSleepPercentage = deepPercentage;
        this.remSleepPercentage = remPercentage;
        this.lightSleepPercentage = lightPercentage;
    }

    /**
     * Calculate motion quality score (0-100)
     * Based on restlessness detected from accelerometer/gyroscope
     */
    private float calculateMotionScore() {
        float restlessnessScore = sensorAnalyzer.getRestlessnessScore(); // 0-1
        // Convert to 0-100 scale, invert so lower restlessness = higher score
        return (1 - restlessnessScore) * 100;
    }

    /**
     * Calculate environment quality score (0-100)
     * Factors: lighting conditions
     */
    private float calculateEnvironmentScore() {
        boolean isDark = sensorAnalyzer.isEnvironmentDark();
        return isDark ? 100 : 50; // Dark environment gets full score
    }

    /**
     * Calculate audio quality score (0-100)
     * Based on frequency of disruptive audio events (snoring)
     */
    private float calculateAudioEventScore() {
        if (sessionDuration == 0) {
            return 100; // No data yet
        }

        // Calculate events per hour
        float eventsPerHour = (totalAudioEvents / (sessionDuration / 3600000f));

        // Snoring events are more significant
        float snoreWeight = snoreEventCount * 2;
        float otherWeight = (totalAudioEvents - snoreEventCount);
        float weightedEvents = snoreWeight + otherWeight;
        float weightedEventsPerHour = (weightedEvents / (sessionDuration / 3600000f));

        // Score calculation: fewer events = higher score
        // Normal sleep: 10-20 events per hour is acceptable
        // >40 events per hour is problematic
        float score = 100 - (weightedEventsPerHour * 2.5f);
        return Math.max(0, Math.min(100, score));
    }

    /**
     * Calculate sleep continuity score (0-100)
     * Based on session duration and consistency
     */
    private float calculateContinuityScore() {
        // Minimum 4 hours is needed for good sleep
        // 7-9 hours is optimal
        long sessionHours = sessionDuration / 3600000;

        if (sessionHours < 4) {
            return (sessionHours / 4) * 60; // 0-60 points for <4 hours
        } else if (sessionHours <= 9) {
            // 4-9 hours: 60-100 points
            return 60 + ((sessionHours - 4) / 5) * 40;
        } else {
            // >9 hours: 80-100 points
            return Math.min(100, 80 + (sessionHours - 9) * 5);
        }
    }

    /**
     * Calculate sleep phase quality score (0-100)
     * Ideal: Deep sleep 15-20%, REM 20-25%, Light 55-70%
     */
    private float calculatePhaseDistributionScore() {
        float deepDiff = Math.abs(deepSleepPercentage - 17.5f); // Ideal is 15-20%
        float remDiff = Math.abs(remSleepPercentage - 22.5f);   // Ideal is 20-25%
        float lightDiff = Math.abs(lightSleepPercentage - 60f); // Ideal is 55-70%

        float totalDiff = deepDiff + remDiff + lightDiff;
        float score = 100 - (totalDiff * 1.5f); // Weight the differences

        return Math.max(0, Math.min(100, score));
    }

    /**
     * Calculate overall sleep score (0-100)
     */
    public float calculateOverallSleepScore() {
        float motionScore = calculateMotionScore();
        float environmentScore = calculateEnvironmentScore();
        float audioScore = calculateAudioEventScore();
        float continuityScore = calculateContinuityScore();
        float phaseScore = calculatePhaseDistributionScore();

        float overallScore = (
            motionScore * MOTION_WEIGHT +
            environmentScore * ENVIRONMENT_WEIGHT +
            audioScore * AUDIO_EVENTS_WEIGHT +
            continuityScore * CONTINUITY_WEIGHT +
            phaseScore * PHASE_DISTRIBUTION_WEIGHT
        );

        return Math.max(0, Math.min(100, overallScore));
    }

    /**
     * Get detailed scoring breakdown
     */
    public SleepScoreBreakdown getScoreBreakdown() {
        return new SleepScoreBreakdown(
            calculateMotionScore(),
            calculateEnvironmentScore(),
            calculateAudioEventScore(),
            calculateContinuityScore(),
            calculatePhaseDistributionScore(),
            calculateOverallSleepScore()
        );
    }

    /**
     * Get sleep quality rating
     */
    public String getSleepQualityRating(float score) {
        if (score >= 85) return "Xuất sắc";
        if (score >= 70) return "Tốt";
        if (score >= 55) return "Trung bình";
        if (score >= 40) return "Kém";
        return "Rất kém";
    }

    /**
     * Inner class for sleep score breakdown
     */
    public static class SleepScoreBreakdown {
        public float motionScore;
        public float environmentScore;
        public float audioScore;
        public float continuityScore;
        public float phaseScore;
        public float overallScore;

        public SleepScoreBreakdown(float motion, float environment, float audio,
                                 float continuity, float phase, float overall) {
            this.motionScore = motion;
            this.environmentScore = environment;
            this.audioScore = audio;
            this.continuityScore = continuity;
            this.phaseScore = phase;
            this.overallScore = overall;
        }
    }
}

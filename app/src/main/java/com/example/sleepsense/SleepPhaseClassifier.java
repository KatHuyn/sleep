package com.example.sleepsense;

/**
 * Classifies sleep phases (Light, Deep, REM) based on accelerometer and gyroscope data.
 * Uses machine learning heuristics to estimate sleep depth and REM periods.
 */
public class SleepPhaseClassifier {

    public enum SleepPhase {
        LIGHT("Light Sleep", "#FFD700"),      // Yellow
        DEEP("Deep Sleep", "#0066FF"),         // Blue
        REM("REM Sleep", "#FF6600");           // Orange

        private final String label;
        private final String color;

        SleepPhase(String label, String color) {
            this.label = label;
            this.color = color;
        }

        public String getLabel() { return label; }
        public String getColor() { return color; }
    }

    private static final float MOTION_THRESHOLD_DEEP = 0.5f;  // Low motion = deep sleep
    private static final float MOTION_THRESHOLD_REM = 2.0f;   // Higher motion = REM sleep
    private static final float ANGULAR_THRESHOLD_REM = 20.0f; // Higher rotation = REM sleep

    private float lastMotionIntensity = 0;
    private float lastAngularVelocity = 0;
    private float phaseScore = 0; // 0 = Deep, 1 = Light, 2 = REM

    private long lightSleepDuration = 0;
    private long deepSleepDuration = 0;
    private long remSleepDuration = 0;

    /**
     * Classify current sleep phase based on sensor data
     */
    public SleepPhase classifyPhase(SensorDataAnalyzer sensorAnalyzer) {
        lastMotionIntensity = sensorAnalyzer.getMotionIntensity();
        lastAngularVelocity = sensorAnalyzer.getAngularVelocity();

        // Calculate phase score using motion and angular velocity
        return calculatePhase();
    }

    /**
     * Internal method to determine phase based on thresholds
     */
    private SleepPhase calculatePhase() {
        // REM sleep typically has more movement and eye movements (detected as angular velocity)
        // Deep sleep has minimal movement
        // Light sleep is in between

        if (lastAngularVelocity > ANGULAR_THRESHOLD_REM) {
            // High angular velocity suggests REM sleep (eye movements, twitches)
            phaseScore = 2.0f;
            return SleepPhase.REM;
        }

        if (lastMotionIntensity < MOTION_THRESHOLD_DEEP) {
            // Very low motion indicates deep sleep
            phaseScore = 0.0f;
            return SleepPhase.DEEP;
        }

        if (lastMotionIntensity < MOTION_THRESHOLD_REM) {
            // Moderate motion indicates light sleep
            phaseScore = 1.0f;
            return SleepPhase.LIGHT;
        }

        // High motion could indicate REM or waking
        phaseScore = 2.0f;
        return SleepPhase.REM;
    }

    /**
     * Get sleep phase probability (more sophisticated than hard classification)
     */
    public SleepPhaseProbability getSleepPhaseProbability() {
        float deepProb, lightProb, remProb;

        // Normalize motion intensity (0-1 scale)
        float normalizedMotion = Math.min(1, lastMotionIntensity / 2.0f);

        // Normalize angular velocity
        float normalizedAngular = Math.min(1, lastAngularVelocity / 50f);

        // Deep sleep: very low motion, low angular velocity
        deepProb = (1 - normalizedMotion) * (1 - normalizedAngular) * 0.8f;

        // REM sleep: moderate-high motion, high angular velocity
        remProb = (normalizedMotion * 0.7f + normalizedAngular * 0.6f) * 0.8f;

        // Light sleep: complement (moderate motion, moderate angular velocity)
        lightProb = 1.0f - deepProb - remProb;

        // Normalize to sum to 1
        float total = deepProb + lightProb + remProb;
        if (total > 0) {
            deepProb /= total;
            lightProb /= total;
            remProb /= total;
        }

        return new SleepPhaseProbability(deepProb, lightProb, remProb);
    }

    /**
     * Record time in each sleep phase
     */
    public void recordPhaseTime(SleepPhase phase, long durationMs) {
        switch (phase) {
            case LIGHT:
                lightSleepDuration += durationMs;
                break;
            case DEEP:
                deepSleepDuration += durationMs;
                break;
            case REM:
                remSleepDuration += durationMs;
                break;
        }
    }

    /**
     * Get sleep phase distribution
     */
    public SleepPhaseDistribution getPhaseDistribution() {
        long totalDuration = lightSleepDuration + deepSleepDuration + remSleepDuration;

        float lightPercentage = totalDuration > 0 ? (lightSleepDuration * 100f / totalDuration) : 0;
        float deepPercentage = totalDuration > 0 ? (deepSleepDuration * 100f / totalDuration) : 0;
        float remPercentage = totalDuration > 0 ? (remSleepDuration * 100f / totalDuration) : 0;

        return new SleepPhaseDistribution(
            lightPercentage,
            deepPercentage,
            remPercentage,
            lightSleepDuration,
            deepSleepDuration,
            remSleepDuration
        );
    }

    /**
     * Get sleep cycle information
     * A typical sleep cycle is 90 minutes and includes all phases
     */
    public SleepCycleInfo getSleepCycleInfo() {
        long totalDuration = lightSleepDuration + deepSleepDuration + remSleepDuration;
        int cycleCounts = (int) (totalDuration / (90 * 60 * 1000)); // 90 minutes per cycle
        int completeCycles = Math.max(1, cycleCounts); // At least 1 cycle

        return new SleepCycleInfo(
            completeCycles,
            totalDuration / (1000 * 60), // Minutes
            getTotalDeepSleepQuality()
        );
    }

    /**
     * Calculate deep sleep quality (0-100)
     * Ideal is 15-20% of total sleep time
     */
    private float getTotalDeepSleepQuality() {
        SleepPhaseDistribution dist = getPhaseDistribution();
        float deepPercentage = dist.deepPercentage;

        if (deepPercentage >= 15 && deepPercentage <= 20) {
            return 100;
        } else if (deepPercentage < 15) {
            return (deepPercentage / 15) * 100;
        } else {
            return 100 - ((deepPercentage - 20) * 5);
        }
    }

    /**
     * Get current phase score
     */
    public float getPhaseScore() {
        return phaseScore;
    }

    /**
     * Reset all counters
     */
    public void reset() {
        lightSleepDuration = 0;
        deepSleepDuration = 0;
        remSleepDuration = 0;
        lastMotionIntensity = 0;
        lastAngularVelocity = 0;
        phaseScore = 0;
    }

    /**
     * Inner class for sleep phase probabilities
     */
    public static class SleepPhaseProbability {
        public float deepProb;
        public float lightProb;
        public float remProb;

        public SleepPhaseProbability(float deep, float light, float rem) {
            this.deepProb = deep;
            this.lightProb = light;
            this.remProb = rem;
        }

        public SleepPhase getDominantPhase() {
            if (deepProb > lightProb && deepProb > remProb) {
                return SleepPhase.DEEP;
            } else if (remProb > lightProb) {
                return SleepPhase.REM;
            }
            return SleepPhase.LIGHT;
        }
    }

    /**
     * Inner class for sleep phase distribution
     */
    public static class SleepPhaseDistribution {
        public float lightPercentage;
        public float deepPercentage;
        public float remPercentage;
        public long lightDurationMs;
        public long deepDurationMs;
        public long remDurationMs;

        public SleepPhaseDistribution(float light, float deep, float rem,
                                     long lightDur, long deepDur, long remDur) {
            this.lightPercentage = light;
            this.deepPercentage = deep;
            this.remPercentage = rem;
            this.lightDurationMs = lightDur;
            this.deepDurationMs = deepDur;
            this.remDurationMs = remDur;
        }
    }

    /**
     * Inner class for sleep cycle information
     */
    public static class SleepCycleInfo {
        public int cycleCount;
        public long totalMinutes;
        public float deepSleepQuality;

        public SleepCycleInfo(int cycles, long minutes, float quality) {
            this.cycleCount = cycles;
            this.totalMinutes = minutes;
            this.deepSleepQuality = quality;
        }

        public String getQualityDescription() {
            if (deepSleepQuality >= 85) return "Xuất sắc";
            if (deepSleepQuality >= 70) return "Tốt";
            if (deepSleepQuality >= 55) return "Trung bình";
            if (deepSleepQuality >= 40) return "Kém";
            return "Rất kém";
        }
    }
}

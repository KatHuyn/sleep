package com.example.sleepsense;

import android.hardware.SensorEvent;
import java.util.LinkedList;
import java.util.Queue;

/**
 * Analyzes sensor data from accelerometer, gyroscope, and light sensor
 * to extract meaningful features for sleep quality assessment.
 */
public class SensorDataAnalyzer {

    private static final int WINDOW_SIZE = 100; // samples for feature extraction
    private Queue<Float[]> accelerometerBuffer;
    private Queue<Float[]> gyroscopeBuffer;
    private Queue<Float> lightSensorBuffer;

    private float lastLightLevel = 0;
    private long lastUpdateTime = 0;

    public SensorDataAnalyzer() {
        accelerometerBuffer = new LinkedList<>();
        gyroscopeBuffer = new LinkedList<>();
        lightSensorBuffer = new LinkedList<>();
    }

    /**
     * Add accelerometer data point
     */
    public void addAccelerometerData(float x, float y, float z) {
        Float[] data = {x, y, z};
        accelerometerBuffer.offer(data);
        if (accelerometerBuffer.size() > WINDOW_SIZE) {
            accelerometerBuffer.poll();
        }
    }

    /**
     * Add gyroscope data point
     */
    public void addGyroscopeData(float x, float y, float z) {
        Float[] data = {x, y, z};
        gyroscopeBuffer.offer(data);
        if (gyroscopeBuffer.size() > WINDOW_SIZE) {
            gyroscopeBuffer.poll();
        }
    }

    /**
     * Add light sensor data
     */
    public void addLightSensorData(float lightLevel) {
        lastLightLevel = lightLevel;
        lightSensorBuffer.offer(lightLevel);
        if (lightSensorBuffer.size() > WINDOW_SIZE) {
            lightSensorBuffer.poll();
        }
        lastUpdateTime = System.currentTimeMillis();
    }

    /**
     * Calculate the magnitude of 3D vector (acceleration or angular velocity)
     */
    private float calculateMagnitude(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * Get average motion intensity from accelerometer
     * Lower values indicate stillness (typical during sleep)
     */
    public float getMotionIntensity() {
        if (accelerometerBuffer.isEmpty()) {
            return 0;
        }

        float sum = 0;
        for (Float[] data : accelerometerBuffer) {
            float mag = calculateMagnitude(data[0], data[1], data[2]);
            // Remove gravity component (approximately 9.8 m/s²)
            sum += Math.abs(mag - 9.8f);
        }

        return sum / accelerometerBuffer.size();
    }

    /**
     * Get angular velocity (from gyroscope)
     * Lower values indicate less head/body movement
     */
    public float getAngularVelocity() {
        if (gyroscopeBuffer.isEmpty()) {
            return 0;
        }

        float sum = 0;
        for (Float[] data : gyroscopeBuffer) {
            float mag = calculateMagnitude(data[0], data[1], data[2]);
            sum += mag;
        }

        return sum / gyroscopeBuffer.size();
    }

    /**
     * Get ambient light level
     * Lower values indicate dark environment (bedroom)
     */
    public float getAmbientLight() {
        return lastLightLevel;
    }

    /**
     * Check if environment is dark (lights are off)
     * Threshold: less than 10 lux is considered dark
     */
    public boolean isEnvironmentDark() {
        return lastLightLevel < 10;
    }

    /**
     * Get position stability (low variance = stable position)
     * Used to detect REM sleep vs deep sleep
     */
    public float getPositionStability() {
        if (accelerometerBuffer.size() < 2) {
            return 1.0f; // Maximum stability if no data
        }

        float mean = 0;
        for (Float[] data : accelerometerBuffer) {
            mean += calculateMagnitude(data[0], data[1], data[2]);
        }
        mean /= accelerometerBuffer.size();

        float variance = 0;
        for (Float[] data : accelerometerBuffer) {
            float mag = calculateMagnitude(data[0], data[1], data[2]);
            variance += (mag - mean) * (mag - mean);
        }
        variance /= accelerometerBuffer.size();

        // Return inverse of standard deviation (higher = more stable)
        // Clamped between 0 and 1
        float stdDev = (float) Math.sqrt(variance);
        return Math.max(0, 1 - (stdDev / 10)); // Normalized by typical motion range
    }

    /**
     * Get restlessness score (0-1)
     * Based on accelerometer and gyroscope movements
     */
    public float getRestlessnessScore() {
        float motionIntensity = getMotionIntensity();
        float angularVelocity = getAngularVelocity();

        // Normalize values to 0-1 range
        // Typical sleep motion: < 2.0 m/s² acceleration, < 50 deg/s rotation
        float normalizedMotion = Math.min(1, motionIntensity / 2.0f);
        float normalizedRotation = Math.min(1, angularVelocity / 50f);

        // Restlessness is combination of both
        return (normalizedMotion * 0.6f + normalizedRotation * 0.4f);
    }

    /**
     * Clear all buffers
     */
    public void reset() {
        accelerometerBuffer.clear();
        gyroscopeBuffer.clear();
        lightSensorBuffer.clear();
        lastLightLevel = 0;
    }

    /**
     * Get buffer statistics for debugging
     */
    public String getBufferStats() {
        return String.format(
            "Accel: %d, Gyro: %d, Light: %d, Motion: %.2f, Angular: %.2f, Light: %.1f lux",
            accelerometerBuffer.size(),
            gyroscopeBuffer.size(),
            lightSensorBuffer.size(),
            getMotionIntensity(),
            getAngularVelocity(),
            getAmbientLight()
        );
    }
}

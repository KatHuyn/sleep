package com.example.sleepsense;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private Button toggleTrackingButton;
    private Button historyButton;
    private TextView statusTextView;
    // We will manage this state via the service in the future, for now, this is ok.
    private static boolean isTracking = false;

    private final ActivityResultLauncher<String[]> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), permissions -> {
                boolean allPermissionsGranted = true;
                for (Boolean isGranted : permissions.values()) {
                    if (!isGranted) {
                        allPermissionsGranted = false;
                        break;
                    }
                }

                if (allPermissionsGranted) {
                    checkBatteryOptimizationsAndStart();
                } else {
                    Toast.makeText(this, "Quyền chưa được cấp.", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toggleTrackingButton = findViewById(R.id.toggleTrackingButton);
        historyButton = findViewById(R.id.historyButton);
        statusTextView = findViewById(R.id.statusTextView);

        toggleTrackingButton.setOnClickListener(v -> {
            if (isTracking) {
                stopSleepTracking();
            } else {
                if (hasPermissions()) {
                    checkBatteryOptimizationsAndStart();
                } else {
                    requestPermissionLauncher.launch(getRequiredPermissions());
                }
            }
        });

        historyButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, SessionHistoryActivity.class);
            startActivity(intent);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The service is the source of truth for the tracking state.
        // We can check a static variable in the service, but for now, we'll leave it as is.
        updateUI();
    }

    private void checkBatteryOptimizationsAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
                new AlertDialog.Builder(this)
                        .setTitle("Yêu cầu quyền chạy nền")
                        .setMessage("Để đảm bảo ứng dụng có thể theo dõi suốt đêm, bạn cần cho phép ứng dụng chạy trong nền mà không bị hạn chế. Vui lòng chọn \"Không hạn chế\" trong cài đặt tiếp theo.")
                        .setPositiveButton("Đi đến Cài đặt", (dialog, which) -> {
                            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                            intent.setData(Uri.parse("package:" + getPackageName()));
                            startActivity(intent);
                        })
                        .setNegativeButton("Hủy", null)
                        .show();
            } else {
                startSleepTracking();
            }
        } else {
            startSleepTracking();
        }
    }

    private String[] getRequiredPermissions() {
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.RECORD_AUDIO);
        permissions.add(Manifest.permission.BODY_SENSORS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return permissions.toArray(new String[0]);
    }

    private boolean hasPermissions() {
        for (String permission : getRequiredPermissions()) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private void startSleepTracking() {
        Intent serviceIntent = new Intent(this, SleepTrackingService.class);
        // Use startForegroundService to ensure the service is not killed.
        ContextCompat.startForegroundService(this, serviceIntent);
        isTracking = true;
        updateUI();
    }

    private void stopSleepTracking() {
        Intent serviceIntent = new Intent(this, SleepTrackingService.class);
        stopService(serviceIntent);
        isTracking = false;
        updateUI();

        Intent resultsIntent = new Intent(this, ResultsActivity.class);
        startActivity(resultsIntent);
    }

    private void updateUI() {
        if (isTracking) {
            statusTextView.setText("Đang theo dõi...");
            toggleTrackingButton.setText("Dừng theo dõi");
            historyButton.setEnabled(false);
        } else {
            statusTextView.setText("Sẵn sàng để theo dõi");
            toggleTrackingButton.setText("Bắt đầu theo dõi");
            historyButton.setEnabled(true);
        }
    }
}
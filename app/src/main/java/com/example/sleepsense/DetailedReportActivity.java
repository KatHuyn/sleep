package com.example.sleepsense;

import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Cell;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.Table;
import com.itextpdf.layout.properties.TextAlignment;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import android.view.ViewGroup;
import android.widget.LinearLayout.LayoutParams;
import android.text.TextUtils;

/**
 * Activity to display detailed sleep analysis report with charts and PDF generation
 */
public class DetailedReportActivity extends AppCompatActivity {

    private TextView reportTextView;
    private Button generatePdfButton;
    private Button backButton;
    private ProgressBar loadingProgressBar;
    private ScrollView reportScrollView;
    private LinearLayout audioGroupsContainer;

    private long sessionId = -1;
    private DatabaseHelper dbHelper;
    private SQLiteDatabase database;

    private SleepSessionData sessionData;
    private List<SleepPhaseEntry> phaseEntries;
    private Map<String, List<AudioEventRecord>> audioEventMap = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detailed_report);

        reportTextView = findViewById(R.id.reportTextView);
        audioGroupsContainer = findViewById(R.id.audioGroupsContainer);
        generatePdfButton = findViewById(R.id.generatePdfButton);
        backButton = findViewById(R.id.backButton);
        loadingProgressBar = findViewById(R.id.loadingProgressBar);
        reportScrollView = findViewById(R.id.reportScrollView);

        dbHelper = new DatabaseHelper(this);
        database = dbHelper.getReadableDatabase();

        // Get session ID from intent
        Intent intent = getIntent();
        sessionId = intent.getLongExtra("session_id", -1);

        if (sessionId == -1) {
            Toast.makeText(this, "Không tìm thấy phiên làm việc", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        loadSessionData();
        displayReport();

        generatePdfButton.setOnClickListener(v -> generatePDF());
        backButton.setOnClickListener(v -> finish());
    }

    /**
     * Load session data from database
     */
    private void loadSessionData() {
        sessionData = new SleepSessionData();
        phaseEntries = new ArrayList<>();

        // Load session info
        try (Cursor cursor = database.query(
            DatabaseHelper.TABLE_SLEEP_SESSIONS,
            null,
            DatabaseHelper.COLUMN_SESSION_ID + " = ?",
            new String[]{String.valueOf(sessionId)},
            null, null, null
        )) {
            if (cursor.moveToFirst()) {
                sessionData.startTime = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_START_TIME));
                sessionData.endTime = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_END_TIME));
                int scoreIndex = cursor.getColumnIndex(DatabaseHelper.COLUMN_SLEEP_SCORE);
                if (scoreIndex >= 0) {
                    sessionData.sleepScore = cursor.getFloat(scoreIndex);
                }
            }
        }

        // Load sleep phases
        try (Cursor cursor = database.query(
            DatabaseHelper.TABLE_SLEEP_PHASES,
            null,
            DatabaseHelper.COLUMN_SESSION_ID_FK + " = ?",
            new String[]{String.valueOf(sessionId)},
            null, null, DatabaseHelper.COLUMN_PHASE_START + " ASC"
        )) {
            while (cursor.moveToNext()) {
                String phaseType = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_PHASE_TYPE));
                long duration = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_PHASE_DURATION));
                long phaseStart = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_PHASE_START));
                long phaseEnd = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_PHASE_END));

                phaseEntries.add(new SleepPhaseEntry(phaseType, phaseStart, phaseEnd, duration));

                if ("DEEP".equals(phaseType)) {
                    sessionData.deepSleepTime += duration;
                } else if ("LIGHT".equals(phaseType)) {
                    sessionData.lightSleepTime += duration;
                } else if ("REM".equals(phaseType)) {
                    sessionData.remSleepTime += duration;
                }
            }
        }

        // Load audio events
        try (Cursor cursor = database.query(
            DatabaseHelper.TABLE_AUDIO_EVENTS,
            null,
            DatabaseHelper.COLUMN_SESSION_ID_FK + " = ?",
            new String[]{String.valueOf(sessionId)},
            null, null, null
        )) {
            while (cursor.moveToNext()) {
                String eventType = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_AUDIO_EVENT_TYPE));
                String filePath = null;
                int pathIndex = cursor.getColumnIndex(DatabaseHelper.COLUMN_AUDIO_FILE_PATH);
                if (pathIndex >= 0) {
                    filePath = cursor.getString(pathIndex);
                }
                long ts = cursor.getLong(cursor.getColumnIndexOrThrow(DatabaseHelper.COLUMN_AUDIO_TIMESTAMP));
                float conf = 0f;
                int confIndex = cursor.getColumnIndex(DatabaseHelper.COLUMN_AUDIO_CONFIDENCE);
                if (confIndex >= 0) {
                    conf = cursor.getFloat(confIndex);
                }

                // Add to map grouped by event type
                List<AudioEventRecord> list = audioEventMap.get(eventType);
                if (list == null) {
                    list = new ArrayList<>();
                    audioEventMap.put(eventType, list);
                }
                list.add(new AudioEventRecord(eventType, filePath, ts, conf));

                // keep old counters for summary
                if ("Snore".equalsIgnoreCase(eventType)) {
                    sessionData.snoreCount++;
                } else if ("Cough".equalsIgnoreCase(eventType)) {
                    sessionData.coughCount++;
                } else if ("Breathing".equalsIgnoreCase(eventType) || "Breath".equalsIgnoreCase(eventType)) {
                    sessionData.breathingCount++;
                }
                sessionData.totalAudioEvents++;
            }
        }

        // Calculate totals
        sessionData.totalSleepTime = sessionData.deepSleepTime + sessionData.lightSleepTime + sessionData.remSleepTime;
        if (sessionData.totalSleepTime > 0) {
            sessionData.deepPercentage = (sessionData.deepSleepTime * 100f) / sessionData.totalSleepTime;
            sessionData.lightPercentage = (sessionData.lightSleepTime * 100f) / sessionData.totalSleepTime;
            sessionData.remPercentage = (sessionData.remSleepTime * 100f) / sessionData.totalSleepTime;
        }
    }

    /**
     * Display the report on screen
     */
    private void displayReport() {
        StringBuilder report = new StringBuilder();

        // Header
        report.append("═══════════════════════════════════\n");
        report.append("   BÁO CÁO PHÂN TÍCH GIẤC NGỦ\n");
        report.append("═══════════════════════════════════\n\n");

        // Session info
        SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault());
        report.append("📅 THÔNG TIN PHIÊN:\n");
        report.append("   Bắt đầu: ").append(dateFormat.format(new Date(sessionData.startTime))).append("\n");
        report.append("   Kết thúc: ").append(dateFormat.format(new Date(sessionData.endTime))).append("\n");
        long sessionDurationMs = 0;
        if (sessionData.endTime > sessionData.startTime) {
            sessionDurationMs = sessionData.endTime - sessionData.startTime;
        }
        report.append("   Thời lượng (phiên): ").append(formatDuration(sessionDurationMs)).append("\n");
        report.append("   Thời lượng (tổng giai đoạn): ").append(formatDuration(sessionData.totalSleepTime)).append("\n\n");

        // Sleep score
        report.append("⭐ ĐIỂM NGỦ:\n");
        report.append("   Tổng điểm: ").append(String.format("%.1f/100", sessionData.sleepScore)).append("\n");
        report.append("   Đánh giá: ").append(getSleepQualityRating(sessionData.sleepScore)).append("\n\n");

        // Sleep phases
        report.append("🌙 GIAI ĐOẠN GIẤC NGỦ:\n");
        report.append("   Ngủ sâu: ").append(String.format("%.1f%%", sessionData.deepPercentage))
               .append(" (").append(formatDuration(sessionData.deepSleepTime)).append(")\n");
        report.append("   Ngủ nhẹ: ").append(String.format("%.1f%%", sessionData.lightPercentage))
               .append(" (").append(formatDuration(sessionData.lightSleepTime)).append(")\n");
        report.append("   REM: ").append(String.format("%.1f%%", sessionData.remPercentage))
               .append(" (").append(formatDuration(sessionData.remSleepTime)).append(")\n\n");

        // Detailed phase timeline
        if (!phaseEntries.isEmpty()) {
            report.append("📍 CHI TIẾT CÁC GIAI ĐOẠN:\n");
            SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            for (int i = 0; i < phaseEntries.size(); i++) {
                SleepPhaseEntry phase = phaseEntries.get(i);
                report.append("   #").append(i + 1).append(" ")
                        .append(getPhaseEmoji(phase.phaseType))
                        .append(" ").append(phase.phaseType);
                if (phase.phaseStart > 0) {
                    report.append(" (").append(timeFormat.format(new Date(phase.phaseStart))).append(")");
                }
                report.append(" - ").append(formatDuration(phase.duration)).append("\n");
            }
            report.append("\n");
        }

        // Audio events
        report.append("🔊 SỰ KIỆN ÂM THANH:\n");
        report.append("   Tổng sự kiện: ").append(sessionData.totalAudioEvents).append("\n");
        report.append("   - Ngáy: ").append(sessionData.snoreCount).append("\n");
        report.append("   - Ho: ").append(sessionData.coughCount).append("\n");
        report.append("   - Thở: ").append(sessionData.breathingCount).append("\n\n");

        // Recommendations
        report.append("💡 GỢI Ý CẢI THIỆN:\n");
        report.append(getRecommendations()).append("\n");

        // Sleep phase optimization guide
        report.append("\n📚 HƯỚNG DẪN CÁC GIAI ĐOẠN GIẤC NGỦ:\n\n");
        
        report.append("🌙 Ngủ nhẹ (Light Sleep):\n");
        report.append("   • Là giai đoạn chuyển tiếp từ thức sang ngủ\n");
        report.append("   • Chiếm 50-60% thời gian ngủ (lý tưởng)\n");
        report.append("   • Không ngủ yên, dễ bị tỉnh\n");
        report.append("   • Cách cải thiện: Tránh caffeine, stress\n\n");
        
        report.append("😴 Ngủ sâu (Deep Sleep):\n");
        report.append("   • Giai đoạn phục hồi, tái tạo năng lượng\n");
        report.append("   • Lý tưởng: 15-20% thời gian ngủ\n");
        report.append("   • Khó tỉnh dậy, mơ ít\n");
        report.append("   • Cách tăng: Tập thể dục 4-6p trước ngủ\n");
        report.append("   • Giảm ánh sáng xanh, dùng đèn tối\n\n");
        
        report.append("👁️ REM (Rapid Eye Movement):\n");
        report.append("   • Giai đoạn mơ, xử lý cảm xúc, trí nhớ\n");
        report.append("   • Lý tưởng: 20-25% thời gian ngủ\n");
        report.append("   • Mắt chuyển động nhanh, cơ liệt động\n");
        report.append("   • Cách tăng: Ngủ đủ 7-9 tiếng/đêm\n");
        report.append("   • Thức dậy bình thường hỗ trợ REM\n\n");

        report.append("✨ Mẹo để có giấc ngủ chất lượng:\n");
        report.append("   ✓ Ngủ vào lúc cố định mỗi ngày\n");
        report.append("   ✓ Phòng ngủ mát (18-21°C), tối, yên tĩnh\n");
        report.append("   ✓ Không dùng điện thoại 30 phút trước ngủ\n");
        report.append("   ✓ Tập thể dục đều đặn (buổi sáng/chiều)\n");
        report.append("   ✓ Tránh ăn nặng trước ngủ 2-3 tiếng\n");
        report.append("   ✓ Giảm rượu, caffeine vào buổi chiều\n");
        report.append("   ✓ Nằm bình thường (bao: Side, Back)\n");

        reportTextView.setText(report.toString());
        // Populate grouped audio lists below the textual report
        populateAudioGroups();
    }

    /**
     * Get sleep quality rating
     */
    private String getSleepQualityRating(float score) {
        if (score >= 85) return "Xuất sắc 😊";
        if (score >= 70) return "Tốt 👍";
        if (score >= 55) return "Trung bình 😐";
        if (score >= 40) return "Kém 😞";
        return "Rất kém 😢";
    }

    /**
     * Get emoji for phase type
     */
    private String getPhaseEmoji(String phaseType) {
        if ("DEEP".equals(phaseType)) return "😴";
        if ("REM".equals(phaseType)) return "👁️";
        return "🌙";
    }

    /**
     * Populate grouped audio event views under the report. Each group is collapsible and lists recorded files.
     */
    private void populateAudioGroups() {
        if (audioGroupsContainer == null) return;
        audioGroupsContainer.removeAllViews();

        if (audioEventMap.isEmpty()) {
            TextView noEvents = new TextView(this);
            noEvents.setText("Không có bản ghi âm nào");
            noEvents.setPadding(8, 8, 8, 8);
            audioGroupsContainer.addView(noEvents);
            return;
        }

        // Iterate in deterministic order: alphabetically by event type
        List<String> types = new ArrayList<>(audioEventMap.keySet());
        java.util.Collections.sort(types);

        for (String type : types) {
            List<AudioEventRecord> records = audioEventMap.get(type);
            if (records == null || records.isEmpty()) continue;

            // Header
            TextView header = new TextView(this);
            header.setText(type + " (" + records.size() + ")");
            header.setTextSize(16);
            header.setPadding(12, 12, 12, 12);
            header.setBackgroundColor(0xFFEFEFEF);
            header.setEllipsize(TextUtils.TruncateAt.END);
            header.setMaxLines(1);

            // Container for files (initially gone)
            LinearLayout filesContainer = new LinearLayout(this);
            filesContainer.setOrientation(LinearLayout.VERTICAL);
            filesContainer.setVisibility(View.GONE);
            filesContainer.setPadding(8, 8, 8, 8);

            // Toggle visibility when header clicked
            header.setOnClickListener(v -> {
                if (filesContainer.getVisibility() == View.GONE) {
                    filesContainer.setVisibility(View.VISIBLE);
                } else {
                    filesContainer.setVisibility(View.GONE);
                }
            });

            // Add each record row
            SimpleDateFormat tsFormat = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault());
            for (AudioEventRecord rec : records) {
                TextView tv = new TextView(this);
                String label = (rec.filePath != null ? new File(rec.filePath).getName() : "(không có tệp)");
                if (rec.timestamp > 0) label += " — " + tsFormat.format(new Date(rec.timestamp));
                tv.setText(label);
                tv.setPadding(6,6,6,6);
                filesContainer.addView(tv);
            }

            audioGroupsContainer.addView(header);
            audioGroupsContainer.addView(filesContainer);
        }
    }

    /**
     * Get recommendations based on sleep data
     */
    private String getRecommendations() {
        StringBuilder recommendations = new StringBuilder();

        if (sessionData.deepPercentage < 15) {
            recommendations.append("   • Tăng ngủ sâu: Hãy giảm tiếng ồn và đảm bảo phòng lạnh\n");
        }
        if (sessionData.snoreCount > 20) {
            recommendations.append("   • Ngáy quá nhiều: Hãy nâng cao đầu khi ngủ\n");
        }
        if (sessionData.totalSleepTime < 4 * 60 * 60 * 1000) {
            recommendations.append("   • Thời lượng ngủ quá ngắn: Hãy ngủ thêm để cải thiện sức khỏe\n");
        }
        if (recommendations.length() == 0) {
            recommendations.append("   • Tiếp tục duy trì thói quen ngủ tốt của bạn!\n");
        }

        return recommendations.toString();
    }

    /**
     * Format milliseconds to hours:minutes:seconds
     */
    private String formatDuration(long milliseconds) {
        long seconds = milliseconds / 1000;
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        return String.format("%02d:%02d:%02d", hours, minutes, secs);
    }

    /**
     * Generate PDF report
     */
    private void generatePDF() {
        try {
            loadingProgressBar.setVisibility(android.view.View.VISIBLE);

            // Save PDF into app-specific external files directory so no storage permission is required
            File baseDir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
            if (baseDir == null) {
                baseDir = getFilesDir();
            }
            File dir = new File(baseDir, "SleepSense");
            if (!dir.exists()) {
                dir.mkdirs();
            }

            String fileName = "SleepReport_" + System.currentTimeMillis() + ".pdf";
            File pdfFile = new File(dir, fileName);

            // Create PDF
            PdfWriter writer = new PdfWriter(new FileOutputStream(pdfFile));
            PdfDocument pdfDocument = new PdfDocument(writer);
            Document document = new Document(pdfDocument);

            // Add content
            document.add(new Paragraph("BÁO CÁO PHÂN TÍCH GIẤC NGỦ")
                .setTextAlignment(TextAlignment.CENTER)
                .setFontSize(20));

            document.add(new Paragraph("\n"));

            // Session info
            Table sessionTable = new Table(2);
            sessionTable.addCell("Bắt đầu");
            sessionTable.addCell(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                .format(new Date(sessionData.startTime)));
            sessionTable.addCell("Kết thúc");
            sessionTable.addCell(new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                .format(new Date(sessionData.endTime)));
            sessionTable.addCell("Thời lượng");
            sessionTable.addCell(formatDuration(sessionData.totalSleepTime));
            document.add(new Paragraph("THÔNG TIN PHIÊN").setFontSize(14));
            document.add(sessionTable);

            document.add(new Paragraph("\n"));

            // Sleep score
            document.add(new Paragraph("ĐIỂM NGỦ: " + String.format("%.1f/100", sessionData.sleepScore))
                .setFontSize(14));
            document.add(new Paragraph("Đánh giá: " + getSleepQualityRating(sessionData.sleepScore)));

            document.add(new Paragraph("\n"));

            // Sleep phases
            Table phaseTable = new Table(2);
            phaseTable.addCell("Ngủ sâu");
            phaseTable.addCell(String.format("%.1f%%", sessionData.deepPercentage));
            phaseTable.addCell("Ngủ nhẹ");
            phaseTable.addCell(String.format("%.1f%%", sessionData.lightPercentage));
            phaseTable.addCell("REM");
            phaseTable.addCell(String.format("%.1f%%", sessionData.remPercentage));
            document.add(new Paragraph("GIAI ĐOẠN GIẤC NGỦ").setFontSize(14));
            document.add(phaseTable);

            document.add(new Paragraph("\n"));

            // Audio events
            Table audioTable = new Table(2);
            audioTable.addCell("Tổng sự kiện");
            audioTable.addCell(String.valueOf(sessionData.totalAudioEvents));
            audioTable.addCell("Ngáy");
            audioTable.addCell(String.valueOf(sessionData.snoreCount));
            audioTable.addCell("Ho");
            audioTable.addCell(String.valueOf(sessionData.coughCount));
            audioTable.addCell("Thở");
            audioTable.addCell(String.valueOf(sessionData.breathingCount));
            document.add(new Paragraph("SỰ KIỆN ÂM THANH").setFontSize(14));
            document.add(audioTable);

            document.close();
            pdfDocument.close();

            loadingProgressBar.setVisibility(android.view.View.GONE);
            Toast.makeText(this, "PDF đã được lưu: " + pdfFile.getAbsolutePath(), Toast.LENGTH_LONG).show();

        } catch (Exception e) {
            loadingProgressBar.setVisibility(android.view.View.GONE);
            Toast.makeText(this, "Lỗi tạo PDF: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            e.printStackTrace();
        }
    }

    /**
     * Inner class to hold session data
     */
    private static class SleepSessionData {
        long startTime = 0;
        long endTime = 0;
        float sleepScore = 0;
        long deepSleepTime = 0;
        long lightSleepTime = 0;
        long remSleepTime = 0;
        long totalSleepTime = 0;
        float deepPercentage = 0;
        float lightPercentage = 0;
        float remPercentage = 0;
        int snoreCount = 0;
        int coughCount = 0;
        int breathingCount = 0;
        int totalAudioEvents = 0;
    }

    /**
     * Inner class to hold sleep phase entry details
     */
    private static class SleepPhaseEntry {
        String phaseType;
        long phaseStart;
        long phaseEnd;
        long duration;

        SleepPhaseEntry(String phaseType, long phaseStart, long phaseEnd, long duration) {
            this.phaseType = phaseType;
            this.phaseStart = phaseStart;
            this.phaseEnd = phaseEnd;
            this.duration = duration;
        }
    }

    /**
     * Simple holder for audio event DB row
     */
    private static class AudioEventRecord {
        String eventType;
        String filePath;
        long timestamp;
        float confidence;

        AudioEventRecord(String eventType, String filePath, long timestamp, float confidence) {
            this.eventType = eventType;
            this.filePath = filePath;
            this.timestamp = timestamp;
            this.confidence = confidence;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (database != null) {
            database.close();
        }
    }
}

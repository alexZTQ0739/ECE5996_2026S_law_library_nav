package com.example.qrcscanner;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.util.Log;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Persists every WiFi access point used by every prediction scan.
 * One scan gets one scan_id. Every BSSID/RSSI pair is written as its own CSV row.
 */
public class WifiScanLogManager {

    public static final String LOG_FILE_NAME = "wifi_prediction_scan_log.csv";
    private static final String LOGCAT_TAG = "WifiPredictionScan";

    public interface MessageHandler {
        void show(String message);
    }

    private final Context context;
    private final MessageHandler messageHandler;

    public WifiScanLogManager(Context context, MessageHandler messageHandler) {
        this.context = context;
        this.messageHandler = messageHandler;
    }

    public void logLivePredictionScan(
            List<ScanResult> scanResults,
            boolean freshScan,
            Models.NavPoint predicted,
            String predictionStatus
    ) {
        String scanId = UUID.randomUUID().toString();
        String timestamp = createTimestamp();
        List<ScanResult> results = copyAndSortResults(scanResults);
        int apCount = results.size();

        try {
            File file = getLogFile();
            ensureHeader(file);

            try (FileWriter writer = new FileWriter(file, true)) {
                Log.i(LOGCAT_TAG, "SCAN START id=" + scanId
                        + " time=" + timestamp
                        + " source=LIVE_SCAN"
                        + " fresh=" + freshScan
                        + " apCount=" + apCount);

                if (results.isEmpty()) {
                    writeRow(writer, scanId, timestamp, "LIVE_SCAN", freshScan,
                            0, 0, "", "", "", "",
                            predicted, predictionStatus);
                    Log.i(LOGCAT_TAG, "SCAN AP id=" + scanId + " no access points");
                } else {
                    for (int i = 0; i < results.size(); i++) {
                        ScanResult result = results.get(i);
                        String bssid = safe(result.BSSID).toLowerCase(Locale.US);
                        String rssi = String.valueOf(result.level);
                        String ssid = safe(result.SSID);
                        String frequency = String.valueOf(result.frequency);

                        writeRow(writer, scanId, timestamp, "LIVE_SCAN", freshScan,
                                apCount, i + 1, bssid, rssi, ssid, frequency,
                                predicted, predictionStatus);

                        // Also visible directly in Android Studio Logcat.
                        Log.i(LOGCAT_TAG,
                                "SCAN AP id=" + scanId
                                        + " index=" + (i + 1) + "/" + apCount
                                        + " BSSID=" + bssid
                                        + " RSSI=" + rssi + " dBm"
                                        + " SSID=" + (ssid.isEmpty() ? "<hidden>" : ssid)
                                        + " frequency=" + frequency + " MHz");
                    }
                }

                writer.flush();
                Log.i(LOGCAT_TAG, "SCAN END id=" + scanId
                        + " status=" + safe(predictionStatus)
                        + " prediction=" + formatPrediction(predicted));
            }
        } catch (Exception e) {
            Log.e(LOGCAT_TAG, "Failed to save prediction scan log", e);
            show("Save prediction scan log failed:\n" + e.getMessage());
        }
    }

    public void logCustomPredictionInput(
            Map<String, Integer> input,
            String inputFileName,
            Models.NavPoint predicted,
            String predictionStatus
    ) {
        String scanId = UUID.randomUUID().toString();
        String timestamp = createTimestamp();
        String source = "CUSTOM_CSV:" + safe(inputFileName);

        List<Map.Entry<String, Integer>> entries = new ArrayList<>();
        if (input != null) entries.addAll(input.entrySet());
        Collections.sort(entries, Comparator.comparing(e -> safe(e.getKey())));
        int apCount = entries.size();

        try {
            File file = getLogFile();
            ensureHeader(file);

            try (FileWriter writer = new FileWriter(file, true)) {
                Log.i(LOGCAT_TAG, "SCAN START id=" + scanId
                        + " time=" + timestamp
                        + " source=" + source
                        + " apCount=" + apCount);

                if (entries.isEmpty()) {
                    writeRow(writer, scanId, timestamp, source, true,
                            0, 0, "", "", "", "",
                            predicted, predictionStatus);
                } else {
                    for (int i = 0; i < entries.size(); i++) {
                        Map.Entry<String, Integer> entry = entries.get(i);
                        String bssid = safe(entry.getKey()).toLowerCase(Locale.US);
                        String rssi = entry.getValue() == null ? "" : String.valueOf(entry.getValue());

                        writeRow(writer, scanId, timestamp, source, true,
                                apCount, i + 1, bssid, rssi, "", "",
                                predicted, predictionStatus);

                        Log.i(LOGCAT_TAG,
                                "SCAN AP id=" + scanId
                                        + " index=" + (i + 1) + "/" + apCount
                                        + " BSSID=" + bssid
                                        + " RSSI=" + rssi + " dBm");
                    }
                }

                writer.flush();
                Log.i(LOGCAT_TAG, "SCAN END id=" + scanId
                        + " status=" + safe(predictionStatus)
                        + " prediction=" + formatPrediction(predicted));
            }
        } catch (Exception e) {
            Log.e(LOGCAT_TAG, "Failed to save custom prediction scan log", e);
            show("Save custom prediction log failed:\n" + e.getMessage());
        }
    }

    public void showScanHistory() {
        File file = getLogFile();
        if (!file.exists() || file.length() == 0) {
            show("No WiFi prediction scan log has been recorded yet.");
            return;
        }
        show("The log contains every scanned BSSID and RSSI as one AP per CSV row.\n\nFile: "
                + file.getAbsolutePath()
                + "\n\nUse Export Prediction Log to open the full data.");
    }

    public void exportLogCsv() {
        try {
            File file = getLogFile();
            if (!file.exists() || file.length() == 0) {
                show("No WiFi prediction scan log to export.");
                return;
            }

            Uri uri = FileProvider.getUriForFile(
                    context,
                    context.getPackageName() + ".fileprovider",
                    file
            );

            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_SUBJECT, "WiFi Prediction BSSID RSSI Log");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            context.startActivity(Intent.createChooser(
                    intent,
                    "Export WiFi BSSID/RSSI Scan Log"
            ));
        } catch (Exception e) {
            show("Export prediction log failed:\n" + e.getMessage());
        }
    }

    public void clearLog() {
        try {
            File file = getLogFile();
            if (file.exists() && !file.delete()) {
                show("Could not clear WiFi prediction scan log.");
                return;
            }
            show("WiFi prediction BSSID/RSSI log cleared.");
        } catch (Exception e) {
            show("Clear prediction log failed:\n" + e.getMessage());
        }
    }

    public File getLogFile() {
        return new File(context.getExternalFilesDir(null), LOG_FILE_NAME);
    }

    private List<ScanResult> copyAndSortResults(List<ScanResult> scanResults) {
        List<ScanResult> results = new ArrayList<>();
        if (scanResults != null) {
            for (ScanResult result : scanResults) {
                if (result != null) results.add(result);
            }
        }

        // Strongest signal first. All scan results are retained.
        Collections.sort(results, (a, b) -> Integer.compare(b.level, a.level));
        return results;
    }

    private void ensureHeader(File file) throws Exception {
        if (file.exists() && file.length() > 0) return;

        try (FileWriter writer = new FileWriter(file, false)) {
            writer.append(
                    "scan_id,timestamp,source,fresh_scan,ap_count,ap_index," +
                    "bssid,rssi,ssid,frequency," +
                    "predicted_floor,predicted_row,predicted_col,prediction_status\n"
            );
            writer.flush();
        }
    }

    private void writeRow(
            FileWriter writer,
            String scanId,
            String timestamp,
            String source,
            boolean freshScan,
            int apCount,
            int apIndex,
            String bssid,
            String rssi,
            String ssid,
            String frequency,
            Models.NavPoint predicted,
            String predictionStatus
    ) throws Exception {
        writer.append(csv(scanId)).append(",")
                .append(csv(timestamp)).append(",")
                .append(csv(source)).append(",")
                .append(String.valueOf(freshScan)).append(",")
                .append(String.valueOf(apCount)).append(",")
                .append(String.valueOf(apIndex)).append(",")
                .append(csv(bssid)).append(",")
                .append(csv(rssi)).append(",")
                .append(csv(ssid)).append(",")
                .append(csv(frequency)).append(",")
                .append(predicted == null ? "" : String.valueOf(predicted.floor)).append(",")
                .append(predicted == null ? "" : String.valueOf(predicted.row)).append(",")
                .append(predicted == null ? "" : String.valueOf(predicted.col)).append(",")
                .append(csv(predictionStatus))
                .append("\n");
    }

    private String csv(String value) {
        return "\"" + safe(value).replace("\"", "\"\"") + "\"";
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private String createTimestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US)
                .format(new Date());
    }

    private String formatPrediction(Models.NavPoint predicted) {
        if (predicted == null) return "none";
        return predicted.floor + ":" + predicted.row + "," + predicted.col;
    }

    private void show(String message) {
        if (messageHandler != null) messageHandler.show(message);
    }
}

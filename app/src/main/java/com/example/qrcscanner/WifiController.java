package com.example.qrcscanner;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class WifiController {

    public static final int REQ_WIFI_PERMISSIONS = 1001;

    private static final int MAX_FRESH_SCAN_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MS = 1500L;
    private static final long SCAN_TIMEOUT_MS = 12000L;
    private static final long MAX_TIMESTAMP_SPREAD_US = 3_000_000L;

    private final Activity activity;
    private final TextView tvWifiResults;
    private final AppState state;
    private final WifiHelper wifiHelper;
    private final MapController mapController;
    private final WifiScanLogManager scanLogManager;
    private final WifiManager wifiManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private BroadcastReceiver wifiScanReceiver;

    private boolean scanInProgress = false;
    private int scanAttempt = 0;

    // ScanResult.timestamp uses microseconds since boot.
    private long currentRequestStartMicros = 0L;
    private long lastAcceptedNewestTimestampMicros = 0L;

    private final Runnable scanTimeoutRunnable;

    public WifiController(
            Activity activity,
            TextView tvWifiResults,
            AppState state,
            WifiHelper wifiHelper,
            MapController mapController,
            WifiScanLogManager scanLogManager
    ) {
        this.activity = activity;
        this.tvWifiResults = tvWifiResults;
        this.state = state;
        this.wifiHelper = wifiHelper;
        this.mapController = mapController;
        this.scanLogManager = scanLogManager;
        this.wifiManager = (WifiManager) activity
                .getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);

        this.scanTimeoutRunnable = () -> {
            if (!scanInProgress) return;

            scanInProgress = false;

            if (scanAttempt < MAX_FRESH_SCAN_ATTEMPTS) {
                tvWifiResults.setText(
                        "WiFi scan timed out. Retrying " +
                        (scanAttempt + 1) + "/" +
                        MAX_FRESH_SCAN_ATTEMPTS + "..."
                );
                mainHandler.postDelayed(
                        this::startNextScanAttempt,
                        RETRY_DELAY_MS
                );
            } else {
                failPendingScan(
                        "Could not obtain a fresh WiFi scan after " +
                        MAX_FRESH_SCAN_ATTEMPTS + " attempts."
                );
            }
        };
    }

    public void collectFingerprint() {
        state.locateMode = false;
        showFingerprintInputDialog();
    }

    public void locateUser() {
        state.locateMode = true;
        if (checkAndRequestWifiPermissions()) {
            startWifiScan();
        }
    }

    public void showFingerprintInputDialog() {
        final EditText input = new EditText(activity);
        input.setHint("floor,row,col   e.g. 3,11,13");

        new AlertDialog.Builder(activity)
                .setTitle("Input location")
                .setMessage("Enter current location as floor,row,col")
                .setView(input)
                .setPositiveButton(
                        "Confirm",
                        (dialog, which) ->
                                handleFingerprintInput(input.getText().toString())
                )
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void handleFingerprintInput(String text) {
        String[] parts = text.trim().split(",");

        if (parts.length < 3) {
            DialogHelper.showResult(
                    activity,
                    "Invalid input. Use format: floor,row,col"
            );
            return;
        }

        try {
            int floor = Integer.parseInt(parts[0].trim());
            int row = Integer.parseInt(parts[1].trim());
            int col = Integer.parseInt(parts[2].trim());

            Models.FloorMap fm = state.floorMaps.get(floor);
            if (fm == null) {
                DialogHelper.showResult(activity, "Invalid floor.");
                return;
            }

            if (row < 0 || row >= fm.gridSize ||
                    col < 0 || col >= fm.gridSize) {
                DialogHelper.showResult(activity, "Row/col out of range.");
                return;
            }

            if (state.isCellUnavailable(floor, row, col)) {
                DialogHelper.showResult(
                        activity,
                        "This point is blocked or inside a closed area."
                );
                return;
            }

            state.pendingFloor = floor;
            state.pendingRow = row;
            state.pendingCol = col;

            if (checkAndRequestWifiPermissions()) {
                startWifiScan();
            }

        } catch (Exception e) {
            DialogHelper.showResult(
                    activity,
                    "Invalid input. Use format: floor,row,col"
            );
        }
    }

    public boolean checkAndRequestWifiPermissions() {
        List<String> needed = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    activity,
                    Manifest.permission.NEARBY_WIFI_DEVICES
            ) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            }
        }

        if (Build.VERSION.SDK_INT <= 32) {
            if (ContextCompat.checkSelfPermission(
                    activity,
                    Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }

        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(
                    activity,
                    needed.toArray(new String[0]),
                    REQ_WIFI_PERMISSIONS
            );
            return false;
        }

        return true;
    }

    /**
     * Starts a fresh-scan request.
     *
     * The result is accepted only when:
     * 1. Android reports EXTRA_RESULTS_UPDATED = true; and
     * 2. at least one ScanResult timestamp is newer than this request; and
     * 3. the newest timestamp is newer than the last accepted scan.
     *
     * Cached results are retried up to MAX_FRESH_SCAN_ATTEMPTS times.
     */
    public void startWifiScan() {
        if (wifiManager == null) {
            DialogHelper.showResult(activity, "WifiManager is not available.");
            clearPendingOperation();
            return;
        }

        if (!wifiManager.isWifiEnabled()) {
            tvWifiResults.setText("WiFi is OFF. Please turn on WiFi first.");
            clearPendingOperation();
            return;
        }

        if (scanInProgress) {
            tvWifiResults.setText(
                    "A WiFi scan is already in progress. Please wait for it to finish."
            );
            return;
        }

        ensureWifiReceiverRegistered();

        scanAttempt = 0;
        startNextScanAttempt();
    }

    private void ensureWifiReceiverRegistered() {
        if (wifiScanReceiver != null) return;

        wifiScanReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(
                        intent.getAction()
                )) {
                    return;
                }

                if (!scanInProgress) {
                    return;
                }

                boolean systemSaysUpdated = intent.getBooleanExtra(
                        WifiManager.EXTRA_RESULTS_UPDATED,
                        false
                );

                handleScanBroadcast(systemSaysUpdated);
            }
        };

        IntentFilter filter =
                new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.registerReceiver(
                    wifiScanReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
            );
        } else {
            activity.registerReceiver(wifiScanReceiver, filter);
        }
    }

    private void startNextScanAttempt() {
        if (wifiManager == null) return;

        scanAttempt++;
        scanInProgress = true;

        // elapsedRealtimeNanos and ScanResult.timestamp use the same
        // time base: time since device boot.
        currentRequestStartMicros =
                SystemClock.elapsedRealtimeNanos() / 1000L;

        mainHandler.removeCallbacks(scanTimeoutRunnable);

        boolean started;
        try {
            started = wifiManager.startScan();
        } catch (SecurityException e) {
            scanInProgress = false;
            failPendingScan("Permission error: " + e.getMessage());
            return;
        }

        if (!started) {
            scanInProgress = false;

            if (scanAttempt < MAX_FRESH_SCAN_ATTEMPTS) {
                tvWifiResults.setText(
                        "Android rejected WiFi scan attempt " +
                        scanAttempt + "/" + MAX_FRESH_SCAN_ATTEMPTS +
                        ". Retrying..."
                );
                mainHandler.postDelayed(
                        this::startNextScanAttempt,
                        RETRY_DELAY_MS
                );
            } else {
                failPendingScan(
                        "Android rejected all WiFi scan attempts. " +
                        "WiFi scan throttling may be active."
                );
            }
            return;
        }

        tvWifiResults.setText(
                "Scanning nearby WiFi...\nAttempt " +
                scanAttempt + "/" + MAX_FRESH_SCAN_ATTEMPTS
        );

        mainHandler.postDelayed(scanTimeoutRunnable, SCAN_TIMEOUT_MS);
    }

    private void handleScanBroadcast(boolean systemSaysUpdated) {
        mainHandler.removeCallbacks(scanTimeoutRunnable);

        List<ScanResult> results;
        try {
            results = wifiManager.getScanResults();
        } catch (SecurityException e) {
            scanInProgress = false;
            failPendingScan("Permission error: " + e.getMessage());
            return;
        }

        long newestTimestampMicros = getNewestTimestampMicros(results);
        long oldestTimestampMicros = getOldestTimestampMicros(results);

        boolean allAfterRequest =
                oldestTimestampMicros >= currentRequestStartMicros;

        long timestampSpreadMicros =
                newestTimestampMicros - oldestTimestampMicros;

        boolean timestampsWithinRange =
                timestampSpreadMicros >= 0L &&
                timestampSpreadMicros <= MAX_TIMESTAMP_SPREAD_US;

        boolean newerThanLastAccepted =
                newestTimestampMicros > lastAcceptedNewestTimestampMicros;

        boolean fresh =
                systemSaysUpdated &&
                results != null &&
                !results.isEmpty() &&
                allAfterRequest &&
                timestampsWithinRange &&
                newerThanLastAccepted;

        if (!fresh) {
            scanInProgress = false;

            if (scanAttempt < MAX_FRESH_SCAN_ATTEMPTS) {
                String reason = buildNotFreshReason(
                        systemSaysUpdated,
                        results,
                        oldestTimestampMicros,
                        newestTimestampMicros,
                        allAfterRequest,
                        timestampsWithinRange,
                        newerThanLastAccepted
                );

                tvWifiResults.setText(
                        "WiFi result was not fresh.\n" +
                        reason + "\nRetrying " +
                        (scanAttempt + 1) + "/" +
                        MAX_FRESH_SCAN_ATTEMPTS + "..."
                );

                mainHandler.postDelayed(
                        this::startNextScanAttempt,
                        RETRY_DELAY_MS
                );
            } else {
                failPendingScan(
                        "WiFi scan failed after " +
                        MAX_FRESH_SCAN_ATTEMPTS +
                        " attempts. AP timestamps were not all within the latest " +
                        (MAX_TIMESTAMP_SPREAD_US / 1_000_000L) +
                        "-second range. Cached data was not used."
                );
            }
            return;
        }

        scanInProgress = false;
        lastAcceptedNewestTimestampMicros = newestTimestampMicros;

        displayWifiResults(
                results,
                true,
                scanAttempt,
                oldestTimestampMicros,
                newestTimestampMicros,
                timestampSpreadMicros
        );
    }

    private long getNewestTimestampMicros(List<ScanResult> results) {
        long newest = 0L;

        if (results == null) return newest;

        for (ScanResult result : results) {
            if (result != null && result.timestamp > newest) {
                newest = result.timestamp;
            }
        }

        return newest;
    }

    private long getOldestTimestampMicros(List<ScanResult> results) {
        long oldest = Long.MAX_VALUE;

        if (results == null || results.isEmpty()) {
            return 0L;
        }

        for (ScanResult result : results) {
            if (result != null && result.timestamp < oldest) {
                oldest = result.timestamp;
            }
        }

        return oldest == Long.MAX_VALUE ? 0L : oldest;
    }

    private String buildNotFreshReason(
            boolean systemSaysUpdated,
            List<ScanResult> results,
            long oldestTimestampMicros,
            long newestTimestampMicros,
            boolean allAfterRequest,
            boolean timestampsWithinRange,
            boolean newerThanLastAccepted
    ) {
        if (!systemSaysUpdated) {
            return "EXTRA_RESULTS_UPDATED=false; Android returned cached results.";
        }

        if (results == null || results.isEmpty()) {
            return "No access points were returned.";
        }

        if (!allAfterRequest) {
            return "At least one AP timestamp is older than this scan request. " +
                    "Oldest=" + oldestTimestampMicros +
                    ", request=" + currentRequestStartMicros + ".";
        }

        if (!timestampsWithinRange) {
            long spreadUs = newestTimestampMicros - oldestTimestampMicros;
            return "AP timestamps span " + (spreadUs / 1000L) +
                    " ms, exceeding the allowed " +
                    (MAX_TIMESTAMP_SPREAD_US / 1000L) + " ms.";
        }

        if (!newerThanLastAccepted) {
            return "Newest AP timestamp matches an already-used scan.";
        }

        return "The scan did not pass freshness validation.";
    }

    private void displayWifiResults(
            List<ScanResult> results,
            boolean freshScan,
            int attempt,
            long oldestTimestampMicros,
            long newestTimestampMicros,
            long timestampSpreadMicros
    ) {
        if (results == null || results.isEmpty()) {
            failPendingScan("No nearby WiFi found.");
            return;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Fresh Scan: YES\n");
        sb.append("Attempt: ")
                .append(attempt)
                .append("/")
                .append(MAX_FRESH_SCAN_ATTEMPTS)
                .append("\n");
        sb.append("Oldest result timestamp: ")
                .append(oldestTimestampMicros)
                .append(" us since boot\n");
        sb.append("Newest result timestamp: ")
                .append(newestTimestampMicros)
                .append(" us since boot\n");
        sb.append("Timestamp spread: ")
                .append(timestampSpreadMicros / 1000L)
                .append(" ms\n");
        sb.append("Allowed spread: ")
                .append(MAX_TIMESTAMP_SPREAD_US / 1000L)
                .append(" ms\n");
        sb.append("AP count: ")
                .append(results.size())
                .append("\n\n");

        for (ScanResult r : results) {
            if (r == null) continue;

            sb.append("SSID: ")
                    .append(
                            r.SSID == null || r.SSID.isEmpty()
                                    ? "<hidden>"
                                    : r.SSID
                    )
                    .append("\n");
            sb.append("BSSID: ")
                    .append(r.BSSID)
                    .append("\n");
            sb.append("RSSI: ")
                    .append(r.level)
                    .append(" dBm\n");
            sb.append("Freq: ")
                    .append(r.frequency)
                    .append(" MHz\n");
            sb.append("Scan timestamp: ")
                    .append(r.timestamp)
                    .append(" us\n");
            sb.append("----------------------\n");
        }

        if (state.locateMode) {
            handleLocateMode(results, freshScan, sb);
        } else if (
                state.pendingFloor != null &&
                state.pendingRow != null &&
                state.pendingCol != null
        ) {
            handleCollectMode(results, sb);
        }

        tvWifiResults.setText(sb.toString());
    }

    private void handleLocateMode(
            List<ScanResult> results,
            boolean freshScan,
            StringBuilder sb
    ) {
        Models.NavPoint predicted =
                wifiHelper.predictUserLocationFromWifi(results);

        String predictionStatus;

        if (predicted != null) {
            predictionStatus = "SUCCESS";

            sb.append("\nPredicted user location: ")
                    .append("floor ")
                    .append(predicted.floor)
                    .append(", row ")
                    .append(predicted.row)
                    .append(", col ")
                    .append(predicted.col)
                    .append("\n");

            mapController.updatePredictedUserLocation(predicted);
        } else {
            predictionStatus = "FAILED";
            sb.append("\nPrediction failed.\n");
        }

        scanLogManager.logLivePredictionScan(
                results,
                freshScan,
                predicted,
                predictionStatus
        );

        sb.append("Prediction scan logged.\n");
        state.locateMode = false;
    }

    private void handleCollectMode(
            List<ScanResult> results,
            StringBuilder sb
    ) {
        wifiHelper.saveFingerprintToCsv(
                results,
                state.pendingFloor,
                state.pendingRow,
                state.pendingCol
        );

        sb.append("\nSaved fresh fingerprint for: ")
                .append(state.pendingFloor)
                .append(",")
                .append(state.pendingRow)
                .append(",")
                .append(state.pendingCol)
                .append("\n");

        state.pendingFloor = null;
        state.pendingRow = null;
        state.pendingCol = null;
    }

    private void failPendingScan(String message) {
        scanInProgress = false;
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        tvWifiResults.setText(message);

        // Do not perform prediction and do not save a fingerprint using stale data.
        clearPendingOperation();
    }

    private void clearPendingOperation() {
        state.locateMode = false;
        state.pendingFloor = null;
        state.pendingRow = null;
        state.pendingCol = null;
    }

    public void onRequestPermissionsResult(
            int requestCode,
            int[] grantResults
    ) {
        if (requestCode != REQ_WIFI_PERMISSIONS) return;

        boolean allGranted = true;

        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (allGranted) {
            startWifiScan();
        } else {
            clearPendingOperation();
            DialogHelper.showResult(
                    activity,
                    "WiFi scan permission denied."
            );
        }
    }

    public void destroy() {
        mainHandler.removeCallbacksAndMessages(null);
        scanInProgress = false;

        if (wifiScanReceiver != null) {
            try {
                activity.unregisterReceiver(wifiScanReceiver);
            } catch (Exception ignored) {
            }
            wifiScanReceiver = null;
        }
    }

    public void predictFromCustomCsv(String fileName) {
        Map<String, Integer> input =
                wifiHelper.loadBssidRssiInputFromAssets(fileName);

        if (input == null || input.isEmpty()) {
            tvWifiResults.setText(
                    "Custom CSV is empty or failed to load."
            );
            return;
        }

        Models.NavPoint predicted =
                wifiHelper.predictUserLocationFromBssidRssiMap(input);

        StringBuilder sb = new StringBuilder();
        sb.append("Custom WiFi CSV input loaded.\n\n");
        sb.append("Input AP count: ")
                .append(input.size())
                .append("\n\n");

        String predictionStatus;

        if (predicted != null) {
            predictionStatus = "SUCCESS";

            sb.append("Predicted user location: ")
                    .append("floor ")
                    .append(predicted.floor)
                    .append(", row ")
                    .append(predicted.row)
                    .append(", col ")
                    .append(predicted.col)
                    .append("\n");

            mapController.updatePredictedUserLocation(predicted);
        } else {
            predictionStatus = "FAILED";
            sb.append("Prediction failed.\n");
        }

        scanLogManager.logCustomPredictionInput(
                input,
                fileName,
                predicted,
                predictionStatus
        );

        sb.append("Prediction input logged.\n");
        tvWifiResults.setText(sb.toString());
    }
}

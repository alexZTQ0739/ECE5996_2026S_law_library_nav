package com.example.qrcscanner;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.ScanResult;

import androidx.core.content.FileProvider;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public class WifiHelper {

    public interface MessageHandler {
        void show(String message);
    }

    private final Context context;
    private final List<Models.WifiFingerprintPoint> wifiReferencePoints;
    private final MessageHandler messageHandler;

    public WifiHelper(
            Context context,
            List<Models.WifiFingerprintPoint> wifiReferencePoints,
            MessageHandler messageHandler
    ) {
        this.context = context;
        this.wifiReferencePoints = wifiReferencePoints;
        this.messageHandler = messageHandler;
    }

    public Map<String, Integer> buildCurrentScanMap(List<ScanResult> results) {
        Map<String, Integer> currentScan = new HashMap<>();

        if (results == null) return currentScan;

        for (ScanResult result : results) {
            if (result == null || result.BSSID == null) continue;

            String bssid = result.BSSID.trim().toLowerCase();
            if (bssid.isEmpty()) continue;

            int rssi = result.level;
            Integer previous = currentScan.get(bssid);

            if (previous == null || rssi > previous) {
                currentScan.put(bssid, rssi);
            }
        }

        return currentScan;
    }

    public double computeFingerprintDistance(
            Map<String, Integer> current,
            Map<String, Integer> reference
    ) {
        final int MISSING_RSSI = -100;

        HashSet<String> allBssids = new HashSet<>();
        allBssids.addAll(current.keySet());
        allBssids.addAll(reference.keySet());

        if (allBssids.isEmpty()) return Double.MAX_VALUE;

        double distance = 0.0;

        for (String bssid : allBssids) {
            int currentRssi = current.containsKey(bssid)
                    ? current.get(bssid)
                    : MISSING_RSSI;
            int referenceRssi = reference.containsKey(bssid)
                    ? reference.get(bssid)
                    : MISSING_RSSI;

            distance += Math.abs(currentRssi - referenceRssi);
        }

        return distance;
    }

    public Models.NavPoint predictUserLocationFromWifi(List<ScanResult> results) {
        return predictUserLocationFromBssidRssiMap(buildCurrentScanMap(results));
    }

    /**
     * Saves or replaces one fingerprint point in both memory and the persistent CSV database.
     *
     * Unlike the previous append-only implementation, this rewrites the complete database
     * after replacing the point. This prevents duplicate rows and guarantees that the in-memory
     * database and the on-disk database remain identical after an app/process restart.
     */
    public void saveFingerprintToCsv(List<ScanResult> results, int floor, int row, int col) {
        if (results == null || results.isEmpty()) {
            show("No WiFi scan results to save.");
            return;
        }

        Models.WifiFingerprintPoint newPoint = buildFingerprintPoint(results, floor, row, col);

        if (newPoint.bssidToRssi.isEmpty()) {
            show("No valid WiFi access points were found to save.");
            return;
        }

        boolean replaced = addOrReplaceWifiReferencePointInMemory(newPoint);

        try {
            writeEntireWifiDatabase();

            show((replaced ? "WiFi fingerprint updated and saved permanently:\n"
                    : "WiFi fingerprint added and saved permanently:\n")
                    + "Floor " + floor
                    + ", Row " + row
                    + ", Col " + col
                    + "\nAPs: " + newPoint.bssidToRssi.size());

        } catch (Exception e) {
            // Reloading on the next launch would otherwise disagree with memory. Remove the
            // modified point from memory only when writing fails is more complicated, so clearly
            // report the failure and leave the current session usable.
            show("Save fingerprint failed:\n" + e.getMessage());
        }
    }

    private Models.WifiFingerprintPoint buildFingerprintPoint(
            List<ScanResult> results,
            int floor,
            int row,
            int col
    ) {
        Models.WifiFingerprintPoint point =
                new Models.WifiFingerprintPoint(floor, row, col);

        for (ScanResult result : results) {
            if (result == null || result.BSSID == null) continue;

            String bssid = result.BSSID.trim().toLowerCase();
            if (bssid.isEmpty()) continue;

            Integer oldRssi = point.bssidToRssi.get(bssid);
            if (oldRssi == null || result.level > oldRssi) {
                point.bssidToRssi.put(bssid, result.level);
            }
        }

        return point;
    }

    private boolean addOrReplaceWifiReferencePointInMemory(
            Models.WifiFingerprintPoint newPoint
    ) {
        for (int i = 0; i < wifiReferencePoints.size(); i++) {
            Models.WifiFingerprintPoint oldPoint = wifiReferencePoints.get(i);

            if (oldPoint.floor == newPoint.floor
                    && oldPoint.row == newPoint.row
                    && oldPoint.col == newPoint.col) {
                wifiReferencePoints.set(i, newPoint);
                return true;
            }
        }

        wifiReferencePoints.add(newPoint);
        return false;
    }

    /**
     * Kept public for compatibility with existing code.
     * This method now also persists the updated database.
     */
    public void addOrReplaceWifiReferencePoint(Models.WifiFingerprintPoint newPoint) {
        if (newPoint == null) {
            show("Cannot save an empty WiFi fingerprint point.");
            return;
        }

        boolean replaced = addOrReplaceWifiReferencePointInMemory(newPoint);

        try {
            writeEntireWifiDatabase();
            show((replaced ? "WiFi fingerprint updated and saved permanently:\n"
                    : "WiFi fingerprint added and saved permanently:\n")
                    + "Floor " + newPoint.floor
                    + ", Row " + newPoint.row
                    + ", Col " + newPoint.col);
        } catch (Exception e) {
            show("Save fingerprint failed:\n" + e.getMessage());
        }
    }

    private void writeEntireWifiDatabase() throws Exception {
        File databaseFile = new File(
                context.getExternalFilesDir(null),
                DataLoader.WIFI_DATABASE_FILE
        );

        File parent = databaseFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("Could not create WiFi database directory.");
        }

        File temporaryFile = new File(
                databaseFile.getParentFile(),
                DataLoader.WIFI_DATABASE_FILE + ".tmp"
        );

        try (FileWriter writer = new FileWriter(temporaryFile, false)) {
            writer.append("floor,row,col,bssid,rssi\n");

            for (Models.WifiFingerprintPoint point : wifiReferencePoints) {
                if (point == null || point.bssidToRssi == null) continue;

                for (Map.Entry<String, Integer> entry : point.bssidToRssi.entrySet()) {
                    String bssid = entry.getKey();
                    Integer rssi = entry.getValue();

                    if (bssid == null || bssid.trim().isEmpty() || rssi == null) continue;

                    writer.append(String.valueOf(point.floor)).append(",")
                            .append(String.valueOf(point.row)).append(",")
                            .append(String.valueOf(point.col)).append(",")
                            .append(bssid.trim().toLowerCase()).append(",")
                            .append(String.valueOf(rssi)).append("\n");
                }
            }

            writer.flush();
        }

        if (databaseFile.exists() && !databaseFile.delete()) {
            temporaryFile.delete();
            throw new IllegalStateException("Could not replace the existing WiFi database.");
        }

        if (!temporaryFile.renameTo(databaseFile)) {
            temporaryFile.delete();
            throw new IllegalStateException("Could not finalize the WiFi database file.");
        }
    }

    public String buildFingerprintDataText() {
        StringBuilder output = new StringBuilder();
        output.append("floor,row,col,bssid,rssi\n");

        for (Models.WifiFingerprintPoint point : wifiReferencePoints) {
            for (Map.Entry<String, Integer> entry : point.bssidToRssi.entrySet()) {
                output.append(point.floor).append(",")
                        .append(point.row).append(",")
                        .append(point.col).append(",")
                        .append(entry.getKey()).append(",")
                        .append(entry.getValue()).append("\n");
            }
        }

        return output.toString();
    }

    public void shareFingerprintDataText() {
        if (wifiReferencePoints == null || wifiReferencePoints.isEmpty()) {
            show("No WiFi fingerprint data to share.");
            return;
        }

        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "WiFi Reference Database");
        intent.putExtra(Intent.EXTRA_TEXT, buildFingerprintDataText());

        context.startActivity(
                Intent.createChooser(intent, "Share WiFi Reference Database")
        );
    }

    public void exportCsvFile() {
        try {
            File file = new File(
                    context.getExternalFilesDir(null),
                    DataLoader.WIFI_DATABASE_FILE
            );

            if (!file.exists()) {
                show("WiFi reference database file not found yet.");
                return;
            }

            Uri uri = FileProvider.getUriForFile(
                    context,
                    context.getPackageName() + ".fileprovider",
                    file
            );

            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            context.startActivity(
                    Intent.createChooser(intent, "Export WiFi Reference Database CSV")
            );

        } catch (Exception e) {
            show("Export failed:\n" + e.getMessage());
        }
    }

    public Map<String, Integer> loadBssidRssiInputFromAssets(String fileName) {
        Map<String, Integer> input = new HashMap<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(context.getAssets().open(fileName)))) {

            String line;
            boolean firstLine = true;

            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (firstLine) {
                    firstLine = false;
                    if (line.toLowerCase().contains("bssid")) {
                        continue;
                    }
                }

                String[] parts = line.split(",");
                if (parts.length < 2) continue;

                String bssid = parts[0].trim().toLowerCase();
                if (bssid.isEmpty()) continue;

                int rssi = Integer.parseInt(parts[1].trim());
                input.put(bssid, rssi);
            }

        } catch (Exception e) {
            show("Failed to load WiFi test input CSV:\n" + e.getMessage());
        }

        return input;
    }

    public Models.NavPoint predictUserLocationFromBssidRssiMap(
            Map<String, Integer> currentScan
    ) {
        if (wifiReferencePoints.isEmpty()) {
            show("WiFi reference database is empty.");
            return null;
        }

        if (currentScan == null || currentScan.isEmpty()) {
            show("No valid WiFi input data.");
            return null;
        }

        Models.WifiFingerprintPoint bestPoint = null;
        double bestDistance = Double.MAX_VALUE;

        for (Models.WifiFingerprintPoint reference : wifiReferencePoints) {
            double distance = computeFingerprintDistance(
                    currentScan,
                    reference.bssidToRssi
            );

            if (distance < bestDistance) {
                bestDistance = distance;
                bestPoint = reference;
            }
        }

        if (bestPoint == null) return null;

        return new Models.NavPoint(bestPoint.floor, bestPoint.row, bestPoint.col);
    }

    private void show(String message) {
        if (messageHandler != null) {
            messageHandler.show(message);
        }
    }
}

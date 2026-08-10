package com.example.qrcscanner;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DataLoader {

    public static final String WIFI_DATABASE_FILE = "wifi_reference_database.csv";
    private static final String TAG = "WifiFingerprint";

    public interface MessageHandler {
        void show(String message);
    }

    private final Context context;
    private final MessageHandler messageHandler;

    public DataLoader(Context context, MessageHandler messageHandler) {
        this.context = context;
        this.messageHandler = messageHandler;
    }

    public Models.FloorMap loadFloorMap(String filename) {
        try (InputStream is = context.getAssets().open(filename);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            ArrayList<int[]> rows = new ArrayList<>();
            String line;

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                String[] parts = line.split("[,\\s]+");
                int[] row = new int[parts.length];

                for (int i = 0; i < parts.length; i++) {
                    row[i] = Integer.parseInt(parts[i].trim());
                }
                rows.add(row);
            }

            if (rows.isEmpty()) return null;

            int R = rows.size();
            int C = rows.get(0).length;
            int size = Math.max(R, C);

            boolean[][] blocked = new boolean[size][size];

            for (int r = 0; r < R; r++) {
                int[] row = rows.get(r);
                int cMax = Math.min(C, row.length);
                for (int c = 0; c < cMax; c++) {
                    blocked[r][c] = (row[c] == 1);
                }
            }

            return new Models.FloorMap(size, blocked);

        } catch (Exception e) {
            show("Load map failed: " + filename + "\n" + e.getMessage());
            return null;
        }
    }

    public void loadSpecialPointsFromCsv(String assetPath, Map<String, Models.NavPoint> specialPoints) {
        specialPoints.clear();

        try (InputStream is = context.getAssets().open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            String line;
            boolean firstLine = true;

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (firstLine) {
                    firstLine = false;
                    continue;
                }

                String[] p = line.split(",");
                if (p.length < 4) continue;

                String id = p[0].trim().toUpperCase();
                int floor = Integer.parseInt(p[1].trim());
                int row = Integer.parseInt(p[2].trim());
                int col = Integer.parseInt(p[3].trim());

                specialPoints.put(id, new Models.NavPoint(floor, row, col));
            }

        } catch (Exception e) {
            show("Load special points failed: " + assetPath + "\n" + e.getMessage());
        }
    }

    public void loadPortalsFromCsv(String assetPath, List<Models.PortalPoint> portalPoints) {
        portalPoints.clear();

        try (InputStream is = context.getAssets().open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            String line;
            boolean firstLine = true;

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (firstLine) {
                    firstLine = false;
                    continue;
                }

                String[] p = line.split(",");
                if (p.length < 4) continue;

                String portalId = p[0].trim().toUpperCase();
                int floor = Integer.parseInt(p[1].trim());
                int row = Integer.parseInt(p[2].trim());
                int col = Integer.parseInt(p[3].trim());

                portalPoints.add(new Models.PortalPoint(portalId, floor, row, col));
            }

        } catch (Exception e) {
            show("Load portals failed: " + assetPath + "\n" + e.getMessage());
        }
    }

    public void loadIntervalTargetMappingsFromCsv(
            String assetPath,
            List<Models.IdIntervalTargetMapping> intervalTargetMappings
    ) {
        intervalTargetMappings.clear();

        try (InputStream is = context.getAssets().open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            String line;
            boolean firstLine = true;

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (firstLine) {
                    firstLine = false;
                    continue;
                }

                String[] p = line.split(",");
                if (p.length < 3) continue;

                String startId = p[0].trim().replace("\"", "").toUpperCase();
                String endId = p[1].trim().replace("\"", "").toUpperCase();
                String target = p[2].trim().replace("\"", "").toUpperCase();

                Models.IdIntervalTargetMapping rule =
                        new Models.IdIntervalTargetMapping(startId, endId, target);

                if (rule.startKey >= 0 && rule.endKey >= 0) {
                    intervalTargetMappings.add(rule);
                }
            }

        } catch (Exception e) {
            show("Load interval mappings failed: " + assetPath + "\n" + e.getMessage());
        }
    }

    public int loadShutdownAreasFromCsv(
            String assetPath,
            Map<String, List<Models.AreaDefinition>> output
    ) {
        output.clear();
        int loaded = 0;

        try (InputStream is = context.getAssets().open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            String line;
            boolean firstDataLine = true;

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;

                List<String> fields = parseCsvLine(line);
                if (fields.size() < 3) continue;

                if (firstDataLine) {
                    firstDataLine = false;
                    String first = clean(fields.get(0)).toLowerCase();
                    if (first.contains("area") && first.contains("id")) {
                        continue;
                    }
                }

                String areaId = clean(fields.get(0)).toUpperCase();
                Models.NavPoint corner1 = parseAreaCorner(clean(fields.get(1)));
                Models.NavPoint corner2 = parseAreaCorner(clean(fields.get(2)));

                if (areaId.isEmpty() || corner1 == null || corner2 == null) {
                    continue;
                }

                if (corner1.floor != corner2.floor) {
                    continue;
                }

                Models.FloorMap floorMap = null;
                // Coordinates are range-validated later by AppState against loaded maps.
                Models.AreaDefinition area =
                        new Models.AreaDefinition(areaId, corner1, corner2);
                output.computeIfAbsent(areaId, key -> new ArrayList<>()).add(area);
                loaded++;
            }

        } catch (Exception e) {
            show("Load shutdown areas failed: " + assetPath + "\n" + e.getMessage());
        }

        return loaded;
    }

    private Models.NavPoint parseAreaCorner(String text) {
        if (text == null) return null;
        String s = text.trim();
        if (!s.contains(":")) return null;

        String[] floorAndCoord = s.split(":", 2);
        if (floorAndCoord.length != 2) return null;

        String normalized = floorAndCoord[1]
                .replace(";", ",")
                .replace("|", ",")
                .replaceAll("\\s+", ",");
        String[] rc = normalized.split(",");
        if (rc.length < 2) return null;

        try {
            int floor = Integer.parseInt(floorAndCoord[0].trim());
            int row = Integer.parseInt(rc[0].trim());
            int col = Integer.parseInt(rc[1].trim());
            if (floor < 0 || row < 0 || col < 0) return null;
            return new Models.NavPoint(floor, row, col);
        } catch (Exception e) {
            return null;
        }
    }

    /** Supports quoted CSV fields such as "2:10,20". */
    private List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);

            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                fields.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }

        fields.add(current.toString().trim());
        return fields;
    }

    /**
     * First run only:
     * Read the built-in asset file and create one editable DB in app storage.
     * The editable DB is ALWAYS written in this unified WiFi reference format:
     * floor,row,col,bssid,rssi
     */
    public File ensureEditableWifiDatabaseExists(String builtInAssetPath) {
        File dbFile = getEditableWifiDatabaseFile();

        // Never overwrite the editable database after it has been created.
        // Scanned WiFi points are stored in this file and must survive app restarts.
        if (dbFile.exists() && dbFile.length() > 0) {
            Log.i(TAG, "Using existing editable WiFi database: " + dbFile.getAbsolutePath());
            return dbFile;
        }

        try (InputStream is = context.getAssets().open(builtInAssetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            Map<String, Models.WifiFingerprintPoint> pointMap = parseWifiFingerprintCsv(br);
            writeWifiReferenceDatabase(dbFile, pointMap);

            Log.i(TAG, "Created editable WiFi reference database: " + dbFile.getAbsolutePath());
            return dbFile;

        } catch (Exception e) {
            show("Create editable WiFi database failed:\n" + e.getMessage());
            return null;
        }
    }

    /**
     * Load the editable DB from app storage.
     * If the file still contains old timestamp/ssid/frequency rows, this method converts it
     * back to the unified reference format automatically.
     */
    public void loadWifiDatabaseFromStorage(List<Models.WifiFingerprintPoint> wifiReferencePoints) {
        wifiReferencePoints.clear();

        File dbFile = getEditableWifiDatabaseFile();

        if (!dbFile.exists()) {
            show("WiFi database file not found.");
            return;
        }

        try (BufferedReader br = new BufferedReader(new FileReader(dbFile))) {
            Map<String, Models.WifiFingerprintPoint> pointMap = parseWifiFingerprintCsv(br);
            wifiReferencePoints.addAll(pointMap.values());

            // Normalize the file every time, so the saved DB format is always:
            // floor,row,col,bssid,rssi
            writeWifiReferenceDatabase(dbFile, pointMap);

            Log.i(TAG, "Loaded WiFi reference database points: " + wifiReferencePoints.size());

        } catch (Exception e) {
            show("Load WiFi database failed:\n" + e.getMessage());
        }
    }

    /**
     * Legacy method kept so older MainActivity code still compiles.
     * It also reads the asset and parses either supported format.
     */
    public void loadWifiReferenceDatabaseFromCsv(
            String assetPath,
            List<Models.WifiFingerprintPoint> wifiReferencePoints
    ) {
        wifiReferencePoints.clear();

        try (InputStream is = context.getAssets().open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            Map<String, Models.WifiFingerprintPoint> pointMap = parseWifiFingerprintCsv(br);
            wifiReferencePoints.addAll(pointMap.values());

            Log.i(TAG, "Loaded built-in WiFi reference points: " + wifiReferencePoints.size());

        } catch (Exception e) {
            show("Load built-in WiFi reference DB failed:\n" + e.getMessage());
        }
    }

    /**
     * Legacy method kept so older code still compiles.
     */
    public void loadSavedWifiFingerprintsFromStorage(
            String fileName,
            List<Models.WifiFingerprintPoint> wifiReferencePoints
    ) {
        File file = new File(context.getExternalFilesDir(null), fileName);
        if (!file.exists()) return;

        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            Map<String, Models.WifiFingerprintPoint> savedMap = parseWifiFingerprintCsv(br);

            for (Models.WifiFingerprintPoint savedPoint : savedMap.values()) {
                addOrReplacePoint(wifiReferencePoints, savedPoint);
            }

            Log.i(TAG, "Loaded legacy saved fingerprints: " + savedMap.size());

        } catch (Exception e) {
            show("Load saved WiFi fingerprints failed:\n" + e.getMessage());
        }
    }

    public File getEditableWifiDatabaseFile() {
        return new File(context.getExternalFilesDir(null), WIFI_DATABASE_FILE);
    }

    private Map<String, Models.WifiFingerprintPoint> parseWifiFingerprintCsv(BufferedReader br) throws Exception {
        Map<String, Models.WifiFingerprintPoint> pointMap = new HashMap<>();

        String line;
        boolean firstLine = true;

        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;

            if (firstLine) {
                firstLine = false;
                continue;
            }

            String[] p = line.split(",");
            if (p.length < 5) continue;

            int floor;
            int row;
            int col;
            String bssid;
            int rssi;

            try {
                // Unified reference format:
                // floor,row,col,bssid,rssi
                if (p.length == 5) {
                    floor = Integer.parseInt(clean(p[0]));
                    row = Integer.parseInt(clean(p[1]));
                    col = Integer.parseInt(clean(p[2]));
                    bssid = clean(p[3]).toLowerCase();
                    rssi = Integer.parseInt(clean(p[4]));
                }

                // Old collection format, only for migration:
                // timestamp,floor,row,col,bssid,ssid,rssi,frequency
                else {
                    floor = Integer.parseInt(clean(p[1]));
                    row = Integer.parseInt(clean(p[2]));
                    col = Integer.parseInt(clean(p[3]));
                    bssid = clean(p[4]).toLowerCase();
                    rssi = Integer.parseInt(clean(p[6]));
                }
            } catch (Exception e) {
                continue;
            }

            if (bssid.isEmpty()) continue;

            String key = floor + "_" + row + "_" + col;
            Models.WifiFingerprintPoint point = pointMap.get(key);

            if (point == null) {
                point = new Models.WifiFingerprintPoint(floor, row, col);
                pointMap.put(key, point);
            }

            // If the same BSSID appears more than once for the same point, the later row wins.
            point.bssidToRssi.put(bssid, rssi);
        }

        return pointMap;
    }

    private void writeWifiReferenceDatabase(
            File file,
            Map<String, Models.WifiFingerprintPoint> pointMap
    ) throws Exception {
        try (FileWriter fw = new FileWriter(file, false)) {
            fw.append("floor,row,col,bssid,rssi\n");

            for (Models.WifiFingerprintPoint point : pointMap.values()) {
                for (Map.Entry<String, Integer> entry : point.bssidToRssi.entrySet()) {
                    fw.append(String.valueOf(point.floor)).append(",");
                    fw.append(String.valueOf(point.row)).append(",");
                    fw.append(String.valueOf(point.col)).append(",");
                    fw.append(entry.getKey()).append(",");
                    fw.append(String.valueOf(entry.getValue())).append("\n");
                }
            }

            fw.flush();
        }
    }

    private String clean(String s) {
        if (s == null) return "";
        return s.trim().replace("\"", "");
    }

    private boolean addOrReplacePoint(
            List<Models.WifiFingerprintPoint> wifiReferencePoints,
            Models.WifiFingerprintPoint newPoint
    ) {
        for (int i = 0; i < wifiReferencePoints.size(); i++) {
            Models.WifiFingerprintPoint old = wifiReferencePoints.get(i);

            if (old.floor == newPoint.floor &&
                    old.row == newPoint.row &&
                    old.col == newPoint.col) {
                wifiReferencePoints.set(i, newPoint);
                return true;
            }
        }

        wifiReferencePoints.add(newPoint);
        return false;
    }

    private void show(String message) {
        if (messageHandler != null) {
            messageHandler.show(message);
        }
    }
}

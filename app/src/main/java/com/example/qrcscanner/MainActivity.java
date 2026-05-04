package com.example.qrcscanner;

import android.Manifest;import android.content.BroadcastReceiver;import android.content.Context;import android.content.Intent;import android.content.IntentFilter;import android.content.pm.PackageManager;import android.net.wifi.ScanResult;import android.net.wifi.WifiManager;import android.os.Build;import android.os.Bundle;import android.text.method.ScrollingMovementMethod;import android.widget.Button;import android.widget.EditText;import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;import androidx.appcompat.app.AppCompatActivity;import androidx.core.app.ActivityCompat;import androidx.core.content.ContextCompat;

import java.io.BufferedReader;import java.io.InputStream;import java.io.InputStreamReader;import java.util.ArrayDeque;import java.util.ArrayList;import java.util.Collections;import java.util.HashMap;import java.util.List;import java.util.Map;

import android.net.Uri;

import androidx.core.content.FileProvider;

import java.io.File;

public class MainActivity extends AppCompatActivity {

    // =========================
// Data classes
// =========================
    static class FloorMap {
        int gridSize;
        boolean[][] blocked;

        FloorMap(int gridSize, boolean[][] blocked) {
            this.gridSize = gridSize;
            this.blocked = blocked;
        }
    }

    static class NavPoint {
        int floor;
        int row;
        int col;

        NavPoint(int floor, int row, int col) {
            this.floor = floor;
            this.row = row;
            this.col = col;
        }
    }

    static class PortalPoint {
        String portalId;
        int floor;
        int row;
        int col;

        PortalPoint(String portalId, int floor, int row, int col) {
            this.portalId = portalId.toUpperCase().trim();
            this.floor = floor;
            this.row = row;
            this.col = col;
        }
    }

    static class IdIntervalTargetMapping {
        String startId;
        String endId;
        String target;   // special point id, e.g. F3_STACK1_N

        long startKey;
        long endKey;

        IdIntervalTargetMapping(String startId, String endId, String target) {
            this.startId = startId.toUpperCase().trim();
            this.endId = endId.toUpperCase().trim();
            this.target = target.toUpperCase().trim();

            this.startKey = idToKey(this.startId);
            this.endKey = idToKey(this.endId);

            if (this.startKey > this.endKey) {
                long tmp = this.startKey;
                this.startKey = this.endKey;
                this.endKey = tmp;
            }
        }
    }

    static class MultiFloorRoute {
        boolean sameFloor;

        int startFloor;
        int destFloor;

        String portalId;

        int[] portalStartRC;
        int[] portalDestRC;

        List<int[]> pathOnStartFloor;
        List<int[]> pathOnDestFloor;
    }

    // =========================
// Views
// =========================
    private GridMapView mapView;
    private EditText etStart, etDest;
    private Button btnSetStart, btnSetDest;
    private Button btnFloorUp, btnFloorDown;
    private TextView tvCurrentFloor;

    private Button btnScanWifi;
    private Button btnExportCsv;
    private Button btnLocateWifi;
    private TextView tvWifiResults;

    private final List<WifiFingerprintPoint> wifiReferencePoints = new ArrayList<>();
    private boolean locateMode = false;
    private NavPoint predictedPoint = null;

    // =========================
// State
// =========================
    private final Map<Integer, FloorMap> floorMaps = new HashMap<>();
    private final Map<String, NavPoint> specialPoints = new HashMap<>();
    private final List<PortalPoint> portalPoints = new ArrayList<>();

    private Integer pendingFloor = null;
    private Integer pendingRow = null;
    private Integer pendingCol = null;

    private final List<IdIntervalTargetMapping> intervalTargetMappings = new ArrayList<>();

    private NavPoint startPoint = null;
    private NavPoint destPoint = null;
    private MultiFloorRoute activeRoute = null;

    private int currentFloor = 3;
    private int minFloor = 2;
    private int maxFloor = 3;

    // =========================
// WiFi
// =========================
    private WifiManager wifiManager;
    private BroadcastReceiver wifiScanReceiver;
    private static final int REQ_WIFI_PERMISSIONS = 1001;

    // =========================
// Lifecycle
// =========================
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mapView = findViewById(R.id.mapView);
        etStart = findViewById(R.id.et_start);
        etDest = findViewById(R.id.et_dest);
        btnSetStart = findViewById(R.id.btn_search_start);
        btnSetDest = findViewById(R.id.btn_search_dest);
        btnFloorUp = findViewById(R.id.btn_floor_up);
        btnFloorDown = findViewById(R.id.btn_floor_down);
        tvCurrentFloor = findViewById(R.id.tv_current_floor);

        btnScanWifi = findViewById(R.id.btn_scan_wifi);
        btnExportCsv = findViewById(R.id.btn_export_csv);
        btnLocateWifi = findViewById(R.id.btn_locate_wifi);
        tvWifiResults = findViewById(R.id.tv_wifi_results);

        tvWifiResults.setMovementMethod(new ScrollingMovementMethod());
        tvWifiResults.setVerticalScrollBarEnabled(true);
        tvWifiResults.setScrollbarFadingEnabled(false);

        wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);

        loadAllFloorMaps();
        loadSpecialPointsFromCsv("special_points.csv");
        loadPortalsFromCsv("portals.csv");
        loadIntervalTargetMappingsFromCsv("interval_points.csv");
        loadWifiReferenceDatabaseFromCsv("wifi_reference_database_0427.csv");

        btnSetStart.setOnClickListener(v -> setStartFromText());
        btnSetDest.setOnClickListener(v -> setDestFromText());

        btnFloorUp.setOnClickListener(v -> switchFloor(currentFloor + 1));
        btnFloorDown.setOnClickListener(v -> switchFloor(currentFloor - 1));

        btnScanWifi.setOnClickListener(v -> {
            locateMode = false;
            showFingerprintInputDialog();
        });

        btnLocateWifi.setOnClickListener(v -> {
            locateMode = true;
            if (checkAndRequestWifiPermissions()) {
                startWifiScan();
            }
        });

        btnExportCsv.setOnClickListener(v -> exportCsvFile());

        refreshMap();
    }

    // =========================
// Load floor maps
// =========================
    private void loadAllFloorMaps() {
        FloorMap f2 = loadFloorMap("map_floor2.csv");
        FloorMap f3 = loadFloorMap("map_floor3.csv");

        if (f2 != null) floorMaps.put(2, f2);
        if (f3 != null) floorMaps.put(3, f3);
    }

    private FloorMap loadFloorMap(String filename) {
        try (InputStream is = getAssets().open(filename);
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

            return new FloorMap(size, blocked);

        } catch (Exception e) {
            showResult("Load map failed: " + filename + "\n" + e.getMessage());
            return null;
        }
    }

    // =========================
// Load special points
// CSV format:
// id,floor,row,col
// =========================
    private void loadSpecialPointsFromCsv(String assetPath) {
        specialPoints.clear();

        try (InputStream is = getAssets().open(assetPath);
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

                specialPoints.put(id, new NavPoint(floor, row, col));
            }

        } catch (Exception e) {
            showResult("Load special points failed: " + assetPath + "\n" + e.getMessage());
        }
    }

    private void showFingerprintInputDialog() {
        final EditText input = new EditText(this);
        input.setHint("floor,row,col   e.g. 3,11,13");

        new AlertDialog.Builder(this)
                .setTitle("Input location")
                .setMessage("Enter current location as floor,row,col")
                .setView(input)
                .setPositiveButton("Confirm", (dialog, which) -> {
                    String text = input.getText().toString().trim();
                    String[] parts = text.split(",");

                    if (parts.length < 3) {
                        showResult("Invalid input. Use format: floor,row,col");
                        return;
                    }

                    try {
                        int floor = Integer.parseInt(parts[0].trim());
                        int row = Integer.parseInt(parts[1].trim());
                        int col = Integer.parseInt(parts[2].trim());

                        FloorMap fm = floorMaps.get(floor);
                        if (fm == null) {
                            showResult("Invalid floor.");
                            return;
                        }

                        if (row < 0 || row >= fm.gridSize || col < 0 || col >= fm.gridSize) {
                            showResult("Row/col out of range.");
                            return;
                        }

                        if (fm.blocked[row][col]) {
                            showResult("This point is blocked.");
                            return;
                        }

                        pendingFloor = floor;
                        pendingRow = row;
                        pendingCol = col;

                        if (checkAndRequestWifiPermissions()) {
                            startWifiScan();
                        }

                    } catch (Exception e) {
                        showResult("Invalid input. Use format: floor,row,col");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static long idToKey(String id) {
        if (id == null) return -1;

        String s = id.trim().toUpperCase();

        int splitPos = -1;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isDigit(s.charAt(i))) {
                splitPos = i;
                break;
            }
        }

        if (splitPos <= 0 || splitPos >= s.length()) return -1;

        String letters = s.substring(0, splitPos);
        String digits = s.substring(splitPos);

        long letterValue = 0;
        for (int i = 0; i < letters.length(); i++) {
            char ch = letters.charAt(i);
            if (ch < 'A' || ch > 'Z') return -1;
            letterValue = letterValue * 26 + (ch - 'A' + 1);
        }

        long numberValue;
        try {
            numberValue = Long.parseLong(digits);
        } catch (Exception e) {
            return -1;
        }

        return letterValue * 1_000_000L + numberValue;
    }

    private void loadIntervalTargetMappingsFromCsv(String assetPath) {
        intervalTargetMappings.clear();

        try (InputStream is = getAssets().open(assetPath);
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

                IdIntervalTargetMapping rule =
                        new IdIntervalTargetMapping(startId, endId, target);

                if (rule.startKey >= 0 && rule.endKey >= 0) {
                    intervalTargetMappings.add(rule);
                }
            }

        } catch (Exception e) {
            showResult("Load interval mappings failed: " + assetPath + "\n" + e.getMessage());
        }
    }

    private NavPoint parseIntervalMappedNavPoint(String s) {
        if (s == null) return null;

        String cleaned = s.trim().toUpperCase();
        long key = idToKey(cleaned);
        if (key < 0) return null;

        for (IdIntervalTargetMapping rule : intervalTargetMappings) {
            if (key >= rule.startKey && key <= rule.endKey) {
                return specialPoints.get(rule.target);
            }
        }

        return null;
    }

    // =========================
// Load portals
// CSV format:
// portal_id,floor,row,col
// =========================
    private void loadPortalsFromCsv(String assetPath) {
        portalPoints.clear();

        try (InputStream is = getAssets().open(assetPath);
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

                portalPoints.add(new PortalPoint(portalId, floor, row, col));
            }

        } catch (Exception e) {
            showResult("Load portals failed: " + assetPath + "\n" + e.getMessage());
        }
    }

    private void loadWifiReferenceDatabaseFromCsv(String assetPath) {
        wifiReferencePoints.clear();

        try (InputStream is = getAssets().open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {

            String line;
            boolean firstLine = true;

            Map<String, WifiFingerprintPoint> pointMap = new HashMap<>();

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (firstLine) {
                    firstLine = false;
                    continue;
                }

                String[] p = line.split(",");
                if (p.length < 5) continue;

                int floor = Integer.parseInt(p[0].trim());
                int row = Integer.parseInt(p[1].trim());
                int col = Integer.parseInt(p[2].trim());
                String bssid = p[3].trim().replace("\"", "").toLowerCase();
                int rssi = Integer.parseInt(p[4].trim());

                String key = floor + "_" + row + "_" + col;
                WifiFingerprintPoint point = pointMap.get(key);

                if (point == null) {
                    point = new WifiFingerprintPoint(floor, row, col);
                    pointMap.put(key, point);
                }

                point.bssidToRssi.put(bssid, rssi);
            }

            wifiReferencePoints.addAll(pointMap.values());

        } catch (Exception e) {
            showResult("Load WiFi reference DB failed:\n" + e.getMessage());
        }
    }

    private Map<String, Integer> buildCurrentScanMap(List<ScanResult> results) {
        Map<String, Integer> currentScan = new HashMap<>();

        if (results == null) return currentScan;

        for (ScanResult r : results) {
            if (r == null || r.BSSID == null) continue;

            String bssid = r.BSSID.trim().toLowerCase();
            int rssi = r.level;

            if (!currentScan.containsKey(bssid) || rssi > currentScan.get(bssid)) {
                currentScan.put(bssid, rssi);
            }
        }

        return currentScan;
    }

    private double computeFingerprintDistance(
            Map<String, Integer> current,
            Map<String, Integer> reference
    ) {
        final int MISSING_RSSI = -100;

        java.util.HashSet<String> allBssids = new java.util.HashSet<>();
        allBssids.addAll(current.keySet());
        allBssids.addAll(reference.keySet());

        if (allBssids.isEmpty()) return Double.MAX_VALUE;

        double dist = 0.0;

        for (String bssid : allBssids) {
            int cur = current.containsKey(bssid) ? current.get(bssid) : MISSING_RSSI;
            int ref = reference.containsKey(bssid) ? reference.get(bssid) : MISSING_RSSI;
            dist += Math.abs(cur - ref);
        }

        return dist;
    }

    private NavPoint predictUserLocationFromWifi(List<ScanResult> results) {
        if (wifiReferencePoints.isEmpty()) {
            showResult("WiFi reference database is empty.");
            return null;
        }

        Map<String, Integer> currentScan = buildCurrentScanMap(results);

        if (currentScan.isEmpty()) {
            showResult("No valid WiFi scan results.");
            return null;
        }

        WifiFingerprintPoint bestPoint = null;
        double bestDist = Double.MAX_VALUE;

        for (WifiFingerprintPoint ref : wifiReferencePoints) {
            double dist = computeFingerprintDistance(currentScan, ref.bssidToRssi);

            if (dist < bestDist) {
                bestDist = dist;
                bestPoint = ref;
            }
        }

        if (bestPoint == null) return null;

        return new NavPoint(bestPoint.floor, bestPoint.row, bestPoint.col);
    }

    private void updatePredictedUserLocation(List<ScanResult> results) {
        NavPoint predicted = predictUserLocationFromWifi(results);

        if (predicted == null) {
            showResult("Failed to predict user location.");
            return;
        }

        FloorMap fm = floorMaps.get(predicted.floor);
        if (fm == null) {
            showResult("Predicted floor is invalid.");
            return;
        }

        if (predicted.row < 0 || predicted.row >= fm.gridSize ||
                predicted.col < 0 || predicted.col >= fm.gridSize) {
            showResult("Predicted point is out of range.");
            return;
        }

        if (fm.blocked[predicted.row][predicted.col]) {
            showResult("Predicted point is blocked.");
            return;
        }

        predictedPoint = predicted;
        currentFloor = predicted.floor;

        mapView.setGpsPoint(new int[]{predicted.row, predicted.col});
        refreshMap();

        showResult("Predicted user location:\nFloor " + predicted.floor +
                ", Row " + predicted.row +
                ", Col " + predicted.col);
    }

    private NavPoint parseNavPoint(String s) {
        if (s == null) return null;

        String cleaned = s.trim().toUpperCase();
        if (cleaned.isEmpty()) return null;

        // 1. special point id
        if (specialPoints.containsKey(cleaned)) {
            return specialPoints.get(cleaned);
        }

        // 2. manual floor:row,col
        NavPoint manual = parseFloorCoord(cleaned);
        if (manual != null) {
            return manual;
        }

        // 3. interval id -> special point
        NavPoint mapped = parseIntervalMappedNavPoint(cleaned);
        if (mapped != null) {
            return mapped;
        }

        return null;
    }

    private NavPoint parseFloorCoord(String s) {
        if (!s.contains(":")) return null;

        String[] parts = s.split(":", 2);
        if (parts.length != 2) return null;

        int floor;
        try {
            floor = Integer.parseInt(parts[0].trim());
        } catch (Exception e) {
            return null;
        }

        FloorMap fm = floorMaps.get(floor);
        if (fm == null) return null;

        String body = parts[1].trim();
        String normalized = body.replaceAll("[^0-9, ]", "")
                .trim()
                .replaceAll("\\s+", " ")
                .replace(" ", ",");

        String[] nums = normalized.split(",");
        if (nums.length < 2) return null;

        int row, col;
        try {
            row = Integer.parseInt(nums[0].trim());
            col = Integer.parseInt(nums[1].trim());
        } catch (Exception e) {
            return null;
        }

        if (row < 0 || row >= fm.gridSize || col < 0 || col >= fm.gridSize) return null;

        return new NavPoint(floor, row, col);
    }

    // =========================
// Set start / dest
// =========================
    private void setStartFromText() {
        NavPoint np = parseNavPoint(etStart.getText().toString());
        if (np == null) {
            showResult("Invalid START.\nUse:\nLAB1\nOFFICE2\n3:10,20");
            return;
        }

        FloorMap fm = floorMaps.get(np.floor);
        if (fm == null || fm.blocked[np.row][np.col]) {
            showResult("START cannot be on a blocked cell.");
            return;
        }

        startPoint = np;
        currentFloor = np.floor;
        rebuildRouteAndRefresh();
    }

    private void setDestFromText() {
        NavPoint np = parseNavPoint(etDest.getText().toString());
        if (np == null) {
            showResult("Invalid DEST.\nUse:\nLAB1\nOFFICE2\n3:10,20");
            return;
        }

        FloorMap fm = floorMaps.get(np.floor);
        if (fm == null || fm.blocked[np.row][np.col]) {
            showResult("DEST cannot be on a blocked cell.");
            return;
        }

        destPoint = np;
        rebuildRouteAndRefresh();
    }

    private void rebuildRouteAndRefresh() {
        activeRoute = buildRoute(startPoint, destPoint);

        if (activeRoute == null && startPoint != null && destPoint != null) {
            showResult("No route found.");
        }

        refreshMap();
    }

    // =========================
// Floor switch
// =========================
    private void switchFloor(int newFloor) {
        if (newFloor < minFloor || newFloor > maxFloor) return;
        if (!floorMaps.containsKey(newFloor)) return;

        currentFloor = newFloor;
        refreshMap();
    }

    // =========================
// Build route
// =========================
    private MultiFloorRoute buildRoute(NavPoint start, NavPoint dest) {
        if (start == null || dest == null) return null;

        if (start.floor == dest.floor) {
            FloorMap fm = floorMaps.get(start.floor);
            if (fm == null) return null;

            List<int[]> path = bfsShortestPath(
                    fm.blocked,
                    fm.gridSize,
                    new int[]{start.row, start.col},
                    new int[]{dest.row, dest.col}
            );

            if (path == null) return null;

            MultiFloorRoute route = new MultiFloorRoute();
            route.sameFloor = true;
            route.startFloor = start.floor;
            route.destFloor = dest.floor;
            route.pathOnStartFloor = path;
            return route;
        }

        MultiFloorRoute best = null;
        int bestCost = Integer.MAX_VALUE;

        Map<String, PortalPoint> startPortals = getPortalsOnFloor(start.floor);
        Map<String, PortalPoint> destPortals = getPortalsOnFloor(dest.floor);

        for (String portalId : startPortals.keySet()) {
            if (!destPortals.containsKey(portalId)) continue;

            PortalPoint pStart = startPortals.get(portalId);
            PortalPoint pDest = destPortals.get(portalId);

            FloorMap fmStart = floorMaps.get(start.floor);
            FloorMap fmDest = floorMaps.get(dest.floor);
            if (fmStart == null || fmDest == null) continue;

            List<int[]> path1 = bfsShortestPath(
                    fmStart.blocked,
                    fmStart.gridSize,
                    new int[]{start.row, start.col},
                    new int[]{pStart.row, pStart.col}
            );

            List<int[]> path2 = bfsShortestPath(
                    fmDest.blocked,
                    fmDest.gridSize,
                    new int[]{pDest.row, pDest.col},
                    new int[]{dest.row, dest.col}
            );

            if (path1 == null || path2 == null) continue;

            int cost = path1.size() + path2.size();

            if (cost < bestCost) {
                bestCost = cost;

                MultiFloorRoute route = new MultiFloorRoute();
                route.sameFloor = false;
                route.startFloor = start.floor;
                route.destFloor = dest.floor;
                route.portalId = portalId;
                route.portalStartRC = new int[]{pStart.row, pStart.col};
                route.portalDestRC = new int[]{pDest.row, pDest.col};
                route.pathOnStartFloor = path1;
                route.pathOnDestFloor = path2;
                best = route;
            }
        }

        return best;
    }

    static class WifiFingerprintPoint {
        int floor;
        int row;
        int col;
        Map<String, Integer> bssidToRssi = new HashMap<>();

        WifiFingerprintPoint(int floor, int row, int col) {
            this.floor = floor;
            this.row = row;
            this.col = col;
        }

        String getKey() {
            return floor + "_" + row + "_" + col;
        }
    }

    private Map<String, PortalPoint> getPortalsOnFloor(int floor) {
        Map<String, PortalPoint> result = new HashMap<>();
        for (PortalPoint p : portalPoints) {
            if (p.floor == floor) {
                result.put(p.portalId, p);
            }
        }
        return result;
    }

    // =========================
// BFS shortest path
// =========================
    private List<int[]> bfsShortestPath(boolean[][] blocked, int gridSize, int[] start, int[] dest) {
        int sr = start[0], sc = start[1];
        int dr = dest[0], dc = dest[1];

        if (sr < 0 || sr >= gridSize || sc < 0 || sc >= gridSize) return null;
        if (dr < 0 || dr >= gridSize || dc < 0 || dc >= gridSize) return null;
        if (blocked[sr][sc] || blocked[dr][dc]) return null;

        boolean[][] visited = new boolean[gridSize][gridSize];
        int[][][] parent = new int[gridSize][gridSize][2];

        for (int r = 0; r < gridSize; r++) {
            for (int c = 0; c < gridSize; c++) {
                parent[r][c][0] = -1;
                parent[r][c][1] = -1;
            }
        }

        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[]{sr, sc});
        visited[sr][sc] = true;

        int[] drs = {-1, 1, 0, 0};
        int[] dcs = {0, 0, -1, 1};

        while (!q.isEmpty()) {
            int[] cur = q.removeFirst();
            int r = cur[0];
            int c = cur[1];

            if (r == dr && c == dc) break;

            for (int k = 0; k < 4; k++) {
                int nr = r + drs[k];
                int nc = c + dcs[k];

                if (nr < 0 || nr >= gridSize || nc < 0 || nc >= gridSize) continue;
                if (blocked[nr][nc]) continue;
                if (visited[nr][nc]) continue;

                visited[nr][nc] = true;
                parent[nr][nc][0] = r;
                parent[nr][nc][1] = c;
                q.add(new int[]{nr, nc});
            }
        }

        if (!visited[dr][dc]) return null;

        ArrayList<int[]> path = new ArrayList<>();
        int cr = dr, cc = dc;

        while (!(cr == sr && cc == sc)) {
            path.add(new int[]{cr, cc});
            int pr = parent[cr][cc][0];
            int pc = parent[cr][cc][1];
            cr = pr;
            cc = pc;
        }

        path.add(new int[]{sr, sc});
        Collections.reverse(path);
        return path;
    }

    // =========================
// Refresh map
// =========================
    private void refreshMap() {
        FloorMap fm = floorMaps.get(currentFloor);
        if (fm == null) return;

        List<int[]> displayPath = new ArrayList<>();
        int[] displayStart = null;
        int[] displayDest = null;

        if (activeRoute != null && startPoint != null && destPoint != null) {
            if (activeRoute.sameFloor) {
                if (currentFloor == startPoint.floor) {
                    displayPath = activeRoute.pathOnStartFloor;
                    displayStart = new int[]{startPoint.row, startPoint.col};
                    displayDest = new int[]{destPoint.row, destPoint.col};
                }
            } else {
                if (currentFloor == activeRoute.startFloor) {
                    displayPath = activeRoute.pathOnStartFloor;
                    displayStart = new int[]{startPoint.row, startPoint.col};
                    displayDest = activeRoute.portalStartRC;
                } else if (currentFloor == activeRoute.destFloor) {
                    displayPath = activeRoute.pathOnDestFloor;
                    displayStart = activeRoute.portalDestRC;
                    displayDest = new int[]{destPoint.row, destPoint.col};
                }
            }
        } else {
            if (startPoint != null && startPoint.floor == currentFloor) {
                displayStart = new int[]{startPoint.row, startPoint.col};
            }
            if (destPoint != null && destPoint.floor == currentFloor) {
                displayDest = new int[]{destPoint.row, destPoint.col};
            }
        }

        mapView.bindData(
                fm.gridSize,
                fm.blocked,
                displayStart,
                displayDest,
                displayPath
        );

        if (predictedPoint != null && predictedPoint.floor == currentFloor) {
            mapView.setGpsPoint(new int[]{predictedPoint.row, predictedPoint.col});
        } else {
            mapView.setGpsPoint(null);
        }

        String floorText = "Current Floor: " + currentFloor;

        if (activeRoute != null && !activeRoute.sameFloor && activeRoute.portalId != null) {
            floorText += " | Portal: " + activeRoute.portalId;
        }

        if (predictedPoint != null) {
            floorText += " | Predicted: (" +
                    predictedPoint.floor + "," +
                    predictedPoint.row + "," +
                    predictedPoint.col + ")";
        }

        tvCurrentFloor.setText(floorText);
    }

    // =========================
// WiFi permissions
// =========================
    private boolean checkAndRequestWifiPermissions() {
        List<String> needed = new ArrayList<>();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            }
        }

        if (Build.VERSION.SDK_INT <= 32) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }

        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(
                    this,
                    needed.toArray(new String[0]),
                    REQ_WIFI_PERMISSIONS
            );
            return false;
        }

        return true;
    }

    private void startWifiScan() {
        if (wifiManager == null) {
            showResult("WifiManager is not available.");
            return;
        }

        if (!wifiManager.isWifiEnabled()) {
            tvWifiResults.setText("WiFi is OFF. Please turn on WiFi first.");
            return;
        }



        if (wifiScanReceiver == null) {
            wifiScanReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    boolean success = intent.getBooleanExtra(
                            WifiManager.EXTRA_RESULTS_UPDATED,
                            false
                    );
                    displayWifiResults(success);
                }
            };

            IntentFilter filter = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
            registerReceiver(wifiScanReceiver, filter);
        }

        boolean ok = wifiManager.startScan();
        if (!ok) {
            tvWifiResults.setText("WiFi scan start failed. System may be throttling scans.");
        } else {
            tvWifiResults.setText("Scanning nearby WiFi...");
        }
    }

    private void displayWifiResults(boolean success) {
        if (wifiManager == null) return;

        try {
            List<ScanResult> results = wifiManager.getScanResults();

            if (results == null || results.isEmpty()) {
                tvWifiResults.setText("No nearby WiFi found.");
                return;
            }

            StringBuilder sb = new StringBuilder();
            sb.append(success ? "Scan success\n\n" : "Showing cached / previous scan results\n\n");

            for (ScanResult r : results) {
                sb.append("SSID: ")
                        .append(r.SSID == null || r.SSID.isEmpty() ? "<hidden>" : r.SSID)
                        .append("\n");
                sb.append("BSSID: ").append(r.BSSID).append("\n");
                sb.append("RSSI: ").append(r.level).append(" dBm\n");
                sb.append("Freq: ").append(r.frequency).append(" MHz\n");
                sb.append("----------------------\n");
            }

            if (locateMode) {
                NavPoint predicted = predictUserLocationFromWifi(results);

                if (predicted != null) {
                    sb.append("\nPredicted user location: ")
                            .append("floor ").append(predicted.floor)
                            .append(", row ").append(predicted.row)
                            .append(", col ").append(predicted.col)
                            .append("\n");

                    updatePredictedUserLocation(results);
                } else {
                    sb.append("\nPrediction failed.\n");
                }

                locateMode = false;

            } else if (pendingFloor != null && pendingRow != null && pendingCol != null) {
                saveFingerprintToCsv(results, pendingFloor, pendingRow, pendingCol);
                sb.append("\nSaved fingerprint for: ")
                        .append(pendingFloor).append(",")
                        .append(pendingRow).append(",")
                        .append(pendingCol).append("\n");

                pendingFloor = null;
                pendingRow = null;
                pendingCol = null;
            }

            tvWifiResults.setText(sb.toString());

        } catch (SecurityException e) {
            tvWifiResults.setText("Permission error: " + e.getMessage());
        }
    }

    private void saveFingerprintToCsv(List<ScanResult> results, int floor, int row, int col) {
        long timestamp = System.currentTimeMillis();
        String fileName = "wifi_fingerprint_data.csv";

        try {
            java.io.File file = new java.io.File(getExternalFilesDir(null), fileName);
            boolean isNewFile = !file.exists();

            java.io.FileWriter fw = new java.io.FileWriter(file, true);

            if (isNewFile) {
                fw.append("timestamp,floor,row,col,bssid,ssid,rssi,frequency\n");
            }

            for (ScanResult r : results) {
                String ssid = (r.SSID == null || r.SSID.isEmpty()) ? "<hidden>" : r.SSID;
                String bssid = (r.BSSID == null) ? "" : r.BSSID;

                fw.append(String.valueOf(timestamp)).append(",");
                fw.append(String.valueOf(floor)).append(",");
                fw.append(String.valueOf(row)).append(",");
                fw.append(String.valueOf(col)).append(",");
                fw.append(csvEscape(bssid)).append(",");
                fw.append(csvEscape(ssid)).append(",");
                fw.append(String.valueOf(r.level)).append(",");
                fw.append(String.valueOf(r.frequency)).append("\n");
            }

            fw.flush();
            fw.close();

        } catch (Exception e) {
            showResult("Save fingerprint failed:\n" + e.getMessage());
        }
    }

    private String csvEscape(String s) {
        if (s == null) return "";
        String escaped = s.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQ_WIFI_PERMISSIONS) {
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
                showResult("WiFi scan permission denied.");
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        if (wifiScanReceiver != null) {
            try {
                unregisterReceiver(wifiScanReceiver);
            } catch (Exception ignored) {
            }
        }
    }

    // =========================
// Dialog
// =========================
    private void showResult(String content) {
        new AlertDialog.Builder(this)
                .setTitle("Result")
                .setMessage(content)
                .setPositiveButton("OK", (d, i) -> d.dismiss())
                .show();
    }

    private void exportCsvFile() {
        try {
            File file = new File(getExternalFilesDir(null), "wifi_fingerprint_data.csv");

            if (!file.exists()) {
                showResult("CSV file not found yet. Please collect some WiFi data first.");
                return;
            }

            Uri uri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    file
            );

            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            startActivity(Intent.createChooser(intent, "Export CSV"));

        } catch (Exception e) {
            showResult("Export failed:\n" + e.getMessage());
        }
    }

}
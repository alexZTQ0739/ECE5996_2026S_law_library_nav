package com.example.qrcscanner;

import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private GridMapView mapView;
    private EditText etStart, etDest, etAreaId;
    private Button btnSetStart, btnSetDest, btnClearStart, btnClearDest;
    private Button btnFloorUp, btnFloorDown;
    private Button btnCloseAreaId, btnOpenAreaId, btnClearClosedAreas, btnShowAreaIds;
    private Button btnScanWifi, btnExportCsv, btnLocateWifi, btnManageWifi, btnTestWifiCsv;
    private Button btnViewPredictionScans, btnExportPredictionLog, btnClearPredictionLog;
    private TextView tvCurrentFloor, tvWifiResults;
    private SwitchCompat switchWheelchairFriendly;

    private AppState state;
    private DataLoader dataLoader;
    private NavigationHelper navigationHelper;
    private WifiHelper wifiHelper;
    private MapController mapController;
    private WifiController wifiController;
    private WifiScanLogManager wifiScanLogManager;

    // Alternates map taps between START and DEST once both points exist.
    private boolean nextMapTapSetsStart = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        setupTextViews();
        setupModules();
        loadAllData();
        bindButtons();
        mapController.refreshMap();
    }

    private void bindViews() {
        mapView = findViewById(R.id.mapView);
        etStart = findViewById(R.id.et_start);
        etDest = findViewById(R.id.et_dest);
        etAreaId = findViewById(R.id.et_area_id);

        btnSetStart = findViewById(R.id.btn_search_start);
        btnSetDest = findViewById(R.id.btn_search_dest);
        btnClearStart = findViewById(R.id.btn_clear_start);
        btnClearDest = findViewById(R.id.btn_clear_dest);
        btnFloorUp = findViewById(R.id.btn_floor_up);
        btnFloorDown = findViewById(R.id.btn_floor_down);
        btnCloseAreaId = findViewById(R.id.btn_close_area_id);
        btnOpenAreaId = findViewById(R.id.btn_open_area_id);
        btnClearClosedAreas = findViewById(R.id.btn_clear_closed_areas);
        btnShowAreaIds = findViewById(R.id.btn_show_area_ids);
        tvCurrentFloor = findViewById(R.id.tv_current_floor);
        switchWheelchairFriendly = findViewById(R.id.switch_wheelchair_friendly);

        btnScanWifi = findViewById(R.id.btn_scan_wifi);
        btnExportCsv = findViewById(R.id.btn_export_csv);
        btnLocateWifi = findViewById(R.id.btn_locate_wifi);
        btnManageWifi = findViewById(R.id.btn_manage_wifi);
        tvWifiResults = findViewById(R.id.tv_wifi_results);
        btnTestWifiCsv = findViewById(R.id.btn_test_wifi_csv);
        btnViewPredictionScans = findViewById(R.id.btn_view_prediction_scans);
        btnExportPredictionLog = findViewById(R.id.btn_export_prediction_log);
        btnClearPredictionLog = findViewById(R.id.btn_clear_prediction_log);
    }

    private void setupTextViews() {
        tvWifiResults.setMovementMethod(new ScrollingMovementMethod());
        tvWifiResults.setVerticalScrollBarEnabled(true);
        tvWifiResults.setScrollbarFadingEnabled(false);
    }

    private void setupModules() {
        state = new AppState();
        dataLoader = new DataLoader(this, this::showResult);
        wifiHelper = new WifiHelper(this, state.wifiReferencePoints, this::showResult);

        navigationHelper = new NavigationHelper(
                state.floorMaps,
                state.specialPoints,
                state.portalPoints,
                state.intervalTargetMappings,
                state.closedAreas
        );

        mapController = new MapController(this, mapView, tvCurrentFloor, state);
        wifiScanLogManager = new WifiScanLogManager(this, this::showResult);
        wifiController = new WifiController(
                this,
                tvWifiResults,
                state,
                wifiHelper,
                mapController,
                wifiScanLogManager
        );
    }

    private void loadAllData() {
        Models.FloorMap f2 = dataLoader.loadFloorMap("level2.csv");
        Models.FloorMap f3 = dataLoader.loadFloorMap("level3.csv");

        if (f2 != null) state.floorMaps.put(2, f2);
        if (f3 != null) state.floorMaps.put(3, f3);

        state.initializeClosedAreas();

        dataLoader.loadShutdownAreasFromCsv(
                "closed_areas.csv",
                state.shutdownAreaDefinitions
        );

        dataLoader.loadSpecialPointsFromCsv("special_points.csv", state.specialPoints);
        dataLoader.loadPortalsFromCsv("portals.csv", state.portalPoints);
        dataLoader.loadIntervalTargetMappingsFromCsv(
                "interval_points.csv",
                state.intervalTargetMappings
        );
        dataLoader.ensureEditableWifiDatabaseExists("wifi_reference_database.csv");
        dataLoader.loadWifiDatabaseFromStorage(state.wifiReferencePoints);

        mapView.setOnCellTapListener(this::handleMapTap);
    }

    private void bindButtons() {
        btnSetStart.setOnClickListener(v -> setStartFromText());
        btnSetDest.setOnClickListener(v -> setDestFromText());
        btnClearStart.setOnClickListener(v -> clearStartPoint());
        btnClearDest.setOnClickListener(v -> clearDestPoint());

        btnFloorUp.setOnClickListener(v -> mapController.switchFloor(state.currentFloor + 1));
        btnFloorDown.setOnClickListener(v -> mapController.switchFloor(state.currentFloor - 1));

        btnCloseAreaId.setOnClickListener(v -> updateAreaById(true));
        btnOpenAreaId.setOnClickListener(v -> updateAreaById(false));
        btnClearClosedAreas.setOnClickListener(v -> clearAllClosedAreas());
        btnShowAreaIds.setOnClickListener(v -> showDefinedAreaIds());
        switchWheelchairFriendly.setOnCheckedChangeListener(
                (buttonView, isChecked) -> updateWheelchairFriendlyMode(isChecked)
        );

        btnManageWifi.setOnClickListener(v -> showActiveWifiReferencePoints());
        btnScanWifi.setOnClickListener(v -> wifiController.collectFingerprint());
        btnLocateWifi.setOnClickListener(v -> wifiController.locateUser());
        btnExportCsv.setOnClickListener(v -> wifiHelper.exportCsvFile());
        btnTestWifiCsv.setOnClickListener(v ->
                wifiController.predictFromCustomCsv("wifi_test_input.csv")
        );
        btnViewPredictionScans.setOnClickListener(v ->
                wifiScanLogManager.showScanHistory()
        );
        btnExportPredictionLog.setOnClickListener(v ->
                wifiScanLogManager.exportLogCsv()
        );
        btnClearPredictionLog.setOnClickListener(v ->
                wifiScanLogManager.clearLog()
        );
    }

    private void setStartFromText() {
        Models.NavPoint np = navigationHelper.parseNavPoint(etStart.getText().toString());
        if (np == null) {
            showResult("Invalid START.\nUse:\nLAB1\nOFFICE2\n3:10,20");
            return;
        }
        if (state.isCellUnavailable(np.floor, np.row, np.col)) {
            showResult("START cannot be on a wall or inside a closed area.");
            return;
        }
        state.startPoint = np;
        state.currentFloor = np.floor;
        nextMapTapSetsStart = false;
        rebuildRouteAndRefresh(true);
    }

    private void setDestFromText() {
        Models.NavPoint np = navigationHelper.parseNavPoint(etDest.getText().toString());
        if (np == null) {
            showResult("Invalid DEST.\nUse:\nLAB1\nOFFICE2\n3:10,20");
            return;
        }
        if (state.isCellUnavailable(np.floor, np.row, np.col)) {
            showResult("DEST cannot be on a wall or inside a closed area.");
            return;
        }
        state.destPoint = np;
        nextMapTapSetsStart = true;
        rebuildRouteAndRefresh(true);
    }

    private void clearStartPoint() {
        state.startPoint = null;
        etStart.setText("");

        // With only a destination remaining, the next map tap should set START.
        nextMapTapSetsStart = true;

        rebuildRouteAndRefresh(false);
        showResult("START cleared.");
    }

    private void clearDestPoint() {
        state.destPoint = null;
        etDest.setText("");

        // With only a start remaining, the next map tap should set DEST.
        nextMapTapSetsStart = false;

        rebuildRouteAndRefresh(false);
        showResult("DEST cleared.");
    }

    private void updateAreaById(boolean closeArea) {
        String areaId = etAreaId.getText().toString().trim().toUpperCase();
        if (areaId.isEmpty()) {
            showResult("Enter an area ID, for example: HALL_A");
            return;
        }

        List<Models.AreaDefinition> areas = state.getShutdownAreas(areaId);
        if (areas == null || areas.isEmpty()) {
            showResult("Area ID not found: " + areaId +
                    "\nCheck assets/closed_areas.csv or press Show IDs.");
            return;
        }

        boolean wasActive = state.isShutdownAreaActive(areaId);
        state.setShutdownAreaActive(areaId, closeArea);
        state.currentFloor = areas.get(0).corner1.floor;

        validatePointsAfterAreaChange();
        rebuildRouteAndRefresh(false);

        String status;
        if (closeArea && wasActive) {
            status = "Area was already closed.";
        } else if (!closeArea && !wasActive) {
            status = "Area was already open.";
        } else {
            status = closeArea ? "Area closed." : "Area reopened.";
        }

        StringBuilder sb = new StringBuilder(status)
                .append("\nID: ").append(areaId)
                .append("\nRegions: ").append(areas.size());

        for (int i = 0; i < areas.size(); i++) {
            Models.AreaDefinition area = areas.get(i);
            sb.append("\nRegion ").append(i + 1)
                    .append(": ")
                    .append(formatPoint(area.corner1))
                    .append(" -> ")
                    .append(formatPoint(area.corner2));
        }

        showResult(sb.toString());
    }

    private void updateWheelchairFriendlyMode(boolean enabled) {
        final String stairsAreaId = "STAIRS";

        List<Models.AreaDefinition> stairsAreas =
                state.getShutdownAreas(stairsAreaId);

        if (stairsAreas == null || stairsAreas.isEmpty()) {
            switchWheelchairFriendly.setOnCheckedChangeListener(null);
            switchWheelchairFriendly.setChecked(false);
            switchWheelchairFriendly.setOnCheckedChangeListener(
                    (buttonView, isChecked) -> updateWheelchairFriendlyMode(isChecked)
            );

            showResult("Area ID not found: STAIRS\n" +
                    "Add STAIRS to assets/closed_areas.csv.");
            return;
        }

        state.setShutdownAreaActive(stairsAreaId, enabled);

        validatePointsAfterAreaChange();
        rebuildRouteAndRefresh(false);

        if (enabled) {
            showResult("Wheelchair Friendly enabled.\n" +
                    "STAIRS is closed for route planning.");
        } else {
            showResult("Wheelchair Friendly disabled.\n" +
                    "STAIRS is reopened.");
        }
    }

    private void clearAllClosedAreas() {
        int reopenedAreaCount = state.clearAllShutdownAreas();
        rebuildRouteAndRefresh(false);
        showResult("All predefined shutdowns cleared.\nArea IDs reopened: " + reopenedAreaCount);
    }

    private void showDefinedAreaIds() {
        if (state.shutdownAreaDefinitions.isEmpty()) {
            showResult("No area definitions loaded from closed_areas.csv.");
            return;
        }

        List<String> ids = new ArrayList<>(state.shutdownAreaDefinitions.keySet());
        Collections.sort(ids);
        StringBuilder sb = new StringBuilder("Defined shutdown areas:\n\n");

        for (String id : ids) {
            List<Models.AreaDefinition> areas = state.shutdownAreaDefinitions.get(id);
            boolean active = state.isShutdownAreaActive(id);

            sb.append(active ? "[CLOSED] " : "[OPEN] ")
                    .append(id)
                    .append(" | Regions: ")
                    .append(areas == null ? 0 : areas.size())
                    .append("\n");

            if (areas != null) {
                for (int i = 0; i < areas.size(); i++) {
                    Models.AreaDefinition area = areas.get(i);
                    sb.append("  ")
                            .append(i + 1)
                            .append(". ")
                            .append(formatPoint(area.corner1))
                            .append(" -> ")
                            .append(formatPoint(area.corner2))
                            .append("\n");
                }
            }
        }
        showResult(sb.toString());
    }

    private String formatPoint(Models.NavPoint point) {
        return point.floor + ":" + point.row + "," + point.col;
    }

    private void validatePointsAfterAreaChange() {
        if (state.startPoint != null && state.isCellUnavailable(
                state.startPoint.floor, state.startPoint.row, state.startPoint.col)) {
            state.startPoint = null;
            etStart.setText("");
        }

        if (state.destPoint != null && state.isCellUnavailable(
                state.destPoint.floor, state.destPoint.row, state.destPoint.col)) {
            state.destPoint = null;
            etDest.setText("");
        }

        if (state.predictedPoint != null && state.isCellUnavailable(
                state.predictedPoint.floor,
                state.predictedPoint.row,
                state.predictedPoint.col)) {
            state.predictedPoint = null;
        }
    }

    private void rebuildRouteAndRefresh(boolean showNoRouteDialog) {
        state.activeRoute = navigationHelper.buildRoute(state.startPoint, state.destPoint);
        if (showNoRouteDialog && state.activeRoute == null &&
                state.startPoint != null && state.destPoint != null) {
            showResult("No available route found.");
        }
        mapController.refreshMap();
    }

    private void handleMapTap(int row, int col) {
        Models.FloorMap fm = state.floorMaps.get(state.currentFloor);
        if (fm == null) {
            showResult("Current floor map not found.");
            return;
        }

        if (row < 0 || row >= fm.gridSize || col < 0 || col >= fm.gridSize) {
            showResult("Selected point is out of range.");
            return;
        }

        if (state.isCellUnavailable(state.currentFloor, row, col)) {
            showResult("You cannot select a wall or a point inside a closed area.");
            return;
        }

        Models.NavPoint tappedPoint =
                new Models.NavPoint(state.currentFloor, row, col);
        String coordinateText =
                state.currentFloor + ":" + row + "," + col;

        /*
         * Selection order:
         * 1. No START and no DEST -> set START.
         * 2. START exists but DEST does not -> set DEST.
         * 3. DEST exists but START does not -> set START.
         * 4. Both exist -> alternate START, DEST, START, DEST...
         */
        boolean setAsStart;

        if (state.startPoint == null && state.destPoint == null) {
            setAsStart = true;
        } else if (state.startPoint != null && state.destPoint == null) {
            setAsStart = false;
        } else if (state.startPoint == null) {
            setAsStart = true;
        } else {
            setAsStart = nextMapTapSetsStart;
        }

        if (setAsStart) {
            state.startPoint = tappedPoint;
            etStart.setText(coordinateText);
            nextMapTapSetsStart = false;

            rebuildRouteAndRefresh(true);
            showResult("START set from map: Floor " + state.currentFloor +
                    ", Row " + row + ", Col " + col);
        } else {
            state.destPoint = tappedPoint;
            etDest.setText(coordinateText);
            nextMapTapSetsStart = true;

            rebuildRouteAndRefresh(true);
            showResult("DEST set from map: Floor " + state.currentFloor +
                    ", Row " + row + ", Col " + col);
        }
    }

    private void showActiveWifiReferencePoints() {
        if (state.wifiReferencePoints.isEmpty()) {
            showResult("No active WiFi fingerprint points.");
            return;
        }

        StringBuilder sb = new StringBuilder("Active WiFi fingerprint points:\n\n");
        for (Models.WifiFingerprintPoint p : state.wifiReferencePoints) {
            sb.append("Floor ").append(p.floor)
                    .append(", Row ").append(p.row)
                    .append(", Col ").append(p.col)
                    .append(" | APs: ").append(p.bssidToRssi.size())
                    .append("\n");
        }
        showResult(sb.toString());
    }

    private void showResult(String content) {
        DialogHelper.showResult(this, content);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        wifiController.onRequestPermissionsResult(requestCode, grantResults);
    }

    @Override
    protected void onDestroy() {
        if (wifiController != null) wifiController.destroy();
        super.onDestroy();
    }
}

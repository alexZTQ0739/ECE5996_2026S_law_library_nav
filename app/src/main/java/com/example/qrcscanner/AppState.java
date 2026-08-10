package com.example.qrcscanner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AppState {

    public final Map<Integer, Models.FloorMap> floorMaps = new HashMap<>();
    public final Map<String, Models.NavPoint> specialPoints = new HashMap<>();
    public final List<Models.PortalPoint> portalPoints = new ArrayList<>();
    public final List<Models.IdIntervalTargetMapping> intervalTargetMappings = new ArrayList<>();
    public final List<Models.WifiFingerprintPoint> wifiReferencePoints = new ArrayList<>();

    // All areas defined in assets/closed_areas.csv, keyed by uppercase area ID.
    public final Map<String, List<Models.AreaDefinition>> shutdownAreaDefinitions = new HashMap<>();

    // IDs currently enabled as shutdown areas.
    public final Set<String> activeShutdownAreaIds = new HashSet<>();

    // Calculated temporary closure grid. Permanent walls remain in FloorMap.blocked.
    public final Map<Integer, boolean[][]> closedAreas = new HashMap<>();

    public Integer pendingFloor = null;
    public Integer pendingRow = null;
    public Integer pendingCol = null;

    public Models.NavPoint startPoint = null;
    public Models.NavPoint destPoint = null;
    public Models.NavPoint predictedPoint = null;
    public Models.MultiFloorRoute activeRoute = null;

    public boolean locateMode = false;

    public int currentFloor = 3;
    public final int minFloor = 2;
    public final int maxFloor = 3;

    public void initializeClosedAreas() {
        closedAreas.clear();
        for (Map.Entry<Integer, Models.FloorMap> entry : floorMaps.entrySet()) {
            Models.FloorMap floorMap = entry.getValue();
            if (floorMap != null) {
                closedAreas.put(
                        entry.getKey(),
                        new boolean[floorMap.gridSize][floorMap.gridSize]
                );
            }
        }
        rebuildClosedAreasFromActiveIds();
    }

    public boolean isCellUnavailable(int floor, int row, int col) {
        Models.FloorMap floorMap = floorMaps.get(floor);
        if (floorMap == null) return true;

        if (row < 0 || row >= floorMap.gridSize ||
                col < 0 || col >= floorMap.gridSize) {
            return true;
        }

        if (floorMap.blocked[row][col]) return true;

        boolean[][] closed = closedAreas.get(floor);
        return closed != null && closed[row][col];
    }

    public List<Models.AreaDefinition> getShutdownAreas(String areaId) {
        if (areaId == null) return null;
        return shutdownAreaDefinitions.get(normalizeAreaId(areaId));
    }

    public boolean isShutdownAreaActive(String areaId) {
        return activeShutdownAreaIds.contains(normalizeAreaId(areaId));
    }

    /**
     * Activates or deactivates one predefined area ID.
     * Returns false when the ID does not exist in the CSV.
     */
    public boolean setShutdownAreaActive(String areaId, boolean active) {
        String normalized = normalizeAreaId(areaId);
        if (!shutdownAreaDefinitions.containsKey(normalized)) return false;

        if (active) {
            activeShutdownAreaIds.add(normalized);
        } else {
            activeShutdownAreaIds.remove(normalized);
        }

        // Rebuild from all active IDs so overlapping areas stay correct.
        rebuildClosedAreasFromActiveIds();
        return true;
    }

    public int clearAllShutdownAreas() {
        int count = activeShutdownAreaIds.size();
        activeShutdownAreaIds.clear();
        rebuildClosedAreasFromActiveIds();
        return count;
    }

    public void rebuildClosedAreasFromActiveIds() {
        clearClosureGrids();

        for (String areaId : activeShutdownAreaIds) {
            List<Models.AreaDefinition> areas = shutdownAreaDefinitions.get(areaId);
            if (areas == null) continue;

            for (Models.AreaDefinition area : areas) {
                if (area != null) {
                    applyAreaToClosureGrid(area);
                }
            }
        }
    }

    private void clearClosureGrids() {
        for (boolean[][] grid : closedAreas.values()) {
            if (grid == null) continue;
            for (int row = 0; row < grid.length; row++) {
                for (int col = 0; col < grid[row].length; col++) {
                    grid[row][col] = false;
                }
            }
        }
    }

    private void applyAreaToClosureGrid(Models.AreaDefinition area) {
        if (area.corner1 == null || area.corner2 == null) return;
        if (area.corner1.floor != area.corner2.floor) return;

        int floor = area.corner1.floor;
        Models.FloorMap floorMap = floorMaps.get(floor);
        boolean[][] closureGrid = closedAreas.get(floor);
        if (floorMap == null || closureGrid == null) return;

        int minRow = Math.max(0, Math.min(area.corner1.row, area.corner2.row));
        int maxRow = Math.min(floorMap.gridSize - 1,
                Math.max(area.corner1.row, area.corner2.row));
        int minCol = Math.max(0, Math.min(area.corner1.col, area.corner2.col));
        int maxCol = Math.min(floorMap.gridSize - 1,
                Math.max(area.corner1.col, area.corner2.col));

        for (int row = minRow; row <= maxRow; row++) {
            for (int col = minCol; col <= maxCol; col++) {
                if (!floorMap.blocked[row][col]) {
                    closureGrid[row][col] = true;
                }
            }
        }
    }

    private String normalizeAreaId(String areaId) {
        return areaId == null ? "" : areaId.trim().toUpperCase();
    }
}

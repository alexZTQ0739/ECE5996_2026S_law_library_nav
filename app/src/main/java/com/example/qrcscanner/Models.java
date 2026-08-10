package com.example.qrcscanner;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Models {

    public static class FloorMap {
        public int gridSize;
        public boolean[][] blocked;

        public FloorMap(int gridSize, boolean[][] blocked) {
            this.gridSize = gridSize;
            this.blocked = blocked;
        }
    }

    public static class NavPoint {
        public int floor;
        public int row;
        public int col;

        public NavPoint(int floor, int row, int col) {
            this.floor = floor;
            this.row = row;
            this.col = col;
        }
    }

    public static class AreaDefinition {
        public final String areaId;
        public final NavPoint corner1;
        public final NavPoint corner2;

        public AreaDefinition(String areaId, NavPoint corner1, NavPoint corner2) {
            this.areaId = areaId == null ? "" : areaId.trim().toUpperCase();
            this.corner1 = corner1;
            this.corner2 = corner2;
        }
    }

    public static class PortalPoint {
        public String portalId;
        public int floor;
        public int row;
        public int col;

        public PortalPoint(String portalId, int floor, int row, int col) {
            this.portalId = portalId.toUpperCase().trim();
            this.floor = floor;
            this.row = row;
            this.col = col;
        }
    }

    public static class IdIntervalTargetMapping {
        public String startId;
        public String endId;
        public String target;
        public long startKey;
        public long endKey;

        public IdIntervalTargetMapping(String startId, String endId, String target) {
            this.startId = startId.toUpperCase().trim();
            this.endId = endId.toUpperCase().trim();
            this.target = target.toUpperCase().trim();

            this.startKey = NavigationHelper.idToKey(this.startId);
            this.endKey = NavigationHelper.idToKey(this.endId);

            if (this.startKey > this.endKey) {
                long tmp = this.startKey;
                this.startKey = this.endKey;
                this.endKey = tmp;
            }
        }
    }

    public static class MultiFloorRoute {
        public boolean sameFloor;
        public int startFloor;
        public int destFloor;
        public String portalId;
        public int[] portalStartRC;
        public int[] portalDestRC;
        public List<int[]> pathOnStartFloor;
        public List<int[]> pathOnDestFloor;
    }

    public static class WifiFingerprintPoint {
        public int floor;
        public int row;
        public int col;
        public Map<String, Integer> bssidToRssi = new HashMap<>();

        public WifiFingerprintPoint(int floor, int row, int col) {
            this.floor = floor;
            this.row = row;
            this.col = col;
        }

        public String getKey() {
            return floor + "_" + row + "_" + col;
        }
    }
}

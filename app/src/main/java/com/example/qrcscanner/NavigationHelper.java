package com.example.qrcscanner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NavigationHelper {

    private final Map<Integer, Models.FloorMap> floorMaps;
    private final Map<String, Models.NavPoint> specialPoints;
    private final List<Models.PortalPoint> portalPoints;
    private final List<Models.IdIntervalTargetMapping> intervalTargetMappings;
    private final Map<Integer, boolean[][]> closedAreas;

    public NavigationHelper(
            Map<Integer, Models.FloorMap> floorMaps,
            Map<String, Models.NavPoint> specialPoints,
            List<Models.PortalPoint> portalPoints,
            List<Models.IdIntervalTargetMapping> intervalTargetMappings,
            Map<Integer, boolean[][]> closedAreas
    ) {
        this.floorMaps = floorMaps;
        this.specialPoints = specialPoints;
        this.portalPoints = portalPoints;
        this.intervalTargetMappings = intervalTargetMappings;
        this.closedAreas = closedAreas;
    }

    public Models.NavPoint parseNavPoint(String s) {
        if (s == null) return null;

        String cleaned = s.trim().toUpperCase();
        if (cleaned.isEmpty()) return null;

        if (specialPoints.containsKey(cleaned)) {
            return specialPoints.get(cleaned);
        }

        Models.NavPoint manual = parseFloorCoord(cleaned);
        if (manual != null) {
            return manual;
        }

        Models.NavPoint mapped = parseIntervalMappedNavPoint(cleaned);
        if (mapped != null) {
            return mapped;
        }

        return null;
    }

    public Models.NavPoint parseFloorCoord(String s) {
        if (!s.contains(":")) return null;

        String[] parts = s.split(":", 2);
        if (parts.length != 2) return null;

        int floor;
        try {
            floor = Integer.parseInt(parts[0].trim());
        } catch (Exception e) {
            return null;
        }

        Models.FloorMap fm = floorMaps.get(floor);
        if (fm == null) return null;

        String body = parts[1].trim();
        String normalized = body.replaceAll("[^0-9, ]", "")
                .trim()
                .replaceAll("\\s+", " ")
                .replace(" ", ",");

        String[] nums = normalized.split(",");
        if (nums.length < 2) return null;

        int row;
        int col;
        try {
            row = Integer.parseInt(nums[0].trim());
            col = Integer.parseInt(nums[1].trim());
        } catch (Exception e) {
            return null;
        }

        if (row < 0 || row >= fm.gridSize || col < 0 || col >= fm.gridSize) return null;

        return new Models.NavPoint(floor, row, col);
    }

    public Models.NavPoint parseIntervalMappedNavPoint(String s) {
        if (s == null) return null;

        String cleaned = s.trim().toUpperCase();
        long key = idToKey(cleaned);
        if (key < 0) return null;

        for (Models.IdIntervalTargetMapping rule : intervalTargetMappings) {
            if (key >= rule.startKey && key <= rule.endKey) {
                return specialPoints.get(rule.target);
            }
        }

        return null;
    }

    public Models.MultiFloorRoute buildRoute(Models.NavPoint start, Models.NavPoint dest) {
        if (start == null || dest == null) return null;

        if (start.floor == dest.floor) {
            Models.FloorMap fm = floorMaps.get(start.floor);
            if (fm == null) return null;

            List<int[]> path = bfsShortestPath(
                    combinedBlocked(start.floor),
                    fm.gridSize,
                    new int[]{start.row, start.col},
                    new int[]{dest.row, dest.col}
            );

            if (path == null) return null;

            Models.MultiFloorRoute route = new Models.MultiFloorRoute();
            route.sameFloor = true;
            route.startFloor = start.floor;
            route.destFloor = dest.floor;
            route.pathOnStartFloor = path;
            return route;
        }

        Models.MultiFloorRoute best = null;
        int bestCost = Integer.MAX_VALUE;

        Map<String, Models.PortalPoint> startPortals = getPortalsOnFloor(start.floor);
        Map<String, Models.PortalPoint> destPortals = getPortalsOnFloor(dest.floor);

        for (String portalId : startPortals.keySet()) {
            if (!destPortals.containsKey(portalId)) continue;

            Models.PortalPoint pStart = startPortals.get(portalId);
            Models.PortalPoint pDest = destPortals.get(portalId);

            Models.FloorMap fmStart = floorMaps.get(start.floor);
            Models.FloorMap fmDest = floorMaps.get(dest.floor);
            if (fmStart == null || fmDest == null) continue;

            List<int[]> path1 = bfsShortestPath(
                    combinedBlocked(start.floor),
                    fmStart.gridSize,
                    new int[]{start.row, start.col},
                    new int[]{pStart.row, pStart.col}
            );

            List<int[]> path2 = bfsShortestPath(
                    combinedBlocked(dest.floor),
                    fmDest.gridSize,
                    new int[]{pDest.row, pDest.col},
                    new int[]{dest.row, dest.col}
            );

            if (path1 == null || path2 == null) continue;

            int cost = path1.size() + path2.size();

            if (cost < bestCost) {
                bestCost = cost;

                Models.MultiFloorRoute route = new Models.MultiFloorRoute();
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

    private boolean[][] combinedBlocked(int floor) {
        Models.FloorMap floorMap = floorMaps.get(floor);
        if (floorMap == null) return null;

        boolean[][] closed = closedAreas == null ? null : closedAreas.get(floor);
        if (closed == null) return floorMap.blocked;

        boolean[][] combined = new boolean[floorMap.gridSize][floorMap.gridSize];
        for (int row = 0; row < floorMap.gridSize; row++) {
            for (int col = 0; col < floorMap.gridSize; col++) {
                combined[row][col] = floorMap.blocked[row][col] || closed[row][col];
            }
        }
        return combined;
    }

    private Map<String, Models.PortalPoint> getPortalsOnFloor(int floor) {
        Map<String, Models.PortalPoint> result = new HashMap<>();
        for (Models.PortalPoint p : portalPoints) {
            if (p.floor == floor) {
                result.put(p.portalId, p);
            }
        }
        return result;
    }

    public List<int[]> bfsShortestPath(boolean[][] blocked, int gridSize, int[] start, int[] dest) {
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

    public static long idToKey(String id) {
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
}

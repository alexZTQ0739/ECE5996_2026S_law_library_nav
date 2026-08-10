package com.example.qrcscanner;

import android.content.Context;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class MapController {

    private final Context context;
    private final GridMapView mapView;
    private final TextView tvCurrentFloor;
    private final AppState state;

    public MapController(Context context, GridMapView mapView, TextView tvCurrentFloor, AppState state) {
        this.context = context;
        this.mapView = mapView;
        this.tvCurrentFloor = tvCurrentFloor;
        this.state = state;
    }

    public void switchFloor(int newFloor) {
        if (newFloor < state.minFloor || newFloor > state.maxFloor) return;
        if (!state.floorMaps.containsKey(newFloor)) return;

        state.currentFloor = newFloor;
        refreshMap();
    }

    public void refreshMap() {
        Models.FloorMap fm = state.floorMaps.get(state.currentFloor);
        if (fm == null) return;

        List<int[]> displayPath = new ArrayList<>();
        int[] displayStart = null;
        int[] displayDest = null;

        if (state.activeRoute != null && state.startPoint != null && state.destPoint != null) {
            if (state.activeRoute.sameFloor) {
                if (state.currentFloor == state.startPoint.floor) {
                    displayPath = state.activeRoute.pathOnStartFloor;
                    displayStart = new int[]{state.startPoint.row, state.startPoint.col};
                    displayDest = new int[]{state.destPoint.row, state.destPoint.col};
                }
            } else {
                if (state.currentFloor == state.activeRoute.startFloor) {
                    displayPath = state.activeRoute.pathOnStartFloor;
                    displayStart = new int[]{state.startPoint.row, state.startPoint.col};
                    displayDest = state.activeRoute.portalStartRC;
                } else if (state.currentFloor == state.activeRoute.destFloor) {
                    displayPath = state.activeRoute.pathOnDestFloor;
                    displayStart = state.activeRoute.portalDestRC;
                    displayDest = new int[]{state.destPoint.row, state.destPoint.col};
                }
            }
        } else {
            if (state.startPoint != null && state.startPoint.floor == state.currentFloor) {
                displayStart = new int[]{state.startPoint.row, state.startPoint.col};
            }
            if (state.destPoint != null && state.destPoint.floor == state.currentFloor) {
                displayDest = new int[]{state.destPoint.row, state.destPoint.col};
            }
        }

        mapView.bindData(
                fm.gridSize,
                fm.blocked,
                state.closedAreas.get(state.currentFloor),
                displayStart,
                displayDest,
                displayPath
        );

        if (state.predictedPoint != null && state.predictedPoint.floor == state.currentFloor) {
            mapView.setGpsPoint(new int[]{state.predictedPoint.row, state.predictedPoint.col});
        } else {
            mapView.setGpsPoint(null);
        }

        String floorText = "Current Floor: " + state.currentFloor;

        if (state.activeRoute != null && !state.activeRoute.sameFloor && state.activeRoute.portalId != null) {
            floorText += " | Portal: " + state.activeRoute.portalId;
        }

        if (state.predictedPoint != null) {
            floorText += " | Predicted: (" +
                    state.predictedPoint.floor + "," +
                    state.predictedPoint.row + "," +
                    state.predictedPoint.col + ")";
        }

        tvCurrentFloor.setText(floorText);
    }

    public void updatePredictedUserLocation(Models.NavPoint predicted) {
        if (predicted == null) {
            DialogHelper.showResult(context, "Failed to predict user location.");
            return;
        }

        Models.FloorMap fm = state.floorMaps.get(predicted.floor);
        if (fm == null) {
            DialogHelper.showResult(context, "Predicted floor is invalid.");
            return;
        }

        if (predicted.row < 0 || predicted.row >= fm.gridSize ||
                predicted.col < 0 || predicted.col >= fm.gridSize) {
            DialogHelper.showResult(context, "Predicted point is out of range.");
            return;
        }

        if (state.isCellUnavailable(predicted.floor, predicted.row, predicted.col)) {
            DialogHelper.showResult(context, "Predicted point is blocked or inside a closed area.");
            return;
        }

        state.predictedPoint = predicted;
        state.currentFloor = predicted.floor;

        mapView.setGpsPoint(new int[]{predicted.row, predicted.col});
        refreshMap();

        DialogHelper.showResult(context, "Predicted user location:\nFloor " + predicted.floor +
                ", Row " + predicted.row +
                ", Col " + predicted.col);
    }
}

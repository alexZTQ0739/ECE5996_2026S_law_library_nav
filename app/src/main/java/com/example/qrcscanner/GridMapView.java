package com.example.qrcscanner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.List;

public class GridMapView extends View {

    private int gridSize = 100;
    private float cellSizePx = 20f;
    private float minCell = 1f, maxCell = 20f;

    private float offsetX = 0f, offsetY = 0f;
    private float lastX, lastY;
    private boolean isPanning = false;

    private boolean[][] blocked;
    private boolean[][] closedAreas;
    private int[] startRC, destRC;
    private List<int[]> pathCells;

    private int[] gpsRC = null;

    private final Paint paintGrid = new Paint();
    private final Paint paintBlocked = new Paint();
    private final Paint paintClosed = new Paint();
    private final Paint paintPath = new Paint();
    private final Paint paintStart = new Paint();
    private final Paint paintDest = new Paint();
    private final Paint paintGps = new Paint();

    private ScaleGestureDetector scaleDetector;

    private float downX, downY;

    private boolean blinkOn = true;

    private final android.os.Handler blinkHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    private final Runnable blinkRunnable = new Runnable() {
        @Override
        public void run() {
            blinkOn = !blinkOn;
            invalidate();
            blinkHandler.postDelayed(this, 400);
        }
    };

    private static final float TAP_SLOP = 10f;

    public interface OnCellTapListener {
        void onCellTapped(int r, int c);
    }

    private OnCellTapListener tapListener;

    public void setOnCellTapListener(OnCellTapListener l) {
        tapListener = l;
    }

    public GridMapView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        paintGrid.setStyle(Paint.Style.STROKE);
        paintBlocked.setStyle(Paint.Style.FILL);
        paintClosed.setStyle(Paint.Style.FILL);
        paintPath.setStyle(Paint.Style.FILL);
        paintStart.setStyle(Paint.Style.FILL);
        paintDest.setStyle(Paint.Style.FILL);
        paintGps.setStyle(Paint.Style.FILL);

        paintGrid.setARGB(60, 0, 0, 0);
        paintBlocked.setARGB(255, 60, 60, 60);
        paintClosed.setARGB(210, 255, 140, 0);
        paintPath.setARGB(200, 0, 0, 255);
        paintStart.setARGB(255, 0, 255, 0);
        paintDest.setARGB(255, 255, 0, 0);

        // GPS 粉色
        paintGps.setARGB(180, 255, 102, 204);

        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {

                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {

                        float focusX = detector.getFocusX();
                        float focusY = detector.getFocusY();

                        float oldCell = cellSizePx;
                        float newCell = oldCell * detector.getScaleFactor();

                        newCell = Math.max(minCell, Math.min(maxCell, newCell));

                        if (newCell == oldCell) return true;

                        float worldX = (focusX - offsetX) / oldCell;
                        float worldY = (focusY - offsetY) / oldCell;

                        cellSizePx = newCell;

                        offsetX = focusX - worldX * cellSizePx;
                        offsetY = focusY - worldY * cellSizePx;

                        invalidate();
                        return true;
                    }
                });
    }

    public void bindData(int gridSize,
                         boolean[][] blocked,
                         boolean[][] closedAreas,
                         int[] startRC,
                         int[] destRC,
                         List<int[]> pathCells) {

        this.gridSize = gridSize;
        this.blocked = blocked;
        this.closedAreas = closedAreas;
        this.startRC = startRC;
        this.destRC = destRC;
        this.pathCells = pathCells;

        invalidate();
    }

    public void setGpsPoint(int[] rc) {
        gpsRC = rc;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {

        super.onDraw(canvas);

        if (blocked == null) return;

        canvas.save();
        canvas.translate(offsetX, offsetY);

        // blocked
        for (int r = 0; r < gridSize; r++) {
            for (int c = 0; c < gridSize; c++) {

                if (blocked[r][c]) {

                    float left = c * cellSizePx;
                    float top = r * cellSizePx;

                    canvas.drawRect(
                            left,
                            top,
                            left + cellSizePx,
                            top + cellSizePx,
                            paintBlocked
                    );
                }
            }
        }

        // temporary closed areas
        if (closedAreas != null) {
            for (int r = 0; r < gridSize; r++) {
                for (int c = 0; c < gridSize; c++) {
                    if (!closedAreas[r][c]) continue;

                    float left = c * cellSizePx;
                    float top = r * cellSizePx;
                    canvas.drawRect(
                            left,
                            top,
                            left + cellSizePx,
                            top + cellSizePx,
                            paintClosed
                    );
                }
            }
        }

        // path
        if (pathCells != null) {

            for (int[] p : pathCells) {

                int r = p[0];
                int c = p[1];

                float left = c * cellSizePx;
                float top = r * cellSizePx;

                canvas.drawRect(
                        left,
                        top,
                        left + cellSizePx,
                        top + cellSizePx,
                        paintPath
                );
            }
        }

        // GPS 高亮格子
        if (gpsRC != null && blinkOn) {

            int r = gpsRC[0];
            int c = gpsRC[1];

            float left = c * cellSizePx;
            float top = r * cellSizePx;

            canvas.drawRect(
                    left,
                    top,
                    left + cellSizePx,
                    top + cellSizePx,
                    paintGps
            );
        }

        // start
        if (startRC != null) {

            float left = startRC[1] * cellSizePx;
            float top = startRC[0] * cellSizePx;

            canvas.drawRect(
                    left,
                    top,
                    left + cellSizePx,
                    top + cellSizePx,
                    paintStart
            );
        }

        // dest
        if (destRC != null) {

            float left = destRC[1] * cellSizePx;
            float top = destRC[0] * cellSizePx;

            canvas.drawRect(
                    left,
                    top,
                    left + cellSizePx,
                    top + cellSizePx,
                    paintDest
            );
        }

        // grid
        for (int i = 0; i <= gridSize; i++) {

            float y = i * cellSizePx;

            canvas.drawLine(
                    0,
                    y,
                    gridSize * cellSizePx,
                    y,
                    paintGrid
            );

            float x = i * cellSizePx;

            canvas.drawLine(
                    x,
                    0,
                    x,
                    gridSize * cellSizePx,
                    paintGrid
            );
        }

        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {

        scaleDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {

            case MotionEvent.ACTION_DOWN:

                lastX = event.getX();
                lastY = event.getY();

                downX = event.getX();
                downY = event.getY();

                isPanning = true;

                return true;

            case MotionEvent.ACTION_MOVE:

                if (!scaleDetector.isInProgress() && isPanning) {

                    float dx = event.getX() - lastX;
                    float dy = event.getY() - lastY;

                    offsetX += dx;
                    offsetY += dy;

                    lastX = event.getX();
                    lastY = event.getY();

                    invalidate();
                }

                return true;

            case MotionEvent.ACTION_UP:

                isPanning = false;

                float x = event.getX() - offsetX;
                float y = event.getY() - offsetY;

                int c = (int) (x / cellSizePx);
                int r = (int) (y / cellSizePx);

                float dx = event.getX() - downX;
                float dy = event.getY() - downY;

                boolean isTap = dx * dx + dy * dy < TAP_SLOP * TAP_SLOP;

                if (scaleDetector.isInProgress() || !isTap) return true;

                if (r >= 0 && r < gridSize && c >= 0 && c < gridSize) {

                    if (tapListener != null)
                        tapListener.onCellTapped(r, c);
                }

                return true;

            case MotionEvent.ACTION_POINTER_DOWN:

                isPanning = false;

                return true;

            case MotionEvent.ACTION_POINTER_UP:

                lastX = event.getX();
                lastY = event.getY();

                return true;
        }

        return super.onTouchEvent(event);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        blinkHandler.removeCallbacks(blinkRunnable);
        blinkHandler.postDelayed(blinkRunnable, 400);
    }

    @Override
    protected void onDetachedFromWindow() {

        blinkHandler.removeCallbacks(blinkRunnable);

        super.onDetachedFromWindow();
    }
}
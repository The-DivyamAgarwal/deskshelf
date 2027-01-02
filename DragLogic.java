package com.divyam.deskshelf;

/** Pure drag-and-drop decisions, unit-tested off-device. */
public final class DragLogic {
    private DragLogic() {}

    /** Drag starts once movement passes the threshold (clicks still launch). */
    public static boolean isDragStart(float dx, float dy, float thresholdPx) {
        return Math.hypot(dx, dy) > thresholdPx;
    }

    /** Drop zone for a drawer drag: 1 = shelf (pin), 0 = desktop (add). */
    public static int dropZone(float rawY, int screenHeightPx, int shelfZonePx) {
        return rawY > screenHeightPx - shelfZonePx ? 1 : 0;
    }

    /** Desktop icon released in the top remove bar is removed. */
    public static boolean isRemoveDrop(float rawY, int removeZonePx) {
        return rawY < removeZonePx;
    }

    /** Shelf icon dragged up off the shelf and released is unpinned. */
    public static boolean isUnpinDrop(float rawY, int screenHeightPx, int unpinZonePx) {
        return rawY < screenHeightPx - unpinZonePx;
    }

    /** Drop centre lands on another icon's cell: make/join a folder. */
    public static boolean isOnIcon(float cx, float cy, int x, int y, int w, int h) {
        return cx >= x && cx < x + w && cy >= y && cy < y + h;
    }

    /** New index when dragging within the desktop grid, clamped to the list. */
    public static int gridTarget(int idx, float dx, float dy,
                                 int colStepPx, int rowStepPx, int cols, int size) {
        int target = idx + Math.round(dx / colStepPx)
                + Math.round(dy / rowStepPx) * Math.max(1, cols);
        return Math.max(0, Math.min(size - 1, target));
    }
}

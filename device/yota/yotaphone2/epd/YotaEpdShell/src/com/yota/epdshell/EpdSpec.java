package com.yota.epdshell;

import android.graphics.Rect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Geometry of the stock YotaPhone 2 (YD201) EPD dashboard, reconstructed from
 * YotaHub's EpdDashboardScreen / DashboardGrid / LauncherAppWidgetInfo.
 *
 * Screen 540x960, 6x13 cells, padding 33/40/33/80, row gap 56 px.
 */
public final class EpdSpec {
    public static final int WIDTH = 540;
    public static final int HEIGHT = 960;
    public static final int CELLS_X = 6;
    public static final int CELLS_Y = 13;
    public static final int PAD_LEFT = 33;
    public static final int PAD_TOP = 40;
    public static final int PAD_RIGHT = 33;
    public static final int PAD_BOTTOM = 80;
    public static final int V_GAP = 56;
    public static final int H_GAP_TWO = 40;
    public static final int H_GAP_THREE = 34;
    public static final float CELL_WIDTH = 79f;

    private EpdSpec() {
    }

    /** Widget sizes of YotaHub's epd-widget-provider protocol (bit flags). */
    public enum Size {
        LARGE(1, 6, 8),
        MEDIUM(2, 6, 3),
        MEDIUM_HALF(4, 3, 3),
        SMALL(8, 6, 2),
        TINY(16, 2, 2),
        EXTRA_LARGE(32, 6, 12),
        FULL_SCREEN(64, 6, 13),
        LARGE_PLUS(128, 6, 9);

        public final int flag;
        public final int spanX;
        public final int spanY;

        Size(int flag, int spanX, int spanY) {
            this.flag = flag;
            this.spanX = spanX;
            this.spanY = spanY;
        }
    }

    public static final class Slot {
        public final Size size;
        public final int cellX;
        public final int cellY;
        public final Rect rect = new Rect();

        Slot(Size size, int cellX, int cellY) {
            this.size = size;
            this.cellX = cellX;
            this.cellY = cellY;
        }
    }

    public static final class PageSpec {
        public final int type;
        public final List<Slot> slots;

        PageSpec(int type, List<Slot> slots) {
            this.type = type;
            this.slots = slots;
        }
    }

    private static Slot s(Size size, int x, int y) {
        return new Slot(size, x, y);
    }

    /**
     * Presets of DashboardGrid.createByType(). Types 1,2,3,4,6,7,13,16,20,23,24 are
     * implemented; type 22 (curtain) is simplified to its full-screen background plus
     * the two medium rows.
     */
    public static PageSpec layout(int type) {
        List<Slot> raw = new ArrayList<>();
        switch (type) {
            case 2:
                raw.add(s(Size.SMALL, 0, 0));
                raw.add(s(Size.LARGE, 0, 2));
                raw.add(s(Size.MEDIUM, 0, 10));
                break;
            case 3:
                raw.add(s(Size.MEDIUM, 0, 6));
                raw.add(s(Size.SMALL, 0, 0));
                raw.add(s(Size.SMALL, 0, 2));
                raw.add(s(Size.SMALL, 0, 4));
                raw.add(s(Size.SMALL, 0, 9));
                break;
            case 4:
                raw.add(s(Size.SMALL, 0, 0));
                raw.add(s(Size.MEDIUM, 0, 2));
                raw.add(s(Size.LARGE, 0, 5));
                break;
            case 6:
                raw.add(s(Size.EXTRA_LARGE, 0, 0));
                raw.add(s(Size.SMALL, 0, 12));
                break;
            case 7:
                raw.add(s(Size.MEDIUM, 0, 0));
                raw.add(s(Size.MEDIUM, 0, 3));
                raw.add(s(Size.MEDIUM, 0, 6));
                raw.add(s(Size.MEDIUM, 0, 9));
                break;
            case 13:
                raw.add(s(Size.SMALL, 0, 0));
                raw.add(s(Size.EXTRA_LARGE, 0, 2));
                break;
            case 16:
                raw.add(s(Size.MEDIUM, 0, 0));
                raw.add(s(Size.SMALL, 0, 3));
                raw.add(s(Size.SMALL, 0, 5));
                raw.add(s(Size.SMALL, 0, 7));
                raw.add(s(Size.SMALL, 0, 9));
                break;
            case 20:
                raw.add(s(Size.FULL_SCREEN, 0, 0));
                break;
            case 22:
                raw.add(s(Size.FULL_SCREEN, 0, 0));
                raw.add(s(Size.MEDIUM, 0, 0));
                raw.add(s(Size.MEDIUM, 0, 11));
                break;
            case 23:
                raw.add(s(Size.MEDIUM, 0, 0));
                raw.add(s(Size.LARGE, 0, 3));
                raw.add(s(Size.SMALL, 0, 11));
                break;
            case 24:
                raw.add(s(Size.LARGE_PLUS, 0, 2));
                raw.add(s(Size.SMALL, 0, 0));
                raw.add(s(Size.SMALL, 0, 11));
                break;
            case 1:
            default:
                raw.add(s(Size.LARGE, 0, 0));
                raw.add(s(Size.MEDIUM, 0, 8));
                raw.add(s(Size.SMALL, 0, 11));
                break;
        }
        compute(raw);
        return new PageSpec(type, raw);
    }

    private static void compute(List<Slot> slots) {
        List<Slot> sorted = new ArrayList<>(slots);
        Collections.sort(sorted, new Comparator<Slot>() {
            @Override
            public int compare(Slot a, Slot b) {
                if (a.cellY != b.cellY) {
                    return a.cellY - b.cellY;
                }
                return a.cellX - b.cellX;
            }
        });

        // Same row accounting as DashboardGrid.rowCount(): one height per distinct row start.
        int totalCells = 0;
        int rowCount = 0;
        int prevTop = Integer.MIN_VALUE;
        for (Slot slot : sorted) {
            if (slot.size == Size.FULL_SCREEN) {
                if (sorted.size() == 1) {
                    totalCells += Size.FULL_SCREEN.spanY;
                    rowCount = 1;
                }
                continue;
            }
            if (slot.cellY != prevTop) {
                totalCells += slot.size.spanY;
                rowCount++;
                prevTop = slot.cellY;
            }
        }
        int gaps = Math.max(0, rowCount - 1);
        float cellHeight = (HEIGHT - PAD_TOP - PAD_BOTTOM - (float) V_GAP * gaps) / (float) totalCells;
        float cellWidthThreeInRow = ((WIDTH - PAD_LEFT - PAD_RIGHT) - H_GAP_THREE * 2) / 6f;
        float cellWidthTwoInRow = ((WIDTH - PAD_LEFT - PAD_RIGHT) - H_GAP_TWO) / 6f;

        int prevRow = -1;
        int prevCol = 0;
        int verticalShift = 0;
        int horizontalShift = 0;
        for (Slot slot : sorted) {
            if (slot.size == Size.FULL_SCREEN) {
                slot.rect.set(0, 0, WIDTH, HEIGHT);
                prevRow = slot.cellY;
                prevCol = slot.cellX;
                continue;
            }
            if (slot.cellY != prevRow) {
                if (prevRow != -1) {
                    verticalShift += V_GAP;
                }
                prevCol = 0;
                horizontalShift = 0;
            }
            if (slot.cellX != prevCol) {
                horizontalShift += slot.size.spanX == 2 ? H_GAP_THREE : H_GAP_TWO;
            }
            float cw;
            if (slot.size.spanX == 2) {
                cw = cellWidthThreeInRow;
            } else if (slot.size.spanX == 3) {
                cw = cellWidthTwoInRow;
            } else {
                cw = CELL_WIDTH;
            }
            int left = (int) (PAD_LEFT + slot.cellX * cw + horizontalShift);
            int top = (int) (PAD_TOP + slot.cellY * cellHeight + verticalShift);
            int right = (int) (PAD_LEFT + (slot.cellX + slot.size.spanX) * cw + horizontalShift);
            int bottom = (int) (PAD_TOP + (slot.cellY + slot.size.spanY) * cellHeight + verticalShift);
            slot.rect.set(left, top, right, bottom);
            prevRow = slot.cellY;
            prevCol = slot.cellX;
        }
    }
}

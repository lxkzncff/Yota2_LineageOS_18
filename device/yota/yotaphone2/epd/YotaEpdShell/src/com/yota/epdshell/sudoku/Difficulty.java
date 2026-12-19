package com.yota.epdshell.sudoku;

/** Difficulty presets copied from the stock Sudoku generator. */
public enum Difficulty {
    EASY(1, 7, 0, 2),
    NORMAL(2, 3, 1, 2),
    HARD(3, 0, 2, 2);

    private final int id;
    private final int shownCellCount;
    private final int backTracingCount;
    private final int heuristicsCount;

    Difficulty(int id, int shownCellCount, int backTracingCount, int heuristicsCount) {
        this.id = id;
        this.shownCellCount = shownCellCount;
        this.backTracingCount = backTracingCount;
        this.heuristicsCount = heuristicsCount;
    }

    public int getId() {
        return id;
    }

    public int getShownCellCount() {
        return shownCellCount;
    }

    public int getBackTracingCount() {
        return backTracingCount;
    }

    public int getHeuristicsCount() {
        return heuristicsCount;
    }
}

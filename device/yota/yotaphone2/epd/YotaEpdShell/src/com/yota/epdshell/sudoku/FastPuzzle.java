package com.yota.epdshell.sudoku;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Instant Sudoku puzzle generator. It starts from a solved grid, applies only
 * validity-preserving transformations, then hides cells. It does not check for
 * solution uniqueness, but every produced grid has at least the original
 * solution available.
 */
public final class FastPuzzle {
    private static final byte[][] BASE = {
            {8, 1, 2, 7, 5, 3, 6, 4, 9},
            {9, 4, 3, 6, 8, 2, 1, 7, 5},
            {6, 7, 5, 4, 9, 1, 2, 8, 3},
            {1, 5, 4, 2, 3, 7, 8, 9, 6},
            {3, 6, 9, 8, 4, 5, 7, 2, 1},
            {2, 8, 7, 1, 6, 9, 5, 3, 4},
            {5, 2, 1, 9, 7, 4, 3, 6, 8},
            {4, 3, 8, 5, 2, 6, 9, 1, 7},
            {7, 9, 6, 3, 1, 8, 4, 5, 2}
    };

    private FastPuzzle() {
    }

    public static List<GameCellBean> generate(Difficulty difficulty, Random random) {
        byte[][] m = new byte[9][9];
        for (int i = 0; i < 9; i++) {
            m[i] = Arrays.copyOf(BASE[i], 9);
        }

        // Shuffle rows inside each band, then shuffle bands.
        for (int band = 0; band < 3; band++) {
            shuffleRows(m, band * 3, random);
        }
        shuffleBands(m, random);
        for (int stack = 0; stack < 3; stack++) {
            shuffleColumns(m, stack * 3, random);
        }
        shuffleStacks(m, random);
        if (random.nextBoolean()) {
            transpose(m);
        }

        // Random digit permutation.
        byte[] digits = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        for (int i = 8; i > 0; i--) {
            int j = random.nextInt(i + 1);
            byte tmp = digits[i];
            digits[i] = digits[j];
            digits[j] = tmp;
        }
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if (m[r][c] > 0) {
                    m[r][c] = digits[m[r][c] - 1];
                }
            }
        }

        int clues = difficulty == Difficulty.EASY ? 38
                : difficulty == Difficulty.NORMAL ? 32 : 27;
        int hide = 81 - clues;
        List<Integer> cells = new ArrayList<>();
        for (int i = 0; i < 81; i++) {
            cells.add(i);
        }
        for (int i = 0; i < hide; i++) {
            int pick = i + random.nextInt(81 - i);
            Integer tmp = cells.get(i);
            cells.set(i, cells.get(pick));
            cells.set(pick, tmp);
            int cell = cells.get(i);
            m[cell / 9][cell % 9] = 0;
        }

        List<GameCellBean> result = new ArrayList<>();
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                GameCellBean bean = new GameCellBean();
                bean.setValue(m[r][c]);
                bean.setPredefine(m[r][c] > 0);
                bean.setId(r * 9 + c);
                result.add(bean);
            }
        }
        return result;
    }

    private static void shuffleRows(byte[][] m, int start, Random random) {
        for (int i = 2; i > 0; i--) {
            int j = random.nextInt(i + 1);
            byte[] tmp = m[start + i];
            m[start + i] = m[start + j];
            m[start + j] = tmp;
        }
    }

    private static void shuffleBands(byte[][] m, Random random) {
        byte[][] tmp = new byte[9][];
        int[] order = {0, 1, 2};
        for (int i = 2; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int t = order[i];
            order[i] = order[j];
            order[j] = t;
        }
        for (int b = 0; b < 3; b++) {
            for (int r = 0; r < 3; r++) {
                tmp[b * 3 + r] = m[order[b] * 3 + r];
            }
        }
        System.arraycopy(tmp, 0, m, 0, 9);
    }

    private static void shuffleColumns(byte[][] m, int start, Random random) {
        for (int i = 2; i > 0; i--) {
            int j = random.nextInt(i + 1);
            for (int r = 0; r < 9; r++) {
                byte tmp = m[r][start + i];
                m[r][start + i] = m[r][start + j];
                m[r][start + j] = tmp;
            }
        }
    }

    private static void shuffleStacks(byte[][] m, Random random) {
        int[] order = {0, 1, 2};
        for (int i = 2; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int t = order[i];
            order[i] = order[j];
            order[j] = t;
        }
        byte[][] tmp = new byte[9][9];
        for (int s = 0; s < 3; s++) {
            for (int c = 0; c < 3; c++) {
                for (int r = 0; r < 9; r++) {
                    tmp[r][s * 3 + c] = m[r][order[s] * 3 + c];
                }
            }
        }
        System.arraycopy(tmp, 0, m, 0, 9);
    }

    private static void transpose(byte[][] m) {
        for (int r = 0; r < 9; r++) {
            for (int c = r + 1; c < 9; c++) {
                byte tmp = m[r][c];
                m[r][c] = m[c][r];
                m[c][r] = tmp;
            }
        }
    }
}

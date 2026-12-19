package com.yota.epdshell.sudoku;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
/* loaded from: classes.dex */
public class Generator {
    private static final byte[][] mBasicMatrix = {new byte[]{8, 1, 2, 7, 5, 3, 6, 4, 9}, new byte[]{9, 4, 3, 6, 8, 2, 1, 7, 5}, new byte[]{6, 7, 5, 4, 9, 1, 2, 8, 3}, new byte[]{1, 5, 4, 2, 3, 7, 8, 9, 6}, new byte[]{3, 6, 9, 8, 4, 5, 7, 2, 1}, new byte[]{2, 8, 7, 1, 6, 9, 5, 3, 4}, new byte[]{5, 2, 1, 9, 7, 4, 3, 6, 8}, new byte[]{4, 3, 8, 5, 2, 6, 9, 1, 7}, new byte[]{7, 9, 6, 3, 1, 8, 4, 5, 2}};
    private byte[][] mMatrix = (byte[][]) Array.newInstance(Byte.TYPE, 9, 9);

    public Generator(Difficulty difficulty) {
        for (byte i = 0; i < 9; i = (byte) (i + 1)) {
            for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                this.mMatrix[i][j] = mBasicMatrix[i][j];
            }
        }
        mixing();
        hiding(difficulty);
    }

    private void mixing() {
        for (byte i = 1; i < rand(20, 100); i = (byte) (i + 1)) {
            randomOperation();
        }
    }

    private void hidingByCellCount(Difficulty difficulty) {
        int j = rand(0, 80);
        for (byte i = 0; i < 1; i = (byte) (i + 1)) {
            while (this.mMatrix[j / 9][j % 9] == 0) {
                j = rand(0, 80);
            }
            this.mMatrix[j / 9][j % 9] = 0;
        }
    }

    private void hiding(Difficulty difficulty) {
        int j = rand(0, 80);
        HashSet<Integer> set = new HashSet<>();
        for (int i = 0; i < difficulty.getShownCellCount(); i++) {
            while (set.contains(Integer.valueOf(j))) {
                j = rand(0, 80);
            }
            set.add(Integer.valueOf(j));
        }
        while (set.size() < 81) {
            while (set.contains(Integer.valueOf(j))) {
                j = rand(0, 80);
            }
            set.add(Integer.valueOf(j));
            byte tmp = this.mMatrix[j / 9][j % 9];
            this.mMatrix[j / 9][j % 9] = 0;
            if (new Solver(this.mMatrix).getSolvesCount(difficulty.getBackTracingCount()) < 1) {
                this.mMatrix[j / 9][j % 9] = tmp;
            }
        }
    }

    private GameCellBean[][] asArray() {
        GameCellBean[][] beanMatrix = (GameCellBean[][]) Array.newInstance(GameCellBean.class, 9, 9);
        for (int i = 0; i < 9; i++) {
            for (int j = 0; j < 9; j++) {
                beanMatrix[i][j] = new GameCellBean();
                beanMatrix[i][j].setValue(this.mMatrix[i][j]);
                beanMatrix[i][j].setPredefine(this.mMatrix[i][j] > 0);
                beanMatrix[i][j].setId((i * 9) + j);
            }
        }
        return beanMatrix;
    }

    public ArrayList<GameCellBean> asList() {
        ArrayList<GameCellBean> result = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            result.addAll(Arrays.asList(asArray()[i]));
        }
        return result;
    }

    private void transposing() {
        for (byte i = 1; i < 9; i = (byte) (i + 1)) {
            for (byte j = 0; j < i; j = (byte) (j + 1)) {
                swap(i, j, j, i);
            }
        }
    }

    private void swap(byte x0, byte y0, byte x1, byte y1) {
        byte tmp = this.mMatrix[x0][y0];
        this.mMatrix[x0][y0] = this.mMatrix[x1][y1];
        this.mMatrix[x1][y1] = tmp;
    }

    private void swap_raw(int first_raw, int second_raw) {
        byte[] tmp = this.mMatrix[first_raw];
        this.mMatrix[first_raw] = this.mMatrix[second_raw];
        this.mMatrix[second_raw] = tmp;
    }

    private void random_swap_raw() {
        int raw_number = rand(0, 2);
        int exclude_number = rand(0, 2);
        int first_number = (raw_number * 3) + ((exclude_number + 1) % 3);
        int second_number = (raw_number * 3) + ((exclude_number + 2) % 3);
        swap_raw(first_number, second_number);
    }

    private void random_swap_block() {
        int exclude_block = rand(0, 2);
        int first_block = (exclude_block + 1) % 3;
        int second_block = (exclude_block + 2) % 3;
        for (int i = 0; i < 3; i++) {
            swap_raw((first_block * 3) + i, (second_block * 3) + i);
        }
    }

    private void randomOperation() {
        switch (rand(0, 2)) {
            case 0:
                random_swap_block();
                return;
            case 1:
                random_swap_raw();
                return;
            case 2:
                transposing();
                return;
            default:
                return;
        }
    }

    private static int rand(int start, int end) {
        return ((int) (Math.random() * ((end - start) + 1))) + start;
    }
}

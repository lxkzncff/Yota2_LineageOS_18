package com.yota.epdshell.sudoku;

import android.graphics.Point;
import java.lang.reflect.Array;
import java.util.Iterator;
/* loaded from: classes.dex */
public class Solver {
    private int valueCount = 0;
    private Heuristic checkPredictions = new Heuristic() { // from class: com.yotadevices.yotaphone2.sudoku.generator.Solver.1
        @Override // com.yotadevices.yotaphone2.sudoku.generator.Heuristic
        public boolean process() {
            boolean hasWritten = false;
            for (byte i = 0; i < 9; i = (byte) (i + 1)) {
                for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                    if (Solver.this.matrix[i][j].value() == 0 && Solver.this.checkPrediction(i, j)) {
                        hasWritten = true;
                    }
                }
            }
            return hasWritten;
        }
    };
    private Heuristic checkSinglePredictions = new Heuristic() { // from class: com.yotadevices.yotaphone2.sudoku.generator.Solver.2
        @Override // com.yotadevices.yotaphone2.sudoku.generator.Heuristic
        public boolean process() {
            boolean hasWritten = false;
            for (byte i = 0; i < 9; i = (byte) (i + 1)) {
                SingleValueList columnPredictions = new SingleValueList();
                SingleValueList rawPredictions = new SingleValueList();
                SingleValueList blockPredictions = new SingleValueList();
                for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                    columnPredictions.addAll(Solver.this.matrix[i][j].getPredictions());
                    rawPredictions.addAll(Solver.this.matrix[j][i].getPredictions());
                    blockPredictions.addAll(Solver.this.matrix[(j % 3) + ((i % 3) * 3)][(j / 3) + ((i / 3) * 3)].getPredictions());
                }
                for (int j2 = 0; j2 < 9; j2++) {
                    Iterator<Integer> it = columnPredictions.iterator();
                    while (true) {
                        if (!it.hasNext()) {
                            break;
                        }
                        int k = it.next().intValue();
                        if (Solver.this.matrix[i][j2].hasPrediction(k)) {
                            Solver.this.writeValue(i, j2, (byte) k);
                            hasWritten = true;
                            break;
                        }
                    }
                    Iterator<Integer> it2 = rawPredictions.iterator();
                    while (true) {
                        if (!it2.hasNext()) {
                            break;
                        }
                        int k2 = it2.next().intValue();
                        if (Solver.this.matrix[j2][i].hasPrediction(k2)) {
                            Solver.this.writeValue(j2, i, (byte) k2);
                            hasWritten = true;
                            break;
                        }
                    }
                    Iterator<Integer> it3 = blockPredictions.iterator();
                    while (true) {
                        if (it3.hasNext()) {
                            int k3 = it3.next().intValue();
                            if (Solver.this.matrix[(j2 % 3) + ((i % 3) * 3)][(j2 / 3) + ((i / 3) * 3)].hasPrediction(k3)) {
                                Solver.this.writeValue((j2 % 3) + ((i % 3) * 3), (j2 / 3) + ((i / 3) * 3), (byte) k3);
                                hasWritten = true;
                                break;
                            }
                        }
                    }
                }
            }
            return hasWritten;
        }
    };
    private SolverCell[][] matrix = (SolverCell[][]) Array.newInstance(SolverCell.class, 9, 9);

    public Solver(byte[][] matrixToCopy) {
        for (byte i = 0; i < 9; i = (byte) (i + 1)) {
            for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                this.matrix[i][j] = new SolverCell(matrixToCopy[i][j]);
                if (this.matrix[i][j].value() > 0) {
                    this.valueCount++;
                }
            }
        }
    }

    public int getSolvesCount(int backTrackingCount) {
        int result = 0;
        while (true) {
            if (!this.checkPredictions.process() && !this.checkSinglePredictions.process()) {
                break;
            }
        }
        if (this.valueCount == 81) {
            int result2 = 0 + 1;
            return result2;
        } else if (backTrackingCount <= 0) {
            return 0;
        } else {
            int minSize = 10;
            Point position = new Point();
            for (byte i = 0; i < 9; i = (byte) (i + 1)) {
                for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                    if (!this.matrix[i][j].getPredictions().isEmpty() && this.matrix[i][j].getPredictions().size() < minSize) {
                        minSize = this.matrix[i][j].getPredictions().size();
                        position.x = i;
                        position.y = j;
                        if (minSize == 2) {
                            break;
                        }
                    }
                }
                if (minSize == 2) {
                    break;
                }
            }
            if (minSize >= 10) {
                return 0;
            }
            Iterator<Integer> it = this.matrix[position.x][position.y].getPredictions().iterator();
            while (it.hasNext()) {
                int i2 = it.next().intValue();
                result += new Solver(getNewMatrix(position, (byte) i2)).getSolvesCount(backTrackingCount - 1);
            }
            return result;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public boolean checkPrediction(int x, int y) {
        for (byte i = 0; i < 9; i = (byte) (i + 1)) {
            this.matrix[x][y].removePrediction(this.matrix[i][y].value());
            this.matrix[x][y].removePrediction(this.matrix[x][i].value());
            this.matrix[x][y].removePrediction(this.matrix[(i % 3) + ((x / 3) * 3)][(i / 3) + ((y / 3) * 3)].value());
        }
        if (this.matrix[x][y].getPredictions().size() == 1) {
            writeValue(x, y, (byte) ((Integer) this.matrix[x][y].getPredictions().toArray()[0]).intValue());
            return true;
        }
        return false;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void writeValue(int x, int y, byte value) {
        this.matrix[x][y].setValue(value);
        this.valueCount++;
        for (byte i = 0; i < 9; i = (byte) (i + 1)) {
            this.matrix[i][y].removePrediction(value);
            this.matrix[x][i].removePrediction(value);
            this.matrix[(i % 3) + ((x / 3) * 3)][(i / 3) + ((y / 3) * 3)].removePrediction(value);
        }
    }

    private byte[][] getNewMatrix(Point position, byte value) {
        byte[][] newMatrix = (byte[][]) Array.newInstance(Byte.TYPE, 9, 9);
        for (byte i = 0; i < 9; i = (byte) (i + 1)) {
            for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                newMatrix[i][j] = this.matrix[i][j].value();
            }
        }
        newMatrix[position.x][position.y] = value;
        return newMatrix;
    }

    public void show() {
        for (byte i = 0; i < 9; i = (byte) (i + 1)) {
            for (byte j = 0; j < 9; j = (byte) (j + 1)) {
                System.out.print(((int) this.matrix[i][j].value()) + " ");
            }
            System.out.println();
        }
        System.out.println();
    }
}

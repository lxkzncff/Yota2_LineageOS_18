package com.yota.epdshell.sudoku;

import java.util.Arrays;
import java.util.HashSet;
/* loaded from: classes.dex */
public class SolverCell {
    private HashSet<Integer> predictionSet;
    private byte value;

    public SolverCell(byte value) {
        this.value = value;
        if (value == 0) {
            this.predictionSet = new HashSet<>(Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8, 9));
        } else {
            this.predictionSet = new HashSet<>();
        }
    }

    public void removePrediction(HashSet<Integer> predictions) {
        this.predictionSet.removeAll(predictions);
    }

    public void removePrediction(int prediction) {
        this.predictionSet.remove(Integer.valueOf(prediction));
    }

    public HashSet<Integer> getPredictions() {
        return this.predictionSet;
    }

    public boolean hasPrediction(int prediction) {
        return this.predictionSet.contains(Integer.valueOf(prediction));
    }

    public byte value() {
        return this.value;
    }

    public void setValue(byte value) {
        this.value = value;
        this.predictionSet.clear();
    }
}

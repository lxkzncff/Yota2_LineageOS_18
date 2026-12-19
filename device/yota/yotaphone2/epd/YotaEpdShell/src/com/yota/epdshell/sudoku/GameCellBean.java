package com.yota.epdshell.sudoku;

import java.io.Serializable;
/* loaded from: classes.dex */
public class GameCellBean implements Serializable {
    public static final String DB_ID = "id";
    public static final String DB_INCORRECT_COUNT = "incorrectCount";
    public static final String DB_IS_HYPOTESIS = "isHypotesis";
    public static final String DB_IS_PREDEFINE = "isPredefine";
    public static final String DB_VALUE = "value";
    private static final long serialVersionUID = 2815030964720886402L;
    private int id;
    private boolean isHypotesis = false;
    private boolean isPredefine = false;
    private int incorrectCount = 0;
    private byte value = 0;

    public boolean getHypotesis() {
        return this.isHypotesis;
    }

    public void setHypotesis(boolean isHypotesis) {
        this.isHypotesis = isHypotesis;
    }

    public boolean getPredefine() {
        return this.isPredefine;
    }

    public void setPredefine(boolean isPredefine) {
        this.isPredefine = isPredefine;
    }

    public int getIncorrectCount() {
        return this.incorrectCount;
    }

    public void setIncorrectCount(int incorrectCount) {
        this.incorrectCount = incorrectCount;
    }

    public int getId() {
        return this.id - 1;
    }

    public void setId(int id) {
        this.id = id + 1;
    }

    public byte getValue() {
        return this.value;
    }

    public void setValue(byte value) {
        this.value = value;
    }

    public boolean isIncorrect() {
        return this.incorrectCount > 0;
    }

    public void addIncorrect() {
        this.incorrectCount++;
    }

    public void removeIncorrect() {
        this.incorrectCount--;
    }
}

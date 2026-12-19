package com.yota.epdshell.sudoku;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
/* loaded from: classes.dex */
public class SingleValueList extends ArrayList<Integer> {
    private static final long serialVersionUID = -2431350869591157189L;
    private HashSet<Integer> removeMask = new HashSet<>();

    @Override // java.util.ArrayList, java.util.AbstractList, java.util.AbstractCollection, java.util.Collection, java.util.List
    public boolean add(Integer arg0) {
        if (contains(arg0)) {
            this.removeMask.add(arg0);
            return super.remove(arg0);
        } else if (this.removeMask.contains(arg0)) {
            return false;
        } else {
            return super.add(arg0);
        }
    }

    @Override // java.util.ArrayList, java.util.AbstractCollection, java.util.Collection, java.util.List
    public boolean addAll(Collection<? extends Integer> arg0) {
        for (Integer i : arg0) {
            add(i);
        }
        return true;
    }

    @Override // java.util.ArrayList, java.util.AbstractList, java.util.AbstractCollection, java.util.Collection, java.util.List
    public void clear() {
        this.removeMask.clear();
        super.clear();
    }
}

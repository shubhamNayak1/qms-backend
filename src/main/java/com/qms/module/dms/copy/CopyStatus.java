package com.qms.module.dms.copy;

public enum CopyStatus {
    ISSUED("In use"),
    /** Must leave use; waiting for its return or destruction. */
    RECALLED("Recalled"),
    RETURNED("Returned"), DESTROYED("Destroyed"), LOST("Lost"), VOID("Void");

    private final String label;

    CopyStatus(String label) { this.label = label; }

    public String  label() { return label; }
    public boolean open()  { return this == ISSUED || this == RECALLED; }
}

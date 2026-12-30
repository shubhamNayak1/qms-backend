package com.qms.module.dms.enums;

/** Copies that are issued one by one. An uncontrolled copy is what an ordinary download gives. */
public enum DocumentCopyType {
    CONTROLLED("Controlled copy", "CC"),
    REFERENCE("Reference copy", "RC"),
    DISPLAY("Display copy", "DC"),
    /** A tracked print of the approved original. */
    MASTER("Master copy", "MC"),
    /** Compared with the original by a person who signs for it. */
    CERTIFIED("Certified true copy", "TC");

    private final String label, prefix;

    DocumentCopyType(String label, String prefix) { this.label = label; this.prefix = prefix; }

    public String label()  { return label; }
    public String prefix() { return prefix; }
}

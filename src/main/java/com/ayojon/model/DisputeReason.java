package com.ayojon.model;

import java.util.Optional;

/**
 * F14 (Nora): the reasons a user can choose in the report form.
 * To add a reason, add a line here and an <option> in index.html.
 */
public enum DisputeReason {
    SPAM("Spam or duplicate listing"),
    COUNTERFEIT("Counterfeit or fake listing"),
    INACCURATE_VENUE("Inaccurate venue details"),
    MISLEADING("Misleading information"),
    SAFETY("Safety concern"),
    OTHER("Other");

    private final String label;

    DisputeReason(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The reason for a form code such as "SPAM", ignoring case and surrounding spaces; empty if unknown. */
    public static Optional<DisputeReason> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String wanted = code.trim();
        for (DisputeReason reason : values()) {
            if (reason.name().equalsIgnoreCase(wanted)) {
                return Optional.of(reason);
            }
        }
        return Optional.empty();
    }
}

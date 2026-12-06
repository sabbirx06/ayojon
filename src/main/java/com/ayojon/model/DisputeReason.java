package com.ayojon.model;

import java.util.Optional;

/**
 * F3 (Nora): the fixed reasons a user can pick when reporting a listing. The report form sends the
 * code; dispute_report.reason_category stores the label, which is what the admin's Dispute Reports
 * table shows as-is. Adding a reason means adding a line here and an option in index.html.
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
        if (code == null) return Optional.empty();
        String wanted = code.trim();
        for (DisputeReason reason : values()) {
            if (reason.name().equalsIgnoreCase(wanted)) return Optional.of(reason);
        }
        return Optional.empty();
    }
}

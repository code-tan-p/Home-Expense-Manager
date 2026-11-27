package com.homeexpense.model.finance;

/** Settlement rounding of the net payable to whole rupees (REQUIREMENTS.md section 10). EXACT is the default. */
public enum SettlementRounding {
    EXACT("Exact amount (no rounding)"),
    UP("Round up to the next rupee"),
    DOWN("Round down to the rupee"),
    NEAREST("Round to the nearest rupee");

    private final String label;

    SettlementRounding(String label) {
        this.label = label;
    }

    /** The plain description shown in the rounding choice. */
    public String getLabel() {
        return label;
    }
}

package com.homeexpense.model.finance;

/** How a payment was made (D12). Stored by name; the label is only for the screens. */
public enum PaymentMethod {
    CASH("Cash"),
    UPI("UPI"),
    BANK_TRANSFER("Bank transfer"),
    OTHER("Other");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    /** The plain name shown to the user, for example "Bank transfer". */
    public String getLabel() {
        return label;
    }
}

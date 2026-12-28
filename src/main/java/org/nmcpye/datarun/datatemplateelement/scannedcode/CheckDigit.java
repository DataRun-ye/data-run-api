package org.nmcpye.datarun.datatemplateelement.scannedcode;

/**
 * GS1's modulo-10 check digit, the last digit of a GTIN and of an SSCC (GS1 General Specifications, "Standard check
 * digit calculations").
 */
public final class CheckDigit {

    private CheckDigit() {
    }

    /**
     * The check digit of {@code digits}, the digits before it.
     *
     * @param digits ASCII digits only
     */
    public static int of(CharSequence digits) {
        int sum = 0;
        int weight = 3;
        for (int i = digits.length() - 1; i >= 0; i--) {
            sum += (digits.charAt(i) - '0') * weight;
            weight = 4 - weight;
        }
        return (10 - sum % 10) % 10;
    }

    /**
     * Whether the last of {@code digits} is the check digit of the others.
     *
     * @param digits ASCII digits only, at least two
     */
    public static boolean holds(CharSequence digits) {
        int last = digits.length() - 1;
        return digits.charAt(last) - '0' == of(digits.subSequence(0, last));
    }

    /** Whether {@code text} is ASCII digits only, at least one. */
    public static boolean isDigits(CharSequence text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}

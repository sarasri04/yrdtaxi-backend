package com.yrdtaxi.util;

import java.util.List;

/** Indian mobile numbers, stored everywhere as exactly 10 digits. */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /**
     * "98765 43210", "+91 98765-43210", "919876543210", "09876543210" → "9876543210".
     * Returns null when it is not a valid 10-digit Indian mobile number.
     */
    public static String normalize(String raw) {
        if (raw == null) return null;

        String digits = raw.replaceAll("\\D", "");

        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        else if (digits.length() == 11 && digits.startsWith("0")) digits = digits.substring(1);

        return digits.matches("[6-9]\\d{9}") ? digits : null;
    }

    /** Ways the same number may already be stored in old bookings (before normalizing). */
    public static List<String> storedVariants(String tenDigits) {
        return List.of(tenDigits, "91" + tenDigits, "+91" + tenDigits, "0" + tenDigits, "+91 " + tenDigits);
    }

    /** True when both are the same mobile number, however they were typed. */
    public static boolean same(String a, String b) {
        String na = normalize(a);
        return na != null && na.equals(normalize(b));
    }

    /** "ravi@gmail.com" → "ra***@gmail.com" (shown to people who only typed a phone number). */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) return null;
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        String local = email.substring(0, at);
        String keep = local.length() <= 2 ? local.substring(0, 1) : local.substring(0, 2);
        return keep + "***" + email.substring(at);
    }
}

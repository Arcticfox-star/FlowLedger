package dev.flowledger;

public final class Amount {
    public static String press(String value, char key) {
        if (key == '⌫') return value.isEmpty() ? "" : value.substring(0, value.length()-1);
        if (key == '.' && value.isEmpty()) return "0.";
        if (key >= '0' && key <= '9' && value.equals("0")) return String.valueOf(key);
        String next = value + key;
        return next.matches("[0-9]{1,8}([.][0-9]{0,2})?") ? next : value;
    }

    public static long parse(String value, boolean income) {
        if (!value.matches("[0-9]{1,8}([.][0-9]{1,2})?")) return 0;
        long cents = new java.math.BigDecimal(value).movePointRight(2).longValueExact();
        return income ? -cents : cents;
    }
}

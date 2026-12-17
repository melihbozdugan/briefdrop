package com.example.briefdrop.conversion;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Shared numeric-cell parser for XLSX output.
 *
 * <p>Recognises plain numbers, Turkish ({@code 12.500,00}) and US
 * ({@code 12,500.00}) formatting as well as amounts carrying a currency
 * prefix/suffix ({@code $1,250.00}, {@code 20.000,00 TL}). Dates, phone
 * numbers, IBANs, alphanumeric codes and leading-zero codes are rejected so
 * they stay text cells.</p>
 */
final class NumericValueParser {

    record ParsedNumber(BigDecimal value, String format) {
    }

    private record NumberParse(BigDecimal value, boolean hasFraction) {
    }

    private static final Pattern PLAIN_NUMBER = Pattern.compile("^-?\\d(?:[\\d.,]*\\d)?$");
    private static final List<String> CURRENCY_TOKENS = List.of(
        "TRY", "USD", "EUR", "GBP", "TL", "₺", "$", "€", "£");
    private static final int MAX_SIGNIFICANT_DIGITS = 15;

    private NumericValueParser() {
    }

    static ParsedNumber parse(String raw) {
        if (raw == null) {
            return null;
        }
        String remaining = raw.trim();
        if (remaining.isEmpty()) {
            return null;
        }

        String prefix = null;
        boolean spaceAfterPrefix = false;
        for (String token : CURRENCY_TOKENS) {
            if (remaining.length() > token.length() && startsWithToken(remaining, token)) {
                prefix = remaining.substring(0, token.length());
                String after = remaining.substring(token.length());
                spaceAfterPrefix = !after.isEmpty() && Character.isWhitespace(after.charAt(0));
                remaining = after.trim();
                break;
            }
        }

        String suffix = null;
        boolean spaceBeforeSuffix = false;
        for (String token : CURRENCY_TOKENS) {
            if (remaining.length() > token.length() && endsWithToken(remaining, token)) {
                suffix = remaining.substring(remaining.length() - token.length());
                String before = remaining.substring(0, remaining.length() - token.length());
                spaceBeforeSuffix = !before.isEmpty() && Character.isWhitespace(before.charAt(before.length() - 1));
                remaining = before.trim();
                break;
            }
        }

        if (!PLAIN_NUMBER.matcher(remaining).matches()) {
            return null;
        }
        NumberParse parsed = parseCore(remaining);
        if (parsed == null) {
            return null;
        }
        String format = buildFormat(parsed.hasFraction(), prefix, spaceAfterPrefix, suffix, spaceBeforeSuffix);
        return new ParsedNumber(parsed.value(), format);
    }

    private static NumberParse parseCore(String core) {
        boolean negative = core.startsWith("-");
        String unsigned = negative ? core.substring(1) : core;
        if (unsigned.isEmpty()) {
            return null;
        }
        // Leading-zero codes such as 00123 or phone numbers such as 05551234567 stay text.
        if (unsigned.length() > 1 && unsigned.charAt(0) == '0' && Character.isDigit(unsigned.charAt(1))) {
            return null;
        }

        int lastDot = unsigned.lastIndexOf('.');
        int lastComma = unsigned.lastIndexOf(',');
        String digits;
        boolean hasFraction = false;

        if (lastDot >= 0 && lastComma >= 0) {
            char decimalSep = lastDot > lastComma ? '.' : ',';
            char groupSep = decimalSep == '.' ? ',' : '.';
            int decimalPos = unsigned.lastIndexOf(decimalSep);
            if (unsigned.indexOf(decimalSep) != decimalPos) {
                return null;
            }
            String intPart = unsigned.substring(0, decimalPos);
            String fracPart = unsigned.substring(decimalPos + 1);
            if (fracPart.isEmpty() || fracPart.length() > 4 || !allDigits(fracPart)) {
                return null;
            }
            if (!validGroupedInteger(intPart, groupSep)) {
                return null;
            }
            digits = intPart.replace(String.valueOf(groupSep), "") + "." + fracPart;
            hasFraction = true;
        } else if (lastDot >= 0 || lastComma >= 0) {
            char sep = lastDot >= 0 ? '.' : ',';
            int count = 0;
            for (int i = 0; i < unsigned.length(); i++) {
                if (unsigned.charAt(i) == sep) {
                    count++;
                }
            }
            if (count >= 2) {
                if (!validGroupedInteger(unsigned, sep)) {
                    return null;
                }
                digits = unsigned.replace(String.valueOf(sep), "");
            } else {
                int pos = unsigned.indexOf(sep);
                String intPart = unsigned.substring(0, pos);
                String fracPart = unsigned.substring(pos + 1);
                if (intPart.isEmpty() || fracPart.isEmpty() || !allDigits(intPart) || !allDigits(fracPart)) {
                    return null;
                }
                // A single separator followed by three digits (and a non-zero
                // integer part) is thousands grouping: 1.250 -> 1250.
                boolean looksLikeThousands = fracPart.length() == 3
                    && intPart.length() <= 3
                    && !"0".equals(intPart);
                if (looksLikeThousands) {
                    digits = intPart + fracPart;
                } else {
                    if (fracPart.length() > 4) {
                        return null;
                    }
                    digits = intPart + "." + fracPart;
                    hasFraction = true;
                }
            }
        } else {
            if (!allDigits(unsigned)) {
                return null;
            }
            digits = unsigned;
        }

        int significantDigits = 0;
        for (int i = 0; i < digits.length(); i++) {
            if (Character.isDigit(digits.charAt(i))) {
                significantDigits++;
            }
        }
        if (significantDigits == 0 || significantDigits > MAX_SIGNIFICANT_DIGITS) {
            return null;
        }

        try {
            BigDecimal value = new BigDecimal(digits);
            if (negative) {
                value = value.negate();
            }
            return new NumberParse(value, hasFraction);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean validGroupedInteger(String value, char groupSep) {
        String[] groups = value.split(Pattern.quote(String.valueOf(groupSep)), -1);
        if (groups.length == 0) {
            return false;
        }
        for (int i = 0; i < groups.length; i++) {
            String group = groups[i];
            if (group.isEmpty() || !allDigits(group)) {
                return false;
            }
            if (i == 0) {
                if (group.length() > 3) {
                    return false;
                }
                if (group.length() > 1 && group.charAt(0) == '0') {
                    return false;
                }
            } else if (group.length() != 3) {
                return false;
            }
        }
        return true;
    }

    private static boolean allDigits(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsWithToken(String value, String token) {
        return value.regionMatches(true, 0, token, 0, token.length());
    }

    private static boolean endsWithToken(String value, String token) {
        return value.regionMatches(true, value.length() - token.length(), token, 0, token.length());
    }

    private static String buildFormat(boolean hasFraction, String prefix, boolean spaceAfterPrefix,
                                      String suffix, boolean spaceBeforeSuffix) {
        String base = hasFraction ? "#,##0.00" : "#,##0";
        StringBuilder format = new StringBuilder();
        if (prefix != null) {
            format.append(quoteLiteral(spaceAfterPrefix ? prefix + " " : prefix));
        }
        format.append(base);
        if (suffix != null) {
            format.append(quoteLiteral(spaceBeforeSuffix ? " " + suffix : suffix));
        }
        return format.toString();
    }

    private static String quoteLiteral(String literal) {
        return "\"" + literal.replace("\"", "\"\"") + "\"";
    }
}

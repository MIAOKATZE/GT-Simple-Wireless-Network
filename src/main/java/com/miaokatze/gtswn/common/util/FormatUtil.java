// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Locale;

/** 公共格式化工具类 */
public class FormatUtil {

    private static final BigDecimal METRIC_P_DIVISOR = BigDecimal.valueOf(1_000_000_000_000_000L);

    /** Editable scientific text must retain every digit: losing focus parses it back into the control value. */
    public static String formatEditableScientific(long value) {
        if (value > -10000L && value < 10000L) return Long.toString(value);
        String digits = Long.toString(value);
        int exponent = digits.length() - (value < 0 ? 2 : 1);
        return BigDecimal.valueOf(value)
            .movePointLeft(exponent)
            .stripTrailingZeros()
            .toPlainString() + "E"
            + exponent;
    }

    /** 测量记录类（MTE 与 HUD 共用） */
    public static class Measurement {

        /** 测量时的游戏 tick */
        public long tick;

        /** 测量值（无线电网能量） */
        public BigInteger value;

        /** 构造测量记录 */
        public Measurement(long tick, BigInteger value) {
            this.tick = tick;
            this.value = value;
        }
    }

    /** 格式化为常规计数（带逗号分隔） */
    public static String formatNormal(BigInteger value) {
        if (value == null) return "0";
        // insertThousandSeparators 的契约要求入参为无符号数字串，故先取绝对值插入分隔符，
        // 负号只在末尾结果前置一次（此前直传带符号串会把负号计入分组，产出 "-,123,456"）。
        String digits = insertThousandSeparators(
            value.abs()
                .toString());
        return value.signum() < 0 ? "-" + digits : digits;
    }

    /** 格式化 double 为常规计数（带逗号分隔，保留两位小数） */
    public static String formatNormalDouble(double value) {
        return formatNormalDouble(value, 2);
    }

    /** 格式化 double 为常规计数（带逗号分隔，可指定小数位数） */
    public static String formatNormalDouble(double value, int decimals) {
        if (decimals < 0) {
            throw new IllegalArgumentException("decimals must be non-negative");
        }
        double safeValue = (Double.isNaN(value) || Double.isInfinite(value)) ? 0.0D : value;

        // 取绝对值计算，负号最后补（与旧实现一致）
        double absValue = Math.abs(safeValue);
        // decimals 已在方法入口校验非负，拼接为 Java 标准格式串（如 "%.2f"），Java 不支持 C 风格 %.*f
        String formatted = String.format(Locale.ROOT, "%." + decimals + "f", absValue);
        boolean negative = safeValue < 0.0D && !isRoundedZero(formatted);

        if (decimals == 0) {
            // 无小数点，仅需千位分隔
            return (negative ? "-" : "") + insertThousandSeparators(formatted);
        }

        // 分离整数部分和小数部分
        String[] parts = formatted.split("\\.");
        String integerPart = parts[0];
        // Java 8 兼容：构造指定长度的"0"字符串（替代 String.repeat，后者是 Java 11+ stdlib API）
        String decimalPart = parts.length > 1 ? parts[1] : new String(new char[decimals]).replace('\0', '0');

        String finalResult = insertThousandSeparators(integerPart) + "." + decimalPart;

        // 如果是负数且四舍五入后非零，添加负号
        if (negative) {
            finalResult = "-" + finalResult;
        }

        return finalResult;
    }

    private static boolean isRoundedZero(String formatted) {
        for (int i = 0; i < formatted.length(); i++) {
            char c = formatted.charAt(i);
            if (c >= '1' && c <= '9') {
                return false;
            }
        }
        return true;
    }

    /** 格式化为科学计数法字符串（保留两位小数） */
    public static String formatScientific(BigInteger value) {
        return formatScientific(value, 2);
    }

    /** 格式化为科学计数法字符串（可指定系数小数位数） */
    public static String formatScientific(BigInteger value, int decimals) {
        if (value == null || value.equals(BigInteger.ZERO)) {
            return "0";
        }
        if (decimals < 0) {
            throw new IllegalArgumentException("decimals must be non-negative");
        }

        // 转换为 double 进行科学计数法格式化；超过 Double.MAX_VALUE 时回退 BigDecimal 避免 Infinity/NaN
        double doubleValue = value.doubleValue();
        if (!Double.isFinite(doubleValue)) {
            BigDecimal abs = new BigDecimal(value.abs());
            int exponent = abs.precision() - 1;
            BigDecimal coefficient = abs.movePointLeft(exponent)
                .setScale(decimals, RoundingMode.HALF_UP);
            if (coefficient.compareTo(BigDecimal.TEN) >= 0) {
                coefficient = coefficient.movePointLeft(1)
                    .setScale(decimals, RoundingMode.HALF_UP);
                exponent++;
            }
            String formatted = coefficient.toPlainString() + "E" + exponent;
            return value.signum() < 0 ? "-" + formatted : formatted;
        }

        // 获取指数部分
        int exponent = (int) Math.floor(Math.log10(Math.abs(doubleValue)));

        // 计算系数
        double coefficient = doubleValue / Math.pow(10, exponent);

        // 使用 E 记法（Locale.ROOT 保证小数点与格式稳定）替代 ×10^，避免非 ASCII 字符显示异常，
        // 并与国际通用科学计数法格式保持一致。
        // decimals 拼接为 Java 标准格式串（如 "%.2fE%d"），E 记法大写保持国际通用
        return String.format(Locale.ROOT, "%." + decimals + "fE%d", coefficient, exponent);
    }

    /** 格式化 double 为科学计数法字符串（保留两位小数） */
    public static String formatScientificDouble(double value) {
        return formatScientificDouble(value, 2);
    }

    /** 格式化 double 为科学计数法字符串（可指定系数小数位数） */
    public static String formatScientificDouble(double value, int decimals) {
        // 零值、NaN、Infinity 兜底（与 formatScientific(BigInteger) 的零值处理一致）
        if (value == 0.0 || Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        if (decimals < 0) {
            throw new IllegalArgumentException("decimals must be non-negative");
        }

        // 取绝对值计算指数（负号最后补，与 formatNormalDouble 的负数处理方式一致）
        double absValue = Math.abs(value);

        // 获取指数部分（floor 保证系数在 [1, 10) 区间）
        int exponent = (int) Math.floor(Math.log10(absValue));

        // 计算系数
        double coefficient = absValue / Math.pow(10, exponent);

        // 使用 E 记法（Locale.ROOT 保证小数点与格式稳定）替代 ×10^，避免非 ASCII 字符显示异常，
        // 并与国际通用科学计数法格式保持一致。
        // decimals 拼接为 Java 标准格式串（如 "%.2fE%d"），E 记法大写保持国际通用
        String result = String.format(Locale.ROOT, "%." + decimals + "fE%d", coefficient, exponent);

        // 负数补负号
        if (value < 0) {
            result = "-" + result;
        }

        return result;
    }

    /** 千位模式格式化 BigInteger（K/M/G/T/P） */
    public static String formatMetric(BigInteger value) {
        if (value == null || value.equals(BigInteger.ZERO)) {
            return "0";
        }

        // 使用绝对值判断量级，除法仍对原值执行，保留符号（例如 -1500 -> "-1K"）
        BigInteger absValue = value.abs();

        if (absValue.compareTo(BigInteger.valueOf(1_000_000_000_000_000L)) >= 0) {
            return value.divide(BigInteger.valueOf(1_000_000_000_000_000L)) + "P";
        }
        if (absValue.compareTo(BigInteger.valueOf(1_000_000_000_000L)) >= 0) {
            return value.divide(BigInteger.valueOf(1_000_000_000_000L)) + "T";
        }
        if (absValue.compareTo(BigInteger.valueOf(1_000_000_000L)) >= 0) {
            return value.divide(BigInteger.valueOf(1_000_000_000L)) + "G";
        }
        if (absValue.compareTo(BigInteger.valueOf(1_000_000L)) >= 0) {
            return value.divide(BigInteger.valueOf(1_000_000L)) + "M";
        }
        if (absValue.compareTo(BigInteger.valueOf(1_000L)) >= 0) {
            return value.divide(BigInteger.valueOf(1_000L)) + "K";
        }

        return value.toString();
    }

    /** 千位模式格式化 BigInteger（K/M/G/T/P），保留指定小数位 */
    public static String formatMetric(BigInteger value, int decimals) {
        if (value == null || value.equals(BigInteger.ZERO)) {
            return "0";
        }
        // 钳制小数位范围
        int dec = Math.max(0, Math.min(6, decimals));
        String fmt = "%." + dec + "f%s";

        // 量级判断与除法全程使用绝对值，符号只在最后一步前置一次；
        // 否则 String.format 生成的 result 已自带 "-"，再前置会变成 "--1.23M"。
        BigInteger absValue = value.abs();
        double d = absValue.doubleValue();

        String result;
        if (!Double.isFinite(d)) {
            result = new BigDecimal(absValue).divide(METRIC_P_DIVISOR, dec, RoundingMode.HALF_UP)
                .toPlainString() + "P";
        } else if (absValue.compareTo(BigInteger.valueOf(1_000_000_000_000_000L)) >= 0) {
            result = String.format(Locale.ROOT, fmt, d / 1_000_000_000_000_000.0, "P");
        } else if (absValue.compareTo(BigInteger.valueOf(1_000_000_000_000L)) >= 0) {
            result = String.format(Locale.ROOT, fmt, d / 1_000_000_000_000.0, "T");
        } else if (absValue.compareTo(BigInteger.valueOf(1_000_000_000L)) >= 0) {
            result = String.format(Locale.ROOT, fmt, d / 1_000_000_000.0, "G");
        } else if (absValue.compareTo(BigInteger.valueOf(1_000_000L)) >= 0) {
            result = String.format(Locale.ROOT, fmt, d / 1_000_000.0, "M");
        } else if (absValue.compareTo(BigInteger.valueOf(1_000L)) >= 0) {
            result = String.format(Locale.ROOT, fmt, d / 1_000.0, "K");
        } else {
            // 小于1000：原值加小数
            result = String.format(Locale.ROOT, fmt, d, "");
        }
        return value.signum() < 0 ? "-" + result : result;
    }

    /** 千位模式格式化 double（K/M/G/T/P） */
    public static String formatMetricDouble(double value) {
        // 零值、NaN、Infinity 兜底
        if (value == 0.0 || Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }

        boolean negative = value < 0;
        double absValue = Math.abs(value);

        // 小于 1000 时直接取整显示
        if (absValue < 1000.0) {
            String result = String.valueOf(Math.round(absValue));
            return negative ? "-" + result : result;
        }

        // 确定单位与除数
        String unit;
        double divisor;
        if (absValue >= 1_000_000_000_000_000.0) {
            unit = "P";
            divisor = 1_000_000_000_000_000.0;
        } else if (absValue >= 1_000_000_000_000.0) {
            unit = "T";
            divisor = 1_000_000_000_000.0;
        } else if (absValue >= 1_000_000_000.0) {
            unit = "G";
            divisor = 1_000_000_000.0;
        } else if (absValue >= 1_000_000.0) {
            unit = "M";
            divisor = 1_000_000.0;
        } else {
            unit = "K";
            divisor = 1_000.0;
        }

        // 取整后拼接单位，负数前缀负号
        String result = String.valueOf(Math.round(absValue / divisor)) + unit;
        return negative ? "-" + result : result;
    }

    /** 千位模式格式化 double（K/M/G/T/P），保留指定小数位 */
    public static String formatMetricDouble(double value, int decimals) {
        if (value == 0.0 || Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        int dec = Math.max(0, Math.min(6, decimals));
        String fmt = "%." + dec + "f%s";

        boolean negative = value < 0;
        double absValue = Math.abs(value);

        String result;
        if (absValue < 1000.0) {
            result = String.format(Locale.ROOT, fmt, absValue, "");
        } else if (absValue >= 1_000_000_000_000_000.0) {
            result = String.format(Locale.ROOT, fmt, absValue / 1_000_000_000_000_000.0, "P");
        } else if (absValue >= 1_000_000_000_000.0) {
            result = String.format(Locale.ROOT, fmt, absValue / 1_000_000_000_000.0, "T");
        } else if (absValue >= 1_000_000_000.0) {
            result = String.format(Locale.ROOT, fmt, absValue / 1_000_000_000.0, "G");
        } else if (absValue >= 1_000_000.0) {
            result = String.format(Locale.ROOT, fmt, absValue / 1_000_000.0, "M");
        } else {
            result = String.format(Locale.ROOT, fmt, absValue / 1_000.0, "K");
        }
        return negative ? "-" + result : result;
    }

    /** 格式化 BigInteger 为易读字符串 */
    public static String formatBigInteger(BigInteger value) {
        if (value == null) return "0";

        // 如果数值较小，直接显示
        if (value.compareTo(BigInteger.valueOf(1_000_000L)) < 0) {
            return value.toString();
        }

        // 对于大数值，使用逗号分隔（复用 formatNormal）
        return formatNormal(value);
    }

    /** 为无符号整数字符串插入千位分隔符（逗号） */
    private static String insertThousandSeparators(String number) {
        StringBuilder result = new StringBuilder();
        int length = number.length();
        for (int i = 0; i < length; i++) {
            if (i > 0 && (length - i) % 3 == 0) {
                result.append(",");
            }
            result.append(number.charAt(i));
        }
        return result.toString();
    }
}

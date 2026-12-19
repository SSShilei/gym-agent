package com.shilei.gym.training;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Canonical persisted weights are whole grams. Three decimal places round-trip every gram in either unit. */
public enum MassUnit {
    KG("kg", "1000"), LB("lb", "453.59237");

    private final String label;
    private final BigDecimal factor;
    MassUnit(String label, String grams) {
        this.label = label;
        factor = new BigDecimal(grams);
    }

    @Override public String toString() { return label; }
    public MassUnit other() { return this == KG ? LB : KG; }

    public BigDecimal decimal(String raw) {
        String text = raw.trim().replace('，', ',').replace('．', '.');
        if (text.matches("[1-9][0-9]{0,2},[0-9]{3}") &&
                java.text.DecimalFormatSymbols.getInstance().getDecimalSeparator()!=',')
            throw new IllegalArgumentException("请用小数点输入重量，不使用千位分隔符");
        text = text.replace(',', '.');
        if (!text.matches("(?:[0-9]{1,6}(?:\\.[0-9]{1,3})?|\\.[0-9]{1,3})"))
            throw new IllegalArgumentException("请输入非负重量，最多三位小数");
        return new BigDecimal(text);
    }

    public int parse(String raw) {
        BigDecimal value = decimal(raw);
        BigDecimal grams = value.multiply(factor);
        // The highest canonical gram must remain editable after conversion.
        if (grams.compareTo(BigDecimal.valueOf(5_000_000)) > 0 && value.compareTo(number(5_000_000)) != 0)
            throw new IllegalArgumentException("重量上限为 " + label(5_000_000));
        int result = grams.setScale(0, RoundingMode.HALF_UP).intValueExact();
        if (result == 0 && value.signum() > 0) throw new IllegalArgumentException("重量太小，无法按克记录");
        return result;
    }

    public BigDecimal number(long grams) {
        BigDecimal value = BigDecimal.valueOf(grams);
        if (this == LB) {
            // A 1 lb entry is stored as 454 g. Prefer 1 over 1.001 whenever both encode that gram.
            BigDecimal shorter = value.divide(factor, 2, RoundingMode.HALF_UP);
            if (shorter.multiply(factor).setScale(0, RoundingMode.HALF_UP).equals(value))
                return shorter.stripTrailingZeros();
        }
        return value.divide(factor, 3, RoundingMode.HALF_UP).stripTrailingZeros();
    }
    public String mean(long grams, int count) {
        return BigDecimal.valueOf(grams).divide(factor.multiply(BigDecimal.valueOf(count)),1,RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }
    public String format(long grams) { return number(grams).toPlainString(); }
    public String edit(Integer grams) { return grams == null ? "" : format(grams); }
    public String label(long grams) {
        BigDecimal rounded=BigDecimal.valueOf(grams).divide(factor,2,RoundingMode.HALF_UP);
        String text=rounded.signum()==0 && grams!=0 ? format(grams) : rounded.stripTrailingZeros().toPlainString();
        return text + " " + label;
    }
    public String preciseLabel(long grams) { return format(grams) + " " + label; }
    public double fromKg(double kg) { return kg * 1000d / factor.doubleValue(); }
    public String convert(String raw) {
        return decimal(raw).multiply(factor).divide(other().factor, 3, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    /** A suffixed marking overrides the editor unit. Preserve thousandths of a pound for equipment only. */
    public record Mark(int grams, Integer milliLb) {
        public String display() {
            return milliLb == null ? KG.preciseLabel(grams) :
                    BigDecimal.valueOf(milliLb, 3).stripTrailingZeros().toPlainString() + " lb";
        }
    }
    public Mark mark(String raw) {
        String text = raw.trim().toLowerCase(Locale.ROOT);
        MassUnit unit = this;
        if (text.matches(".*(kg|公斤|千克)$")) unit = KG;
        if (text.matches(".*(lbs?|磅)$")) unit = LB;
        text = text.replaceFirst("(kg|公斤|千克|lbs?|磅)$", "").trim();
        return new Mark(unit.parse(text), unit == LB ? unit.decimal(text).movePointRight(3).intValueExact() : null);
    }
}

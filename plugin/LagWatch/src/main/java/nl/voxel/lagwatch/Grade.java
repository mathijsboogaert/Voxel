package nl.voxel.lagwatch;

import net.kyori.adventure.text.format.TextColor;

import java.util.List;

/** How good a measured value is. Ordered from best to worst. */
public enum Grade {
    GREAT(0x00AA00),
    GOOD(0x55FF55),
    OKAY(0xFFFF55),
    NOT_GREAT(0xFFAA00),
    BAD(0xFF5555);

    public final TextColor color;

    Grade(int rgb) {
        this.color = TextColor.color(rgb);
    }

    public static final TextColor INFO = TextColor.color(0xFFFFFF);

    public boolean worseThan(Grade other) {
        return ordinal() > other.ordinal();
    }

    public static Grade worst(Grade a, Grade b) {
        return a.worseThan(b) ? a : b;
    }

    /**
     * Grades a value against four limits: the upper limits of great, good, okay and not great.
     * With higherIsBetter the limits are lower bounds instead (used for TPS).
     */
    public static Grade of(double value, List<Double> limits, boolean higherIsBetter) {
        Grade[] grades = values();
        for (int i = 0; i < 4 && i < limits.size(); i++) {
            double limit = limits.get(i);
            boolean inside = higherIsBetter ? value >= limit : value <= limit;
            if (inside) return grades[i];
        }
        return BAD;
    }
}

package cn.zzydd.mcmod.rick_technology.client.screen;

/** Keep partial trackpad deltas on the same selector. Positive wheel input selects the preceding option. */
final class SelectorWheel {
    private Object target;
    private double remainder;

    int steps(Object hovered, double delta) {
        if (hovered != target) {
            target = hovered;
            remainder = 0;
        }
        if (target == null || !Double.isFinite(delta)) return 0;
        remainder -= delta;
        int steps = (int) remainder;
        remainder -= steps;
        return steps;
    }
}

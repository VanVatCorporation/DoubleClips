package com.vanvatcorporation.doubleclips.billing;

import com.vanvatcorporation.drivekit.PayClient;

/** What the plans screen may offer for a server answer. No Android and no Play classes, so it is unit tested. */
public final class PlanRules {
    private PlanRules() {}

    public static final String PREFIX = "vv.openeditz.";
    public static final String[] TIERS = {"personal", "pro", "business"};

    public enum Action { NONE, CURRENT, SUBSCRIBE, UPGRADE, DOWNGRADE, TO_YEARLY, TO_MONTHLY }

    public static int rank(String tier) {
        for (int i = 0; i < TIERS.length; i++) if (TIERS[i].equals(tier)) return i + 1;
        return 0;
    }

    /** The plan works now. PENDING does not count. */
    public static boolean entitled(PayClient.StoreState s) {
        return s != null && ("ACTIVE".equals(s.state) || "GRACE".equals(s.state) || "CANCELED".equals(s.state));
    }

    /**
     * Bought on Google Play in this app. Only then may this app switch it: for a plan bought in VanVat Drive a switch here would be a
     * second subscription that is charged as well. No {@code app} (an older server) counts as not ours.
     */
    public static boolean soldHere(PayClient.StoreState s) {
        return s != null && "GOOGLE".equals(s.provider) && "openeditz".equals(s.app);
    }

    /** The running subscription can be switched to another tier or period from here. Not while a payment problem is open. */
    public static boolean canSwitch(PayClient.StoreState s) {
        return soldHere(s) && !"plan_managed".equals(s.reason) && ("ACTIVE".equals(s.state) || "CANCELED".equals(s.state));
    }

    public static boolean waiting(PayClient.StoreState s) {
        return s != null && ("PENDING".equals(s.state) || "pending".equals(s.reason));
    }

    /**
     * What the button of a tier does. {@code hasOldPurchase}: Play still lists the purchase that a switch has to replace; without it
     * the switch would start a second subscription, so none is offered.
     */
    public static Action action(PayClient.StoreState s, String tier, boolean yearly, boolean hasOldPurchase, boolean purchasePending) {
        if (s == null || rank(tier) == 0) return Action.NONE;
        String period = yearly ? "YEAR" : "MONTH";
        if (entitled(s) && tier.equals(s.plan) && period.equals(s.interval)) return Action.CURRENT;
        if (purchasePending || waiting(s)) return Action.NONE;
        if (s.canPurchase) return Action.SUBSCRIBE;
        if (!canSwitch(s) || !hasOldPurchase) return Action.NONE;
        if (tier.equals(s.plan)) return yearly ? Action.TO_YEARLY : Action.TO_MONTHLY;
        return rank(tier) > rank(s.plan) ? Action.UPGRADE : Action.DOWNGRADE;
    }

    public static boolean isSwitch(Action a) {
        return a == Action.UPGRADE || a == Action.DOWNGRADE || a == Action.TO_YEARLY || a == Action.TO_MONTHLY;
    }

    /** A lower tier, or yearly to monthly, starts at the next renewal; everything else at once. */
    public static boolean deferred(Action a) { return a == Action.DOWNGRADE || a == Action.TO_MONTHLY; }

    /** The server's yearly offer, but never more than the prices really give. {@code prices}: {month, year} pairs, 0 = not sold. */
    public static int freeMonths(int offered, long[][] prices) {
        int least = Integer.MAX_VALUE;
        for (long[] p : prices)
            if (p[0] > 0 && p[1] > 0) least = Math.min(least, (int) Math.floor(12.05 - (double) p[1] / p[0]));   // .05: price points like 19.99 for 10 x 1.99
        return least == Integer.MAX_VALUE ? 0 : Math.max(0, Math.min(offered, least));
    }

    /** Who manages a plan that this app can't change; null when it is ours. */
    public static String managedBy(PayClient.StoreState s) {
        if (s == null || s.provider == null || soldHere(s)) return null;
        if ("drive".equals(s.app)) return "VanVat Drive";
        switch (s.provider) {
            case "WALLET": return "VanVat Pay";
            case "PADDLE": return "Paddle";
            case "CREEM": return "Creem";
            case "APPLE": return "App Store";
            case "GOOGLE": return "Google Play";
            default: return s.provider;
        }
    }
}

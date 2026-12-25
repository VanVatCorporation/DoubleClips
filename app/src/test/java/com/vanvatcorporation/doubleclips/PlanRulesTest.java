package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.vanvatcorporation.doubleclips.billing.PlanRules;
import com.vanvatcorporation.doubleclips.billing.PlanRules.Action;
import com.vanvatcorporation.drivekit.PayClient.StoreState;

import org.junit.Test;

/** What the plans screen may sell: a wrong answer here charges someone twice. */
public class PlanRulesTest {
    private static StoreState state(String plan, String interval, String provider, String state, boolean canPurchase, String reason, String app) {
        StoreState s = new StoreState();
        s.plan = plan; s.interval = interval; s.provider = provider; s.state = state; s.canPurchase = canPurchase; s.reason = reason; s.app = app;
        return s;
    }

    private static StoreState mine(String state) { return state("pro", "MONTH", "GOOGLE", state, false, "already_subscribed", "openeditz"); }

    private static void sellsNothing(StoreState s) {
        for (String tier : PlanRules.TIERS) for (boolean yearly : new boolean[]{false, true}) {
            Action a = PlanRules.action(s, tier, yearly, true, false);
            assertTrue(tier + " " + yearly + " " + a, a == Action.NONE || a == Action.CURRENT);
        }
    }

    @Test public void anAccountWithoutAPlanCanSubscribe() {
        StoreState none = new Gson().fromJson("{ \"plan\": null, \"interval\": null, \"provider\": null, \"state\": \"NONE\", \"periodEnd\": null, \"autoRenew\": false,"
                + "\"canPurchase\": true, \"reason\": null, \"manage\": null, \"app\": null }", StoreState.class);
        for (String tier : PlanRules.TIERS) assertEquals(Action.SUBSCRIBE, PlanRules.action(none, tier, true, false, false));
        assertEquals(Action.NONE, PlanRules.action(none, "free", true, false, false));
        assertEquals(Action.NONE, PlanRules.action(none, "pro", true, false, true));       // one is waiting for its payment
        assertEquals(Action.SUBSCRIBE, PlanRules.action(state("pro", "YEAR", "GOOGLE", "EXPIRED", true, null, "openeditz"), "pro", true, false, false));
        assertEquals(Action.NONE, PlanRules.action(null, "pro", true, false, false));
    }

    @Test public void aPlanBoughtHereCanBeSwitched() {
        for (String s : new String[]{"ACTIVE", "CANCELED"}) {
            assertEquals(Action.CURRENT, PlanRules.action(mine(s), "pro", false, true, false));
            assertEquals(Action.TO_YEARLY, PlanRules.action(mine(s), "pro", true, true, false));
            assertEquals(Action.UPGRADE, PlanRules.action(mine(s), "business", false, true, false));
            assertEquals(Action.DOWNGRADE, PlanRules.action(mine(s), "personal", true, true, false));
        }
        assertEquals(Action.TO_MONTHLY, PlanRules.action(state("pro", "YEAR", "GOOGLE", "ACTIVE", false, "already_subscribed", "openeditz"), "pro", false, true, false));
        assertTrue(PlanRules.deferred(Action.DOWNGRADE) && PlanRules.deferred(Action.TO_MONTHLY));
        assertFalse(PlanRules.deferred(Action.UPGRADE) || PlanRules.deferred(Action.TO_YEARLY) || PlanRules.deferred(Action.SUBSCRIBE));
    }

    @Test public void aSwitchNeedsThePurchaseItReplaces() {
        assertEquals(Action.NONE, PlanRules.action(mine("ACTIVE"), "business", false, false, false));
    }

    @Test public void aPlanFromElsewhereIsNeverSoldAgain() {
        sellsNothing(state("pro", "MONTH", "GOOGLE", "ACTIVE", false, "already_subscribed", "drive"));
        sellsNothing(state("pro", "MONTH", "GOOGLE", "ACTIVE", false, "already_subscribed", null));    // an older server
        sellsNothing(state("pro", "MONTH", "APPLE", "ACTIVE", false, "already_subscribed", "openeditz"));
        sellsNothing(state("pro", "YEAR", "WALLET", "ACTIVE", false, "already_subscribed", null));
        sellsNothing(state(null, null, null, "NONE", false, "plan_managed", null));
        sellsNothing(mine("GRACE"));
        sellsNothing(mine("PENDING"));
    }

    @Test public void saysWhoManagesThePlan() {
        assertNull(PlanRules.managedBy(mine("ACTIVE")));
        assertEquals("VanVat Drive", PlanRules.managedBy(state("pro", "MONTH", "GOOGLE", "ACTIVE", false, "already_subscribed", "drive")));
        assertEquals("App Store", PlanRules.managedBy(state("pro", "MONTH", "APPLE", "ACTIVE", false, "already_subscribed", "openeditz")));
        assertEquals("VanVat Pay", PlanRules.managedBy(state("pro", "MONTH", "WALLET", "ACTIVE", false, "already_subscribed", null)));
    }

    @Test public void neverPromisesMoreFreeMonthsThanThePricesGive() {
        long[][] ten = {{1_990_000, 19_990_000}, {2_000_000, 20_000_000}, {3_000_000, 30_000_000}};
        assertEquals(2, PlanRules.freeMonths(2, ten));
        assertEquals(1, PlanRules.freeMonths(1, ten));
        assertEquals(0, PlanRules.freeMonths(0, ten));
        assertEquals(1, PlanRules.freeMonths(2, new long[][]{{1_990_000, 19_990_000}, {6_000_000, 66_000_000}}));
        assertEquals(0, PlanRules.freeMonths(2, new long[][]{{0, 0}, {0, 0}}));
        assertEquals(0, PlanRules.freeMonths(2, new long[][]{{1_000_000, 14_000_000}}));
    }
}

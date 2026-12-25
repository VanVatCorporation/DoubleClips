package com.vanvatcorporation.doubleclips.billing;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.google.gson.Gson;
import com.vanvatcorporation.doubleclips.activities.PlansActivity;
import com.vanvatcorporation.drivekit.DriveException;
import com.vanvatcorporation.drivekit.PayClient;

/** Debug builds only: the plans screen with a made-up account and made-up prices, because Play sells nothing to a build that isn't on a track. */
public class PlansPreviewActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String account = getIntent().getStringExtra("account");
        PlanStore.replace(new Preview(this, account == null ? "none" : account));
        startActivity(new Intent(this, PlansActivity.class));
        finish();
    }

    private static final class Preview extends PlanStore {
        Preview(Activity a, String account) {
            super(a.getApplicationContext(), new FakePay(account));
            String[] prices = {"$1.00", "$10.00", "$2.00", "$20.00", "$3.00", "$30.00"};
            for (int i = 0; i < prices.length; i++) {
                Offer o = new Offer();
                o.price = prices[i];
                o.micros = Math.round(Double.parseDouble(prices[i].substring(1)) * 1e6);
                offers.put(PlanRules.TIERS[i / 2] + (i % 2 == 0 ? ".month" : ".year"), o);
            }
        }
        @Override protected String accountId() { return "0190d0a8-aaaa-7bbb-8ccc-123456789abc"; }
        @Override protected void loadProducts() { }
        @Override protected void loadPurchases(boolean report, boolean asked) { }
        @Override public boolean hasOldPurchase() { return PlanRules.canSwitch(state); }
    }

    private static final class FakePay implements PayClient {
        private final String account;
        FakePay(String account) { this.account = account; }

        private static String json(String plan, String provider, String state, boolean renew, String reason, String app) {
            return "{\"plan\":\"" + plan + "\",\"interval\":\"MONTH\",\"provider\":\"" + provider + "\",\"state\":\"" + state + "\",\"periodEnd\":\"2027-01-16T10:00:00Z\",\"autoRenew\":"
                    + renew + ",\"canPurchase\":false,\"reason\":\"" + reason + "\",\"manage\":" + ("GOOGLE".equals(provider)
                    ? "{\"kind\":\"google\",\"url\":\"https://play.google.com/store/account/subscriptions\"}" : "null") + ",\"app\":" + (app == null ? "null" : "\"" + app + "\"") + "}";
        }

        @Override public StoreState storeMe() {
            String s;
            switch (account) {
                case "pro": s = json("pro", "GOOGLE", "ACTIVE", true, "already_subscribed", "openeditz"); break;
                case "canceled": s = json("pro", "GOOGLE", "CANCELED", false, "already_subscribed", "openeditz"); break;
                case "grace": s = json("pro", "GOOGLE", "GRACE", true, "already_subscribed", "openeditz"); break;
                case "pending": s = json("pro", "GOOGLE", "PENDING", true, "pending", "openeditz"); break;
                case "drive": s = json("pro", "GOOGLE", "ACTIVE", true, "already_subscribed", "drive"); break;
                case "wallet": s = json("pro", "WALLET", "ACTIVE", true, "already_subscribed", null); break;
                case "assigned": s = "{\"state\":\"NONE\",\"canPurchase\":false,\"reason\":\"plan_managed\"}"; break;
                default: s = "{\"state\":\"NONE\",\"canPurchase\":true}";
            }
            return new Gson().fromJson(s, StoreState.class);
        }

        @Override public PlanList storePlans() {
            return new Gson().fromJson("{\"plans\":[{\"key\":\"free\",\"name\":\"Free\",\"sortOrder\":10,\"storageBytes\":1073741824},"
                    + "{\"key\":\"personal\",\"name\":\"Personal\",\"sortOrder\":20,\"storageBytes\":10737418240,\"maxFileBytes\":1073741824,\"uploadBytesPerDay\":10737418240,\"downloadBytesPerDay\":10737418240,\"computeCreditsPerDay\":1000},"
                    + "{\"key\":\"pro\",\"name\":\"Pro\",\"sortOrder\":30,\"storageBytes\":21474836480,\"maxFileBytes\":2147483648,\"uploadBytesPerDay\":21474836480,\"downloadBytesPerDay\":21474836480,\"computeCreditsPerDay\":2000},"
                    + "{\"key\":\"business\",\"name\":\"Business\",\"sortOrder\":40,\"storageBytes\":32212254720,\"maxFileBytes\":3221225472,\"uploadBytesPerDay\":32212254720,\"downloadBytesPerDay\":32212254720,\"computeCreditsPerDay\":3000}],"
                    + "\"yearlyFreeMonths\":2}", PlanList.class);
        }

        @Override public StoreState verifyGoogle(String productId, String purchaseToken) throws DriveException { throw new DriveException(503, "not_available", "Preview"); }
    }
}

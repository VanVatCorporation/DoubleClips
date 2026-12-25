package com.vanvatcorporation.doubleclips.billing;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.android.billingclient.api.AccountIdentifiers;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import com.vanvatcorporation.doubleclips.BuildConfig;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.RetrofitClient;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.User;
import com.vanvatcorporation.drivekit.DriveClient;
import com.vanvatcorporation.drivekit.DriveException;
import com.vanvatcorporation.drivekit.HttpPayClient;
import com.vanvatcorporation.drivekit.PayClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Account plans sold through Google Play. The server decides what the account has; this only buys, reports purchases to it and keeps
 * its last answer. Everything public is called, and every listener runs, on the main thread.
 */
public class PlanStore {
    /**
     * Whether the app shows plans to buy. Debug builds only, until the pay server that accepts OpenEditz purchases is live and the
     * products exist in the Play Console: before that a purchase would be refused after the customer paid.
     */
    public static final boolean ENABLED = BuildConfig.DEBUG;

    /** One price of one tier. */
    public static class Offer {
        public String price;
        /** In millionths of the currency. */
        public long micros;
        ProductDetails product;
        String token;
    }

    public interface Listener { void onPlansChanged(); }

    private static PlanStore instance;

    public static synchronized PlanStore get(Context c) {
        if (instance == null) instance = new PlanStore(c.getApplicationContext(), realPay(c.getApplicationContext()));
        return instance;
    }

    /** For the debug build's screen preview. */
    static synchronized void replace(PlanStore other) { instance = other; }

    // What the screen reads
    public PayClient.StoreState state;
    public boolean stateFailed, productsFailed, busy;
    public List<PayClient.Plan> plans = new ArrayList<>();
    public int yearlyFreeMonths;
    /** "pro.year" -> what Play charges */
    public final Map<String, Offer> offers = new HashMap<>();
    /** What just happened, for the user; null = nothing. */
    public String notice;
    public Listener listener;

    protected final Context context;
    private final PayClient pay;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private BillingClient client;
    private List<Purchase> owned = new ArrayList<>();
    private String account;
    /** Set while a switch waits that only starts at the next renewal. */
    private String deferredUntil;

    protected PlanStore(Context context, PayClient pay) {
        this.context = context;
        this.pay = pay;
    }

    private static PayClient realPay(Context c) {
        return new HttpPayClient(new DriveClient.Auth() {
            @Override public String token() { return RetrofitClient.getInstance(c).getAuthToken(); }
            @Override public void onRefreshed(String token) { /* the cookie jar stays the source of truth */ }
            @Override public void onUnauthorized() { }
        });
    }

    // ── account ─────────────────────────────────────────────────────────────

    /** The UUID of the signed-in account, or null. */
    protected String accountId() {
        User user = AuthRepository.getInstance(context).getCurrentUser();
        return user == null ? null : user.getId();
    }

    /** The signed-in account may have changed: forgets what belonged to the previous one and reports this one's purchases, quietly. */
    public void accountChanged() {
        String now = accountId();
        if (now == null ? account == null : now.equals(account)) return;
        account = now;
        state = null;
        stateFailed = false;
        notice = null;
        deferredUntil = null;
        owned = new ArrayList<>();
        changed();
        if (now != null) loadPurchases(true, false);
    }

    /** False for a purchase that another Van Vat account made on this Play account. */
    private boolean isMine(Purchase p) {
        String mine = accountId();
        if (mine == null) return false;
        AccountIdentifiers ids = p.getAccountIdentifiers();
        String theirs = ids == null ? null : ids.getObfuscatedAccountId();
        return theirs == null || theirs.isEmpty() || theirs.equalsIgnoreCase(mine);
    }

    // ── loading ─────────────────────────────────────────────────────────────

    /** Everything the plans screen shows. Also reports purchases the server has not confirmed yet (the app was closed, no network...). */
    public void refresh() {
        loadState();
        loadPlans();
        loadProducts();
        loadPurchases(true, false);
    }

    /** The visible "Restore purchases". */
    public void restore() { notice = null; loadPurchases(true, true); }

    private void loadState() {
        String who = accountId();
        if (who == null) return;
        io.execute(() -> {
            PayClient.StoreState answer = null;
            try { answer = pay.storeMe(); } catch (DriveException ignored) { /* shown as stateFailed */ }
            PayClient.StoreState result = answer;
            main.post(() -> {
                if (!who.equals(accountId())) return;
                if (result != null) state = result;
                stateFailed = result == null;
                changed();
            });
        });
    }

    private void loadPlans() {
        io.execute(() -> {
            try {
                PayClient.PlanList list = pay.storePlans();
                Collections.sort(list.plans, (a, b) -> Integer.compare(a.sortOrder, b.sortOrder));
                main.post(() -> { plans = list.plans; yearlyFreeMonths = list.yearlyFreeMonths; changed(); });
            } catch (DriveException ignored) { /* the cards then show names and prices only */ }
        });
    }

    protected void loadProducts() {
        ready(ok -> {
            if (!ok) { productsFailed = true; changed(); return; }
            List<QueryProductDetailsParams.Product> wanted = new ArrayList<>();
            for (String tier : PlanRules.TIERS)
                wanted.add(QueryProductDetailsParams.Product.newBuilder().setProductId(PlanRules.PREFIX + tier).setProductType(BillingClient.ProductType.SUBS).build());
            client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(wanted).build(), (r, result) -> {
                boolean loaded = r.getResponseCode() == BillingClient.BillingResponseCode.OK && !result.getProductDetailsList().isEmpty();
                main.post(() -> {
                    productsFailed = !loaded;
                    if (loaded) { offers.clear(); for (ProductDetails d : result.getProductDetailsList()) addOffers(d); }
                    changed();
                });
            });
        });
    }

    private void addOffers(ProductDetails d) {
        if (!d.getProductId().startsWith(PlanRules.PREFIX) || d.getSubscriptionOfferDetails() == null) return;
        for (ProductDetails.SubscriptionOfferDetails o : d.getSubscriptionOfferDetails()) {
            if (o.getOfferId() != null) continue;                       // a trial or discount on top of the base plan
            List<ProductDetails.PricingPhase> phases = o.getPricingPhases().getPricingPhaseList();
            ProductDetails.PricingPhase last = phases.get(phases.size() - 1);
            Offer offer = new Offer();
            offer.price = last.getFormattedPrice();
            offer.micros = last.getPriceAmountMicros();
            offer.product = d;
            offer.token = o.getOfferToken();
            offers.put(d.getProductId().substring(PlanRules.PREFIX.length()) + "." + o.getBasePlanId(), offer);
        }
    }

    public Offer offer(String tier, boolean yearly) { return offers.get(tier + (yearly ? ".year" : ".month")); }

    /** "N months free" with yearly billing; 0 = show nothing. */
    public int freeMonths() {
        long[][] prices = new long[PlanRules.TIERS.length][2];
        for (int i = 0; i < prices.length; i++)
            for (int y = 0; y < 2; y++) { Offer o = offer(PlanRules.TIERS[i], y == 1); prices[i][y] = o == null ? 0 : o.micros; }
        return PlanRules.freeMonths(yearlyFreeMonths, prices);
    }

    /** @param report send them to the server; @param asked the user pressed Restore, so say what came of it */
    protected void loadPurchases(boolean report, boolean asked) {
        ready(ok -> {
            if (!ok) { if (asked) say(R.string.plans_store_failed); return; }
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(), (r, list) -> main.post(() -> {
                if (r.getResponseCode() != BillingClient.BillingResponseCode.OK) { if (asked) say(R.string.plans_store_failed); return; }
                owned = list;
                changed();
                boolean mine = false;
                for (Purchase p : list) if (isMine(p)) { mine = true; if (report) handle(p, asked); }
                if (asked && !mine) say(list.isEmpty() ? R.string.plans_nothing_to_restore : R.string.plans_wrong_account);
            }));
        });
    }

    // ── buying ──────────────────────────────────────────────────────────────

    /** A purchase of this account waits for its payment (cash, a parent's approval). */
    public boolean purchasePending() {
        for (Purchase p : owned) if (isMine(p) && p.getPurchaseState() == Purchase.PurchaseState.PENDING) return true;
        return false;
    }

    /** The purchase a switch replaces. Only for a plan the server says this app sold: any other one Play lists is about to be refunded. */
    private String oldToken() {
        if (!PlanRules.canSwitch(state)) return null;
        for (Purchase p : owned)
            if (isMine(p) && p.getPurchaseState() == Purchase.PurchaseState.PURCHASED && p.getProducts().contains(PlanRules.PREFIX + state.plan)) return p.getPurchaseToken();
        return null;
    }

    public boolean hasOldPurchase() { return oldToken() != null; }

    public PlanRules.Action action(String tier, boolean yearly) {
        return PlanRules.action(state, tier, yearly, hasOldPurchase(), purchasePending());
    }

    /**
     * Opens Play's own purchase sheet. The per-subscription mode setter is deliberate: the newer per-product replacement params have been
     * reported to fail in the Play Store app.
     */
    @SuppressWarnings("deprecation")
    public void buy(Activity activity, String tier, boolean yearly) {
        PlanRules.Action action = action(tier, yearly);
        Offer offer = offer(tier, yearly);
        String who = accountId();
        if (busy || who == null || offer == null || offer.product == null || action == PlanRules.Action.NONE || action == PlanRules.Action.CURRENT) return;
        BillingFlowParams.Builder b = BillingFlowParams.newBuilder()
                .setObfuscatedAccountId(who)
                .setProductDetailsParamsList(Collections.singletonList(BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(offer.product).setOfferToken(offer.token).build()));
        boolean deferred = PlanRules.deferred(action);
        if (PlanRules.isSwitch(action)) b.setSubscriptionUpdateParams(BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                .setOldPurchaseToken(oldToken())
                .setSubscriptionReplacementMode(deferred
                        ? BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.DEFERRED
                        : BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION)
                .build());
        deferredUntil = deferred ? state.periodEnd : null;
        notice = null;
        busy = true;
        changed();
        ready(ok -> {
            if (!ok) { finished(R.string.plans_store_failed); return; }
            BillingResult r = client.launchBillingFlow(activity, b.build());
            if (r.getResponseCode() != BillingClient.BillingResponseCode.OK) onPurchases(r, null);
        });
    }

    private void onPurchases(BillingResult r, List<Purchase> list) {
        int code = r.getResponseCode();
        if (code == BillingClient.BillingResponseCode.OK) {
            if (list == null || list.isEmpty()) { finished(0); loadState(); }
            else {
                boolean mine = false;
                for (Purchase p : list) if (isMine(p)) { mine = true; handle(p, true); }
                if (!mine) finished(0);
            }
            loadPurchases(false, false);
        } else if (code == BillingClient.BillingResponseCode.USER_CANCELED) finished(0);
        else if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) { finished(0); loadPurchases(true, true); }
        else finished(R.string.plans_store_failed);
    }

    /** Reports one purchase to the server, which grants the plan and acknowledges the purchase to Google. */
    private void handle(Purchase p, boolean asked) {
        if (p.getPurchaseState() == Purchase.PurchaseState.PENDING) { finished(asked ? R.string.plans_pending : 0); return; }
        if (p.getPurchaseState() != Purchase.PurchaseState.PURCHASED || p.getProducts().isEmpty()) { finished(0); return; }
        String who = accountId(), product = p.getProducts().get(0), token = p.getPurchaseToken();
        io.execute(() -> {
            PayClient.StoreState fresh = null;
            int text;
            try {
                fresh = pay.verifyGoogle(product, token);
                text = PlanRules.entitled(fresh) ? R.string.plans_confirmed : "PENDING".equals(fresh.state) ? R.string.plans_pending : R.string.plans_not_activated;
            } catch (DriveException e) {
                text = "already_subscribed".equals(e.code) ? R.string.plans_already_subscribed
                        : "wrong_account".equals(e.code) ? R.string.plans_wrong_account
                        : "pending".equals(e.code) ? R.string.plans_pending : R.string.plans_not_activated;
            }
            PayClient.StoreState result = fresh;
            int message = text;
            main.post(() -> {
                if (who == null || !who.equals(accountId())) { finished(0); return; }
                if (result != null) { state = result; stateFailed = false; }
                else loadState();
                if (asked && message == R.string.plans_confirmed && deferredUntil != null) {
                    notice = context.getString(R.string.plans_changes_on, date(deferredUntil));
                    finished(0);
                } else finished(asked ? message : 0);
                if (message == R.string.plans_confirmed) deferredUntil = null;
            });
        });
    }

    /** "2027-12-16T10:00:00Z" as this phone writes a date. */
    public String date(String iso) {
        long ms = com.vanvatcorporation.drivekit.Models.parseDate(iso);
        return ms == 0 ? iso : android.text.format.DateFormat.getMediumDateFormat(context).format(new java.util.Date(ms));
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    private void finished(int message) { busy = false; if (message != 0) say(message); else changed(); }

    private void say(int message) { notice = context.getString(message); changed(); }

    protected final void changed() { if (listener != null) listener.onPlansChanged(); }

    private interface Ready { void run(boolean ok); }

    /** Runs on the main thread once Play answers; false = there is no Play Store or it can't be reached. */
    private void ready(Ready then) {
        if (client == null) client = BillingClient.newBuilder(context)
                .setListener((r, list) -> main.post(() -> onPurchases(r, list)))
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .enableAutoServiceReconnection()
                .build();
        if (client.isReady()) { then.run(true); return; }
        client.startConnection(new BillingClientStateListener() {
            private boolean done;
            private void finish(boolean ok) { main.post(() -> { if (!done) { done = true; then.run(ok); } }); }
            @Override public void onBillingSetupFinished(BillingResult r) { finish(r.getResponseCode() == BillingClient.BillingResponseCode.OK); }
            @Override public void onBillingServiceDisconnected() { finish(false); }
        });
    }
}

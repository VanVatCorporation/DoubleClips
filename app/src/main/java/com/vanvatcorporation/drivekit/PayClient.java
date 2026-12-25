package com.vanvatcorporation.drivekit;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/** The store calls of the Van Vat pay server. Blocking: use a worker thread. Never a price in here. */
public interface PayClient {
    class Manage {
        @SerializedName("kind") public String kind;
        @SerializedName("url") public String url;
    }

    /** What the server says about the account's subscription. Only this decides what the app offers. */
    class StoreState {
        @SerializedName("plan") public String plan;
        /** MONTH | YEAR */
        @SerializedName("interval") public String interval;
        /** WALLET | PADDLE | CREEM | APPLE | GOOGLE */
        @SerializedName("provider") public String provider;
        /** NONE | ACTIVE | GRACE | PENDING | CANCELED | EXPIRED | REFUNDED */
        @SerializedName("state") public String state;
        @SerializedName("periodEnd") public String periodEnd;
        /** already_subscribed | pending | plan_managed; null when canPurchase */
        @SerializedName("reason") public String reason;
        @SerializedName("autoRenew") public boolean autoRenew;
        @SerializedName("canPurchase") public boolean canPurchase;
        @SerializedName("manage") public Manage manage;
        /** The app that sold a store subscription: drive | openeditz. Null for other providers and from an older server. */
        @SerializedName("app") public String app;
    }

    class Plan {
        @SerializedName("key") public String key;
        @SerializedName("name") public String name;
        @SerializedName("sortOrder") public int sortOrder;
        @SerializedName("storageBytes") public long storageBytes;
        @SerializedName("maxFileBytes") public long maxFileBytes;
        @SerializedName("uploadBytesPerDay") public long uploadBytesPerDay;
        @SerializedName("downloadBytesPerDay") public long downloadBytesPerDay;
        @SerializedName("computeCreditsPerDay") public double computeCreditsPerDay;
    }

    class PlanList {
        @SerializedName("plans") public List<Plan> plans;
        /** "N months free" next to yearly billing. 0 or missing = no offer. */
        @SerializedName("yearlyFreeMonths") public int yearlyFreeMonths;
    }

    PlanList storePlans() throws DriveException;
    StoreState storeMe() throws DriveException;
    /** The product id tells the server which app's package to ask Google about: always send it. */
    StoreState verifyGoogle(String productId, String purchaseToken) throws DriveException;
}

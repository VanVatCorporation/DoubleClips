package com.vanvatcorporation.doubleclips.dynamiclibs.auth;

import com.google.gson.annotations.SerializedName;

/** The second step of signing in: a code from the authenticator app, an emailed code, or a recovery code. */
public class TwoFactorCodeRequest {
    @SerializedName("code")
    private final String code;

    public TwoFactorCodeRequest(String code) {
        this.code = code;
    }
}

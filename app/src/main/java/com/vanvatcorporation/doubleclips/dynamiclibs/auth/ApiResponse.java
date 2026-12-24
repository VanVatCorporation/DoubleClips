package com.vanvatcorporation.doubleclips.dynamiclibs.auth;

import com.google.gson.annotations.SerializedName;

// The release build (R8) drops or renames fields without @SerializedName, and then nothing is sent or read.
public class ApiResponse<T> {
    @SerializedName("success")
    private boolean success;
    @SerializedName("message")
    private String message;
    @SerializedName("error")
    private String error;
    @SerializedName("user")
    private T user; // The field name in your API is often "user", but could be generic "data"

    /** Only in the answer to the password step: the account still needs a code before it is signed in. */
    @SerializedName("requires2FA")
    private boolean requiresTwoFactor;
    @SerializedName("preferredMethod")
    private String preferredMethod;

    // Getters
    public boolean isSuccess() {
        return success;
    }

    public String getMessage() {
        return message;
    }

    public String getError() {
        return error;
    }

    public T getUser() {
        return user;
    }

    public boolean isTwoFactorRequired() {
        return requiresTwoFactor;
    }

    public String getPreferredMethod() {
        return preferredMethod;
    }
}

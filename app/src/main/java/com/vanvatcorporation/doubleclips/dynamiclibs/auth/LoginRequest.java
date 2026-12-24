package com.vanvatcorporation.doubleclips.dynamiclibs.auth;

import com.google.gson.annotations.SerializedName;

// The release build (R8) drops or renames fields without @SerializedName, and then nothing is sent or read.
public class LoginRequest {
    @SerializedName("email")
    private String email;
    @SerializedName("password")
    private String password;

    public LoginRequest(String email, String password) {
        this.email = email;
        this.password = password;
    }

    // Getters and Setters
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}

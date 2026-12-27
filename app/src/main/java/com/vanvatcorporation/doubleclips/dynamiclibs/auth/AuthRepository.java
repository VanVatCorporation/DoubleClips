package com.vanvatcorporation.doubleclips.dynamiclibs.auth;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.vanvatcorporation.doubleclips.AppLanguage;
import com.vanvatcorporation.doubleclips.R;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class AuthRepository {
    private static AuthRepository instance;
    private ApiService apiService;

    // Cached User Object (In-Memory)
    private User currentUser;

    // Optional: LiveData if you want to observe changes in UI (Reactive Pattern)
    private MutableLiveData<User> userLiveData = new MutableLiveData<>();

    // Callback interface for UI to handle results
    public interface AuthCallback<T> {
        void onSuccess(T data);

        void onError(String message);
    }

    private Context context;

    private AuthRepository(Context context) {
        this.context = context.getApplicationContext();
        apiService = RetrofitClient.getInstance(context).getApi();
    }

    public static synchronized AuthRepository getInstance(Context context) {
        if (instance == null) {
            instance = new AuthRepository(context);
        }
        return instance;
    }

    /**
     * Get the currently logged-in user (cached in memory).
     *
     * @return User object or null if not logged in / session expired.
     */
    public User getCurrentUser() {
        return currentUser;
    }

    /**
     * Get LiveData for the user (useful for updating UI automatically)
     */
    public LiveData<User> getUserLiveData() {
        return userLiveData;
    }

    /** The password step has one more outcome: the account has two-factor on and waits for {@link #verifyTwoFactor}. */
    public interface LoginCallback extends AuthCallback<User> {
        void onTwoFactorRequired(String preferredMethod);
    }

    public void login(String email, String password, LoginCallback callback) {
        apiService.login(new LoginRequest(email, password)).enqueue(new Callback<ApiResponse<User>>() {
            @Override
            public void onResponse(Call<ApiResponse<User>> call, Response<ApiResponse<User>> response) {
                ApiResponse<User> body = response.body();
                if (response.isSuccessful() && body != null && body.isSuccess() && body.isTwoFactorRequired()) {
                    callback.onTwoFactorRequired(body.getPreferredMethod());
                } else {
                    finishSignIn(response, callback);
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<User>> call, Throwable t) {
                callback.onError(I18n.f("Network error: %s", t.getMessage()));
            }
        });
    }

    /** Second step of {@link #login}. Takes a code of the authenticator app, an emailed code or a recovery code. */
    public void verifyTwoFactor(String code, AuthCallback<User> callback) {
        apiService.verifyTwoFactor(new TwoFactorCodeRequest(code)).enqueue(new Callback<ApiResponse<User>>() {
            @Override
            public void onResponse(Call<ApiResponse<User>> call, Response<ApiResponse<User>> response) {
                finishSignIn(response, callback);
            }

            @Override
            public void onFailure(Call<ApiResponse<User>> call, Throwable t) {
                callback.onError(I18n.f("Network error: %s", t.getMessage()));
            }
        });
    }

    /** Sends a code to the account's email. onSuccess gets the server's message. */
    public void requestEmailOtp(AuthCallback<String> callback) {
        apiService.requestEmailOtp().enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().isSuccess()) {
                    callback.onSuccess(response.body().getMessage());
                } else {
                    callback.onError(errorMessage(response));
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                callback.onError(I18n.f("Network error: %s", t.getMessage()));
            }
        });
    }

    /** False once the few minutes to enter the code are over: the password is needed again. */
    public boolean isTwoFactorPending() {
        return RetrofitClient.getInstance(context).hasCookie("2fa_pending");
    }

    /** The server set the session cookie. Its answer has no names, so they come from the profile; without it the sign-in still counts. */
    private void finishSignIn(Response<ApiResponse<User>> response, AuthCallback<User> callback) {
        ApiResponse<User> body = response.body();
        if (!response.isSuccessful() || body == null || !body.isSuccess() || body.getUser() == null) {
            callback.onError(errorMessage(response));
            return;
        }
        User basic = body.getUser();
        apiService.getProfile().enqueue(new Callback<ApiResponse<User>>() {
            @Override
            public void onResponse(Call<ApiResponse<User>> call, Response<ApiResponse<User>> profile) {
                User full = profile.isSuccessful() && profile.body() != null ? profile.body().getUser() : null;
                done(full != null ? full : basic);
            }

            @Override
            public void onFailure(Call<ApiResponse<User>> call, Throwable t) {
                done(basic);
            }

            private void done(User user) {
                cacheUser(user);
                callback.onSuccess(user);
            }
        });
    }

    /** What the server says went wrong. Refusals (400, 429) carry it in the error body. */
    private String errorMessage(Response<? extends ApiResponse<?>> response) {
        ApiResponse<?> answer = response.body();
        if (answer == null && response.errorBody() != null) {
            try {
                answer = new Gson().fromJson(response.errorBody().charStream(), ApiResponse.class);
            } catch (JsonParseException ignored) {
                // Not from the account server (a proxy's HTML page, for example)
            }
        }
        if (answer != null && answer.getMessage() != null && !answer.getMessage().isEmpty()) return answer.getMessage();
        if (answer != null && answer.getError() != null && !answer.getError().isEmpty()) return answer.getError();
        return AppLanguage.wrap(context).getString(R.string.login_failed, response.code());
    }

    public void loginWithGoogle(String idToken, AuthCallback<User> callback) {
        GoogleLoginRequest request = new GoogleLoginRequest(idToken);
        apiService.loginWithGoogle(request).enqueue(new Callback<ApiResponse<User>>() {
            @Override
            public void onResponse(Call<ApiResponse<User>> call, Response<ApiResponse<User>> response) {
                if (response.isSuccessful() && response.body() != null) {
                    if (response.body().isSuccess()) {
                        User user = response.body().getUser();
                        cacheUser(user); // Cache the user
                        callback.onSuccess(user);
                    } else {
                        callback.onError(response.body().getError());
                    }
                } else {
                    callback.onError(I18n.f("Google Login failed: %s", response.code()));
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<User>> call, Throwable t) {
                callback.onError(I18n.f("Network error: %s", t.getMessage()));
            }
        });
    }

    public void register(String username, String email, String password, String firstName, String lastName,
                         AuthCallback<User> callback) {
        RegisterRequest request = new RegisterRequest(username, email, password, firstName, lastName);
        apiService.register(request).enqueue(new Callback<ApiResponse<User>>() {
            @Override
            public void onResponse(Call<ApiResponse<User>> call, Response<ApiResponse<User>> response) {
                if (response.isSuccessful() && response.body() != null) {
                    if (response.body().isSuccess()) {
                        User user = response.body().getUser();
                        cacheUser(user); // Cache the user
                        callback.onSuccess(user);
                    } else {
                        callback.onError(response.body().getError());
                    }
                } else {
                    callback.onError(I18n.f("Registration failed: %s", response.code()));
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<User>> call, Throwable t) {
                callback.onError(I18n.f("Network error: %s", t.getMessage()));
            }
        });
    }

    // Check if user is logged in (session cookie valid) by fetching profile
    public void checkSession(AuthCallback<User> callback) {
        apiService.getProfile().enqueue(new Callback<ApiResponse<User>>() {
            @Override
            public void onResponse(Call<ApiResponse<User>> call, Response<ApiResponse<User>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().getUser() != null) {
                    User user = response.body().getUser();
                    cacheUser(user); // Cache the user on session check
                    callback.onSuccess(user);
                } else {
                    // 401 Unauthorized likely
                    clearUser(); // Clear cache if session invalid
                    callback.onError(I18n.t("Not logged in"));
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<User>> call, Throwable t) {
                callback.onError(I18n.f("Network error: %s", t.getMessage()));
            }
        });
    }

    public void logout(AuthCallback<Void> callback) {
        apiService.logout().enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                clearUser(); // Clear cache on logout
                clearLocalSession();
                callback.onSuccess(null);
            }

            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                // Should we clear session even on network fail?
                // YES, for user experience "Logout" means "Log me out of this device".
                clearUser();
                clearLocalSession();
                callback.onSuccess(null); // Treat as success from UI perspective
            }
        });
    }

    // Helper to clear local tokens
    private void clearLocalSession() {
        RetrofitClient.getInstance(context).clearCookies();
    }

    // Helper to update cache
    private void cacheUser(User user) {
        this.currentUser = user;
        this.userLiveData.postValue(user);
    }

    // Helper to clear cache
    private void clearUser() {
        this.currentUser = null;
        this.userLiveData.postValue(null);
    }
}

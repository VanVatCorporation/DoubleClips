package com.vanvatcorporation.doubleclips.dynamiclibs.auth;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import com.vanvatcorporation.doubleclips.AppLanguage;
import com.vanvatcorporation.doubleclips.R;

public class LoginActivity extends AppCompatActivity {

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLanguage.wrap(newBase));
    }

    private AuthRepository authRepository;
    private EditText emailInput;
    private EditText passwordInput;
    private Button loginButton;
    private TextView loginError;

    // The second step, for accounts with two-factor on
    private static final String STATE_TWO_FACTOR = "twoFactor";
    private boolean twoFactorStep;
    private View loginCard;
    private View twoFactorCard;
    private EditText codeInput;
    private TextView twoFactorInfo;
    private TextView twoFactorError;
    private Button verifyButton;
    private Button emailCodeButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.layout_login); // Assume you have this layout

        authRepository = AuthRepository.getInstance(this);

        emailInput = findViewById(R.id.editTextTextEmailAddress);
        passwordInput = findViewById(R.id.editTextTextPassword);
        loginButton = findViewById(R.id.loginButton);
        loginError = findViewById(R.id.textViewWarning);
        loginCard = findViewById(R.id.loginFormCard);
        twoFactorCard = findViewById(R.id.twoFactorCard);
        codeInput = findViewById(R.id.twoFactorCodeInput);
        twoFactorInfo = findViewById(R.id.twoFactorInfo);
        twoFactorError = findViewById(R.id.twoFactorError);
        verifyButton = findViewById(R.id.twoFactorVerifyButton);
        emailCodeButton = findViewById(R.id.twoFactorEmailButton);

        verifyButton.setOnClickListener(v -> verifyCode());
        emailCodeButton.setOnClickListener(v -> requestEmailCode());
        findViewById(R.id.twoFactorBackButton).setOnClickListener(v -> showPasswordStep(null));
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_TWO_FACTOR) && authRepository.isTwoFactorPending()) {
            showTwoFactorStep();
        }

        // Check if already logged in
        authRepository.checkSession(new AuthRepository.AuthCallback<User>() {
            @Override
            public void onSuccess(User user) {
                // A saved session: the terms must be accepted too (they may have changed since).
                OpenEditzTerms.ensureAccepted(LoginActivity.this, accepted -> {
                    if (!accepted) { showDeclined(); return; }
                    Toast.makeText(LoginActivity.this, I18n.f("Welcome back, %s", user.getUsername()), Toast.LENGTH_LONG).show();
                    // Navigate to Main Activity...
                    finish();
                });
            }

            @Override
            public void onError(String message) {
                // Not logged in, stay on login screen
                Log.d("Auth", "Session check: " + message);
            }
        });

        loginButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String email = emailInput.getText().toString();
                String password = passwordInput.getText().toString();

                showMessage(loginError, null);
                loginButton.setEnabled(false);
                authRepository.login(email, password, new AuthRepository.LoginCallback() {
                    @Override
                    public void onSuccess(User user) {
                        loginButton.setEnabled(true);
                        signedIn();
                    }

                    @Override
                    public void onTwoFactorRequired(String preferredMethod) {
                        loginButton.setEnabled(true);
                        showTwoFactorStep();
                        if ("email".equals(preferredMethod)) requestEmailCode();
                    }

                    @Override
                    public void onError(String message) {
                        loginButton.setEnabled(true);
                        showMessage(loginError, message);
                    }
                });
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_TWO_FACTOR, twoFactorStep);
    }

    /** Signing in is online, so the terms of the online features are accepted now: declining signs the user out. */
    private void signedIn() {
        if (isFinishing() || isDestroyed()) return;
        OpenEditzTerms.ensureAccepted(this, accepted -> {
            if (!accepted) { showPasswordStep(null); showDeclined(); return; }
            Toast.makeText(this, R.string.login_success, Toast.LENGTH_SHORT).show();
            // Navigate to Main Activity...
            finish();
        });
    }

    private void showTwoFactorStep() {
        twoFactorStep = true;
        codeInput.setText("");
        showMessage(twoFactorInfo, null);
        showMessage(twoFactorError, null);
        loginCard.setVisibility(View.GONE);
        twoFactorCard.setVisibility(View.VISIBLE);
        codeInput.requestFocus();
    }

    private void showPasswordStep(String error) {
        twoFactorStep = false;
        twoFactorCard.setVisibility(View.GONE);
        loginCard.setVisibility(View.VISIBLE);
        showMessage(loginError, error);
    }

    private void verifyCode() {
        String code = codeInput.getText().toString().replaceAll("\\s", "");   // authenticator apps show "123 456"
        if (code.isEmpty()) {
            showMessage(twoFactorError, getString(R.string.two_factor_code_missing));
            return;
        }
        setTwoFactorBusy(true);
        authRepository.verifyTwoFactor(code, new AuthRepository.AuthCallback<User>() {
            @Override
            public void onSuccess(User user) {
                setTwoFactorBusy(false);
                signedIn();
            }

            @Override
            public void onError(String message) {
                twoFactorFailed(message);
            }
        });
    }

    private void requestEmailCode() {
        setTwoFactorBusy(true);
        authRepository.requestEmailOtp(new AuthRepository.AuthCallback<String>() {
            @Override
            public void onSuccess(String message) {
                setTwoFactorBusy(false);
                showMessage(twoFactorInfo, message);
            }

            @Override
            public void onError(String message) {
                twoFactorFailed(message);
            }
        });
    }

    private void twoFactorFailed(String message) {
        setTwoFactorBusy(false);
        if (!twoFactorStep) return;   // went back meanwhile
        if (authRepository.isTwoFactorPending()) showMessage(twoFactorError, message);
        else showPasswordStep(getString(R.string.two_factor_expired));   // no code can work any more
    }

    private void setTwoFactorBusy(boolean busy) {
        verifyButton.setEnabled(!busy);
        emailCodeButton.setEnabled(!busy);
        if (busy) {
            showMessage(twoFactorInfo, null);
            showMessage(twoFactorError, null);
        }
    }

    private static void showMessage(TextView view, String message) {
        view.setText(message);
        view.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** The user refused the terms: they have been signed out already. */
    private void showDeclined() {
        Toast.makeText(this, R.string.terms_declined_signed_out, Toast.LENGTH_LONG).show();
    }
}

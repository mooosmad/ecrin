package local.verrou.pixel;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.provider.Settings;
import android.widget.Toast;

final class DeviceAuthentication {
    private final Activity activity;
    private CancellationSignal pending;

    DeviceAuthentication(Activity activity) {
        this.activity = activity;
    }

    void confirm(int title, String appLabel, Runnable onSuccess) {
        confirm(title, appLabel, onSuccess, () -> { });
    }

    void confirm(int title, String appLabel, Runnable onSuccess, Runnable onFailure) {
        if (pending != null) {
            return;
        }
        KeyguardManager keyguard = activity.getSystemService(KeyguardManager.class);
        if (keyguard == null || !keyguard.isDeviceSecure()) {
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.device_lock_title)
                    .setMessage(R.string.device_lock_message)
                    .setOnCancelListener(dialog -> onFailure.run())
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> onFailure.run())
                    .setPositiveButton(R.string.open_settings, (dialog, which) -> {
                        onFailure.run();
                        activity.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                    })
                    .show();
            return;
        }

        CancellationSignal signal = new CancellationSignal();
        pending = signal;
        BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(title))
                .setSubtitle(appLabel)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build();
        try {
            prompt.authenticate(signal, activity.getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            if (pending == signal) {
                                pending = null;
                                onSuccess.run();
                            }
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence message) {
                            if (pending == signal) {
                                pending = null;
                                if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                        && errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
                                }
                                onFailure.run();
                            }
                        }
                    });
        } catch (IllegalStateException | SecurityException error) {
            pending = null;
            Toast.makeText(activity, R.string.auth_unavailable, Toast.LENGTH_SHORT).show();
            onFailure.run();
        }
    }

    void cancel() {
        CancellationSignal signal = pending;
        pending = null;
        if (signal != null) {
            signal.cancel();
        }
    }
}

package local.verrou.pixel;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.function.Consumer;

public final class GateActivity extends Activity {
    private static final int BLUR_RADIUS_PX = 120;
    private static final int BLURRED_TINT_ALPHA = 165;

    private final Consumer<Boolean> blurListener = this::updateBackdrop;
    private OnBackInvokedCallback back;
    private DeviceAuthentication authentication;
    private Drawable backdrop;
    private Button retry;
    private String appLabel;
    private long token;
    private boolean finished;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_gate);
        View cover = findViewById(R.id.gate_root);
        backdrop = cover.getBackground().mutate();
        cover.setBackground(backdrop);
        retry = findViewById(R.id.gate_retry);
        retry.setOnClickListener(view -> requestAuthentication(token));
        authentication = new DeviceAuthentication(this);
        if (Build.VERSION.SDK_INT >= 31) {
            Window window = getWindow();
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.setBlurBehindRadius(BLUR_RADIUS_PX);
            attributes.dimAmount = 0.22f;
            window.setAttributes(attributes);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            back = this::dismissGate;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        }
        preparePrompt(getIntent(), savedInstanceState != null);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (Build.VERSION.SDK_INT >= 31) {
            getWindowManager().addCrossWindowBlurEnabledListener(blurListener);
        }
    }

    @Override
    protected void onStop() {
        if (Build.VERSION.SDK_INT >= 31) {
            getWindowManager().removeCrossWindowBlurEnabledListener(blurListener);
            updateBackdrop(false);
        }
        super.onStop();
    }

    private void preparePrompt(Intent intent, boolean recreated) {
        long attempt = intent.getLongExtra(AppGateService.EXTRA_TOKEN, 0);
        String packageName = intent.getStringExtra(AppGateService.EXTRA_PACKAGE);
        if (!AppGateService.isCurrentGate(attempt) || packageName == null) {
            finishAndRemoveTask();
            return;
        }
        token = attempt;
        appLabel = packageName;
        try {
            PackageManager pm = getPackageManager();
            appLabel = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
            // Package label can disappear while the device processes an app update.
        }
        View cover = findViewById(R.id.gate_root);
        cover.getViewTreeObserver().registerFrameCommitCallback(() -> cover.post(() -> {
            if (finished || isFinishing() || token != attempt) {
                return;
            }
            if (!AppGateService.isCurrentGate(attempt)) {
                finishAndRemoveTask();
                return;
            }
            AppGateService.gateVisible(attempt);
            if (recreated) {
                showRetry(attempt);
            } else {
                requestAuthentication(attempt);
            }
        }));
    }

    private void requestAuthentication(long attempt) {
        if (finished || !AppGateService.isCurrentGate(attempt)) {
            dismissGate();
            return;
        }
        retry.setVisibility(View.INVISIBLE);
        authentication.confirm(R.string.auth_open, appLabel,
                () -> acceptGate(attempt), () -> showRetry(attempt));
    }

    private void showRetry(long attempt) {
        if (finished || token != attempt || !AppGateService.isCurrentGate(attempt)) {
            return;
        }
        retry.setVisibility(View.VISIBLE);
    }

    private void updateBackdrop(boolean blurEnabled) {
        backdrop.setAlpha(blurEnabled ? BLURRED_TINT_ALPHA : 255);
    }

    private void acceptGate(long attempt) {
        if (attempt != token || finished) {
            return;
        }
        if (!AppGateService.unlock(attempt)) {
            dismissGate();
            return;
        }
        finished = true;
        finishAndRemoveTask();
    }

    private void dismissGate() {
        if (finished) {
            return;
        }
        finished = true;
        authentication.cancel();
        AppGateService.cancel(token);
        finishAndRemoveTask();
    }

    @Override
    public void onBackPressed() {
        dismissGate();
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        }
        authentication.cancel();
        if (!finished && !isChangingConfigurations()) {
            AppGateService.cancel(token);
        }
        super.onDestroy();
    }
}

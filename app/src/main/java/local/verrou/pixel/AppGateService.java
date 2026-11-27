package local.verrou.pixel;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.concurrent.atomic.AtomicLong;

public final class AppGateService extends AccessibilityService {
    static final String EXTRA_PACKAGE = "local.verrou.pixel.gate.PACKAGE";
    static final String EXTRA_TOKEN = "local.verrou.pixel.gate.TOKEN";

    private static final long OPEN_TIMEOUT_MS = 2200;
    private static final long HOME_TIMEOUT_MS = 900;
    private static final long WAKE_SETTLE_MS = 200;
    private static final AtomicLong NEXT_TOKEN = new AtomicLong(SystemClock.elapsedRealtimeNanos());

    // Android runs both the service and the gate activity callbacks on this process's main thread.
    private static AppGateService connected;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<ComponentName, Boolean> activityClasses = new LruCache<>(128);
    private final Runnable wakeFallback = this::relockAfterWake;
    private final Runnable homeTimeout = this::finishGoingHome;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                String lastPackage = pending == null ? foregroundPackage : pending.packageName;
                clearSession();
                wakePackage = lastPackage;
            } else if (Intent.ACTION_USER_PRESENT.equals(intent.getAction()) && wakePackage != null) {
                main.removeCallbacks(wakeFallback);
                main.postDelayed(wakeFallback, WAKE_SETTLE_MS);
            }
        }
    };

    private WindowManager windows;
    private KeyguardManager keyguard;
    private PowerManager power;
    private boolean receiverRegistered;
    private View cover;
    private Gate pending;
    private String foregroundPackage;
    private String unlockedPackage;
    private String wakePackage;
    private String homePackage;
    private boolean goingHome;

    static boolean isCurrentGate(long token) {
        return connected != null && connected.pending != null && connected.pending.token == token;
    }

    static void gateVisible(long token) {
        if (isCurrentGate(token)) {
            connected.pending.visible = true;
            connected.main.removeCallbacks(connected.pending.openTimeout);
            connected.removeCover();
        }
    }

    static boolean unlock(long token) {
        if (!isCurrentGate(token) || !connected.isDeviceReady()) {
            return false;
        }
        AppGateService service = connected;
        String packageName = service.pending.packageName;
        if (!ProtectedApps.isProtected(service, packageName)) {
            service.clearGate();
            service.removeCover();
            return false;
        }
        service.foregroundPackage = packageName;
        service.unlockedPackage = packageName;
        service.clearGate();
        service.removeCover();
        return true;
    }

    static void cancel(long token) {
        if (isCurrentGate(token)) {
            connected.goHome();
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = this;
        windows = getSystemService(WindowManager.class);
        keyguard = getSystemService(KeyguardManager.class);
        power = getSystemService(PowerManager.class);
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenReceiver, filter);
            }
            receiverRegistered = true;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null || event.getClassName() == null || !isDeviceReady()) {
            return;
        }

        String packageName = event.getPackageName().toString();
        String className = event.getClassName().toString();
        if (goingHome) {
            if (packageName.equals(homePackage)) {
                finishGoingHome();
            }
            return;
        }
        if ((GateActivity.class.getName().equals(className) && getPackageName().equals(packageName))
                || !isForegroundActivity(packageName, className)) {
            return;
        }
        if (pending != null && isCredentialActivity(packageName, className)) {
            return;
        }

        wakePackage = null;
        main.removeCallbacks(wakeFallback);
        foregroundPackage = packageName;
        if (unlockedPackage != null && !unlockedPackage.equals(packageName)) {
            unlockedPackage = null;
        }
        if (pending != null) {
            if (pending.packageName.equals(packageName) && !pending.visible) {
                return;
            }
            // A fresh foreground transition back into the target can cover a visible gate.
            clearGate();
        }
        if (unlockedPackage == null && ProtectedApps.isProtected(this, packageName)) {
            requestGate(packageName);
        } else {
            removeCover();
        }
    }

    @Override
    public void onInterrupt() {
        if (pending != null && isDeviceReady()) {
            goHome();
        } else {
            clearSession();
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        if (connected == this) {
            connected = null;
        }
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver);
            receiverRegistered = false;
        }
        clearSession();
    }

    private boolean isForegroundActivity(String packageName, String className) {
        // System dialogs, notifications, keyboard windows and in-app pane events are not switches.
        if (packageName.equals("android") || packageName.equals("com.android.systemui")
                || className.startsWith("android.widget.") || className.startsWith("android.view.")) {
            return false;
        }
        String fullName = className.startsWith(".") ? packageName + className : className;
        ComponentName component = new ComponentName(packageName, fullName);
        Boolean known = activityClasses.get(component);
        if (known != null) {
            return known;
        }
        boolean activity;
        try {
            getPackageManager().getActivityInfo(component, 0);
            activity = true;
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            // Visibility filtering can hide a non-launchable app that is opened by a link.
            activity = fullName.endsWith("Activity") && fullName.startsWith(packageName + ".");
        }
        activityClasses.put(component, activity);
        return activity;
    }

    private static boolean isCredentialActivity(String packageName, String className) {
        return packageName.equals("com.android.settings") && className.startsWith("com.android.settings.password.");
    }

    private boolean isDeviceReady() {
        return power != null && power.isInteractive() && keyguard != null && !keyguard.isDeviceLocked();
    }

    private void relockAfterWake() {
        String packageName = wakePackage;
        wakePackage = null;
        if (packageName != null && isDeviceReady() && foregroundPackage == null && pending == null
                && ProtectedApps.isProtected(this, packageName)) {
            foregroundPackage = packageName;
            requestGate(packageName);
        }
    }

    private void requestGate(String packageName) {
        Gate next = new Gate(packageName);
        pending = next;
        showCover();
        Intent intent = new Intent(this, GateActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_PACKAGE, packageName)
                .putExtra(EXTRA_TOKEN, next.token);
        main.postDelayed(next.openTimeout, OPEN_TIMEOUT_MS);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            goHome();
        }
    }

    private void goHome() {
        clearGate();
        unlockedPackage = null;
        foregroundPackage = null;
        goingHome = true;
        showCover();
        Intent home = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        ResolveInfo target = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        homePackage = target != null && target.activityInfo != null ? target.activityInfo.packageName : null;
        main.postDelayed(homeTimeout, HOME_TIMEOUT_MS);
        try {
            startActivity(home);
        } catch (ActivityNotFoundException | SecurityException e) {
            finishGoingHome();
        }
    }

    private void finishGoingHome() {
        main.removeCallbacks(homeTimeout);
        goingHome = false;
        homePackage = null;
        removeCover();
    }

    private void clearGate() {
        if (pending != null) {
            main.removeCallbacks(pending.openTimeout);
            pending = null;
        }
    }

    private void clearSession() {
        wakePackage = null;
        foregroundPackage = null;
        unlockedPackage = null;
        main.removeCallbacks(wakeFallback);
        clearGate();
        finishGoingHome();
    }

    private void showCover() {
        if (cover != null || windows == null) {
            return;
        }
        View opaque = new View(this);
        opaque.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF25344A, 0xFF1D2638, 0xFF362F43}));
        opaque.setClickable(true);
        opaque.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_SECURE,
                PixelFormat.OPAQUE);
        params.gravity = Gravity.FILL;
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        params.setFitInsetsTypes(0);
        params.setTitle("Verrou");
        try {
            windows.addView(opaque, params);
            cover = opaque;
        } catch (WindowManager.BadTokenException | SecurityException ignored) {
            // The opaque gate can still open if the display cannot attach an overlay.
        }
    }

    private void removeCover() {
        if (cover != null) {
            try {
                windows.removeViewImmediate(cover);
            } catch (IllegalArgumentException ignored) {
                // The system can already have detached the window on disconnect.
            }
            cover = null;
        }
    }

    private final class Gate {
        final long token = NEXT_TOKEN.incrementAndGet();
        final String packageName;
        final Runnable openTimeout = () -> cancel(token);
        boolean visible;

        Gate(String packageName) {
            this.packageName = packageName;
        }
    }
}

package local.verrou.pixel;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class ProtectedApps {
    private static final String PROTECTED = "protected_packages";
    private static final String LEGACY = "managed_packages";

    static Set<String> selected(Context context) {
        SharedPreferences preferences = preferences(context);
        Set<String> selected = new HashSet<>(preferences.getStringSet(PROTECTED,
                preferences.getStringSet(LEGACY, Collections.emptySet())));
        selected.removeIf(packageName -> InstalledApps.isReserved(packageName, context.getPackageName()));
        return selected;
    }

    static boolean isProtected(Context context, String packageName) {
        return packageName != null && selected(context).contains(packageName);
    }

    static void setProtected(Context context, String packageName, boolean protect) {
        if (InstalledApps.isReserved(packageName, context.getPackageName())) {
            return;
        }
        Set<String> selected = selected(context);
        if (protect) {
            selected.add(packageName);
        } else {
            selected.remove(packageName);
        }
        preferences(context).edit().putStringSet(PROTECTED, selected).remove(LEGACY).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("verrou", Context.MODE_PRIVATE);
    }
}

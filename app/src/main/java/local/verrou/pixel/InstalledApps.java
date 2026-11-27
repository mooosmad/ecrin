package local.verrou.pixel;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

final class InstalledApps {
    static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    static List<Entry> load(PackageManager pm, String ownPackage) {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> activities = pm.queryIntentActivities(launcher, 0);
        Set<String> seen = new HashSet<>();
        List<Entry> entries = new ArrayList<>();

        for (ResolveInfo activity : activities) {
            String packageName = activity.activityInfo.packageName;
            if (isReserved(packageName, ownPackage) || !seen.add(packageName)) {
                continue;
            }
            entries.add(new Entry(activity, activity.loadLabel(pm).toString()));
        }

        Collator labels = Collator.getInstance();
        entries.sort((first, second) -> labels.compare(first.label, second.label));
        return entries;
    }

    static boolean isReserved(String packageName, String ownPackage) {
        return ownPackage.equals(packageName) || SHIZUKU_PACKAGE.equals(packageName)
                || "com.android.settings".equals(packageName)
                || "com.google.android.apps.nexuslauncher".equals(packageName);
    }

    static String searchKey(CharSequence text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD);
        return ACCENTS.matcher(normalized).replaceAll("").toLowerCase(Locale.ROOT).trim();
    }

    static final class Entry {
        final String packageName;
        final String label;
        final String searchKey;
        private final ResolveInfo activity;
        private Drawable icon;

        Entry(ResolveInfo activity, String label) {
            this.activity = activity;
            this.label = label;
            searchKey = InstalledApps.searchKey(label);
            packageName = activity.activityInfo.packageName;
        }

        Drawable icon(PackageManager pm) {
            if (icon == null) {
                icon = activity.loadIcon(pm);
            }
            return icon;
        }
    }
}

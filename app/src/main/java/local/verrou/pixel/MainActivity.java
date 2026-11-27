package local.verrou.pixel;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public final class MainActivity extends Activity {
    private final List<InstalledApps.Entry> visibleApps = new ArrayList<>();
    private List<InstalledApps.Entry> apps = Collections.emptyList();
    private Set<String> selected = Collections.emptySet();
    private DeviceAuthentication authentication;
    private EditText search;
    private TextView empty;
    private ListView list;
    private AppAdapter adapter;
    private boolean gateEnabled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        configureSystemBars();

        authentication = new DeviceAuthentication(this);
        search = findViewById(R.id.search);
        empty = findViewById(R.id.empty);
        list = findViewById(R.id.apps);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        findViewById(R.id.connection_action).setOnClickListener(view ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateRows();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        apps = InstalledApps.load(getPackageManager(), getPackageName());
        selected = ProtectedApps.selected(this);
        updateConnectionCard();
        updateRows();
    }

    @Override
    protected void onDestroy() {
        authentication.cancel();
        super.onDestroy();
    }

    private void configureSystemBars() {
        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
        WindowInsetsController colors = getWindow().getInsetsController();
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (colors != null) {
            int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            colors.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
        }
    }

    private void updateConnectionCard() {
        AccessibilityManager manager = getSystemService(AccessibilityManager.class);
        gateEnabled = false;
        if (manager != null) {
            for (AccessibilityServiceInfo accessibility : manager.getEnabledAccessibilityServiceList(
                    AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                ServiceInfo info = accessibility.getResolveInfo().serviceInfo;
                if (getPackageName().equals(info.packageName)
                        && AppGateService.class.getName().equals(info.name)) {
                    gateEnabled = true;
                    break;
                }
            }
        }
        TextView title = findViewById(R.id.connection_title);
        TextView description = findViewById(R.id.connection_description);
        Button action = findViewById(R.id.connection_action);
        title.setText(gateEnabled ? R.string.gate_enabled : R.string.gate_disabled);
        description.setText(gateEnabled ? R.string.gate_enabled_hint : R.string.gate_disabled_hint);
        action.setText(R.string.open_accessibility);
        action.setVisibility(gateEnabled ? View.GONE : View.VISIBLE);
    }

    private void updateRows() {
        String filter = InstalledApps.searchKey(search.getText());
        visibleApps.clear();
        for (InstalledApps.Entry app : apps) {
            if (app.searchKey.contains(filter)) {
                visibleApps.add(app);
            }
        }
        adapter.notifyDataSetChanged();
        empty.setText(filter.isEmpty() ? R.string.no_apps : R.string.no_results);
        empty.setVisibility(visibleApps.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(visibleApps.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void confirmChange(InstalledApps.Entry app, boolean protect) {
        authentication.confirm(protect ? R.string.auth_lock : R.string.auth_remove, app.label, () -> {
            ProtectedApps.setProtected(this, app.packageName, protect);
            selected = ProtectedApps.selected(this);
            adapter.notifyDataSetChanged();
        });
    }

    private final class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleApps.size(); }
        @Override public InstalledApps.Entry getItem(int position) { return visibleApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView == null
                    ? getLayoutInflater().inflate(R.layout.app_row, parent, false) : convertView;
            InstalledApps.Entry app = getItem(position);
            ImageView icon = view.findViewById(R.id.app_icon);
            TextView label = view.findViewById(R.id.app_label);
            TextView status = view.findViewById(R.id.app_status);
            Button action = view.findViewById(R.id.app_action);

            icon.setImageDrawable(app.icon(getPackageManager()));
            label.setText(app.label);
            boolean protect = !selected.contains(app.packageName);
            status.setVisibility(protect ? View.GONE : View.VISIBLE);
            if (!protect) {
                status.setText(gateEnabled ? R.string.status_protected : R.string.status_pending);
            }
            int actionLabel = protect ? R.string.action_lock : R.string.action_remove;
            action.setText(actionLabel);
            action.setContentDescription(getString(actionLabel) + " · " + app.label);
            action.setOnClickListener(button -> confirmChange(app, protect));
            return view;
        }
    }
}

package app.wyelink;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Settings screen. Everything is saved as soon as it changes. */
public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private final List<String> browserPkgs = new ArrayList<>();
    private final List<String> browserLabels = new ArrayList<>();

    private TextView status, testResult, recent;
    private Button setDefault;
    private Spinner browser1, browser2;
    private CompoundButton smart, customTabs, toast, history;
    private EditText rules1, rules2, test;
    private LinearLayout appList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = Prefs.get(this);

        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l = 0, t = 0, r = 0, b = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft(); t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight(); b = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return insets;
        });

        status = findViewById(R.id.status);
        setDefault = findViewById(R.id.set_default);
        browser1 = findViewById(R.id.browser1);
        browser2 = findViewById(R.id.browser2);
        smart = findViewById(R.id.smart);
        customTabs = findViewById(R.id.custom_tabs);
        toast = findViewById(R.id.toast);
        history = findViewById(R.id.history);
        rules1 = findViewById(R.id.rules1);
        rules2 = findViewById(R.id.rules2);
        test = findViewById(R.id.test);
        testResult = findViewById(R.id.test_result);
        recent = findViewById(R.id.recent);
        appList = findViewById(R.id.app_list);

        loadBrowsers();
        bindSpinner(browser1, Prefs.BROWSER_1);
        bindSpinner(browser2, Prefs.BROWSER_2);
        bindSwitch(smart, Prefs.SMART_AUTH, true);
        bindSwitch(customTabs, Prefs.CUSTOM_TABS, false);
        bindSwitch(toast, Prefs.TOAST, false);
        history.setChecked(prefs.getBoolean(Prefs.HISTORY, false));
        history.setOnCheckedChangeListener((b, checked) -> {
            SharedPreferences.Editor e = prefs.edit().putBoolean(Prefs.HISTORY, checked);
            if (!checked) e.remove(Prefs.RECENT);
            e.apply();
            updateRecent();
        });
        bindText(rules1, Prefs.RULES_1);
        bindText(rules2, Prefs.RULES_2);
        test.addTextChangedListener(new Watcher(this::updateTest));

        findViewById(R.id.add_app).setOnClickListener(v -> pickApp());
        setDefault.setOnClickListener(v -> requestDefault());
        findViewById(R.id.clear_recent).setOnClickListener(v -> {
            prefs.edit().remove(Prefs.RECENT).apply();
            updateRecent();
        });
        ((TextView) findViewById(R.id.version)).setText(getString(R.string.version, versionName()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
        updateRecent();
        updateTest();
        updateApps();
    }

    // ---- browsers ----

    private void loadBrowsers() {
        browserPkgs.add("");
        browserLabels.add(getString(R.string.ask_every_time));
        PackageManager pm = getPackageManager();
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> found = pm.queryIntentActivities(probe, PackageManager.MATCH_ALL);
        List<String[]> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            rows.add(new String[]{ri.loadLabel(pm).toString(), pkg});
        }
        rows.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
        for (String[] row : rows) {
            browserLabels.add(row[0]);
            browserPkgs.add(row[1]);
        }
    }

    private void bindSpinner(Spinner spinner, String key) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, browserLabels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int idx = browserPkgs.indexOf(prefs.getString(key, ""));
        spinner.setSelection(Math.max(idx, 0), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                prefs.edit().putString(key, browserPkgs.get(position)).apply();
                updateTest();
                updateApps();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private String browserName(int target) {
        int idx = browserPkgs.indexOf(Prefs.browser(prefs, target));
        return idx > 0 ? browserLabels.get(idx) : getString(R.string.ask_every_time);
    }

    // ---- per-app browsers ----

    private void updateApps() {
        appList.removeAllViews();
        Map<String, Integer> apps = Router.parseApps(prefs.getString(Prefs.APPS, ""));
        if (apps.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.apps_empty);
            empty.setTextColor(getColor(R.color.muted));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            empty.setPadding(0, dp(6), 0, dp(6));
            appList.addView(empty);
            return;
        }
        for (Map.Entry<String, Integer> e : apps.entrySet()) {
            String pkg = e.getKey();
            int target = e.getValue();
            View row = appRow(appLabel(pkg), getString(R.string.app_target, target, browserName(target)), appIcon(pkg), 0);
            row.setOnClickListener(v -> pickBrowser(pkg, true));
            appList.addView(row);
        }
    }

    /** Lists the apps on the home screen; the one picked then gets a browser. */
    private void pickApp() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<String[]> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            rows.add(new String[]{ri.loadLabel(pm).toString(), pkg});
        }
        rows.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
        BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return rows.size();
            }

            @Override
            public Object getItem(int position) {
                return rows.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                String[] row = rows.get(position);
                return appRow(row[0], row[1], appIcon(row[1]), dp(24));
            }
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.pick_app)
                .setAdapter(adapter, (d, which) -> pickBrowser(rows.get(which)[1], false))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pickBrowser(String pkg, boolean listed) {
        List<String> items = new ArrayList<>();
        items.add(getString(R.string.app_target, Router.BROWSER_1, browserName(Router.BROWSER_1)));
        items.add(getString(R.string.app_target, Router.BROWSER_2, browserName(Router.BROWSER_2)));
        if (listed) items.add(getString(R.string.remove));
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.pick_browser, appLabel(pkg)))
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    int target = which == 0 ? Router.BROWSER_1 : which == 1 ? Router.BROWSER_2 : 0;
                    String apps = Router.putApp(prefs.getString(Prefs.APPS, ""), pkg, target);
                    prefs.edit().putString(Prefs.APPS, apps).apply();
                    updateApps();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Icon, name and a second line, in one tappable row. */
    private View appRow(String title, String subtitle, Drawable icon, int sidePadding) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(sidePadding, dp(6), sidePadding, dp(6));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(icon);
        row.addView(iv, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMarginStart(dp(14));
        row.addView(texts, lp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setSingleLine(true);
        texts.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(getColor(R.color.muted));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        s.setSingleLine(true);
        texts.addView(s);
        return row;
    }

    private String appLabel(String pkg) {
        PackageManager pm = getPackageManager();
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private Drawable appIcon(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---- default browser ----

    private boolean isDefaultBrowser() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                return rm.isRoleHeld(RoleManager.ROLE_BROWSER);
            }
        }
        ResolveInfo ri = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private void requestDefault() {
        if (Build.VERSION.SDK_INT >= 29 && !isDefaultBrowser()) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 1);
                return;
            }
        }
        startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
    }

    private void updateStatus() {
        boolean on = isDefaultBrowser();
        status.setText(on ? R.string.status_on : R.string.status_off);
        status.setTextColor(getColor(on ? R.color.ok : R.color.warn));
        setDefault.setText(on ? R.string.change_default : R.string.make_default);
    }

    // ---- live preview ----

    private void updateTest() {
        String url = test.getText().toString().trim();
        if (url.isEmpty()) {
            testResult.setText(R.string.test_empty);
            return;
        }
        if (!url.contains("://")) url = "https://" + url;
        Router.Decision d = Router.decide(Prefs.config(prefs), url, null, false);
        testResult.setText(getString(R.string.test_result, d.target, browserName(d.target), d.reason));
    }

    private void updateRecent() {
        if (!prefs.getBoolean(Prefs.HISTORY, false)) {
            recent.setText(R.string.recent_off);
            return;
        }
        String r = prefs.getString(Prefs.RECENT, "");
        recent.setText(r.isEmpty() ? getString(R.string.recent_empty) : r);
    }

    // ---- binding helpers ----

    private void bindSwitch(CompoundButton sw, String key, boolean def) {
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(key, checked).apply();
            updateTest();
        });
    }

    private void bindText(EditText et, String key) {
        et.setText(prefs.getString(key, ""));
        et.addTextChangedListener(new Watcher(() -> {
            prefs.edit().putString(key, et.getText().toString()).apply();
            updateTest();
        }));
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private static final class Watcher implements TextWatcher {
        private final Runnable onChange;

        Watcher(Runnable onChange) {
            this.onChange = onChange;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            onChange.run();
        }
    }
}

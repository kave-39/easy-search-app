package ir.sabok.search;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final class App {
        String label, name, key;
        ResolveInfo info;
        Drawable icon;
        int score, uses, color;
    }

    private final List<App> all = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();
    private EditText input;
    private Adapter adapter;
    private int mode;
    private final int[] tabs = {R.id.byUse, R.id.byName, R.id.byColor};

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        input = findViewById(R.id.input);
        GridView list = findViewById(R.id.list);
        adapter = new Adapter();
        list.setAdapter(adapter);

        mode = getSharedPreferences("settings", MODE_PRIVATE).getInt("sort", 0);
        for (int i = 0; i < tabs.length; i++) {
            final int m = i;
            findViewById(tabs[i]).setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    mode = m;
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("sort", m).apply();
                    markTab();
                    load();
                }
            });
        }
        markTab();

        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (!shown.isEmpty()) open(shown.get(0));
                return true;
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                open(shown.get(pos));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + shown.get(pos).info.activityInfo.packageName)));
                return true;
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        input.setText("");
        input.requestFocus();
        load();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        input.setText("");
    }

    private void load() {
        final PackageManager pm = getPackageManager();
        final boolean needColor = mode == 2;
        new Thread(new Runnable() {
            public void run() {
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                final List<App> apps = new ArrayList<>();
                for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
                    if (r.activityInfo.packageName.equals(getPackageName())) continue;
                    App a = new App();
                    a.info = r;
                    a.label = r.loadLabel(pm).toString();
                    a.name = Matcher.normalize(a.label);
                    a.key = Matcher.key(a.name);
                    a.uses = usage().getInt(id(a), 0);
                    if (needColor) {
                        a.icon = r.loadIcon(pm);
                        a.color = IconColor.of(a.icon);
                    }
                    apps.add(a);
                }
                // Persian-aware alphabetical order (پ چ ژ گ in their right places).
                final Collator abc = Collator.getInstance(new Locale("fa"));
                Collections.sort(apps, new Comparator<App>() {
                    public int compare(App x, App y) { return abc.compare(x.name, y.name); }
                });
                runOnUiThread(new Runnable() {
                    public void run() {
                        all.clear();
                        all.addAll(apps);
                        filter();
                    }
                });
            }
        }).start();
    }

    private void filter() {
        String q = Matcher.normalize(input.getText().toString());
        String qKey = Matcher.key(q);
        shown.clear();
        for (App a : all) {
            a.score = Matcher.score(a.name, a.key, q, qKey);
            if (a.score < Matcher.NONE) shown.add(a);
        }
        // Best match first, then the chosen order; the stable sort keeps names alphabetical.
        Collections.sort(shown, new Comparator<App>() {
            public int compare(App x, App y) {
                if (x.score != y.score) return x.score - y.score;
                if (mode == 0) return y.uses - x.uses;
                if (mode == 2) return x.color - y.color;
                return 0;
            }
        });
        adapter.notifyDataSetChanged();
    }

    private void open(App a) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(a.info.activityInfo.packageName, a.info.activityInfo.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            usage().edit().putInt(id(a), a.uses + 1).apply();
            finish();
        } catch (RuntimeException e) {
            load();
        }
    }

    private void markTab() {
        for (int i = 0; i < tabs.length; i++) {
            ((TextView) findViewById(tabs[i])).setTextColor(i == mode ? 0xFFFF8A00 : 0xFF8E8E93);
        }
    }

    /** Launch counts, kept only on this phone. */
    private SharedPreferences usage() {
        return getSharedPreferences("usage", MODE_PRIVATE);
    }

    private static String id(App a) {
        return a.info.activityInfo.packageName + "/" + a.info.activityInfo.name;
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.row, parent, false);
            TextView t = (TextView) v;
            App a = shown.get(i);
            if (a.icon == null) a.icon = a.info.loadIcon(getPackageManager());
            int size = (int) (52 * getResources().getDisplayMetrics().density);
            a.icon.setBounds(0, 0, size, size);
            t.setText(a.label);
            t.setCompoundDrawables(null, a.icon, null, null);
            return t;
        }
    }
}

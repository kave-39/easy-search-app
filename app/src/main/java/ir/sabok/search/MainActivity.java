package ir.sabok.search;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ir.sabok.search.AppStore.App;

public class MainActivity extends Activity {

    static final String SHOW_KEYBOARD = "keyboard";
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();

    /** Either an App or a folder name. */
    private final List<Object> shown = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();
    private String openFolder;
    private boolean selecting;
    private int mode, iconSize;
    private EditText input;
    private Adapter adapter;
    private final int[] tabs = {R.id.byUse, R.id.byName, R.id.byColor};

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        iconSize = (int) (52 * getResources().getDisplayMetrics().density);
        input = findViewById(R.id.input);
        GridView grid = findViewById(R.id.list);
        adapter = new Adapter();
        grid.setAdapter(adapter);

        mode = getSharedPreferences("settings", MODE_PRIVATE).getInt("sort", 0);
        for (int i = 0; i < tabs.length; i++) {
            final int m = i;
            findViewById(tabs[i]).setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    mode = m;
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("sort", m).apply();
                    refresh();
                }
            });
        }

        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { refresh(); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (!shown.isEmpty()) click(shown.get(0));
                return true;
            }
        });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                click(shown.get(pos));
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                longClick(shown.get(pos));
                return true;
            }
        });

        AppStore.readList(this);
        refresh();
        loadIcons();
        keyboard(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        reset();
        keyboard(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        final Context c = getApplicationContext();
        worker.execute(new Runnable() {
            public void run() {
                final List<App> fresh = AppStore.query(c, AppStore.apps);
                runOnUiThread(new Runnable() {
                    public void run() {
                        AppStore.apps = fresh;
                        refresh();
                        loadIcons();
                    }
                });
            }
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        reset();
    }

    @Override
    public void onBackPressed() {
        if (selecting || openFolder != null || input.length() > 0) reset();
        else moveTaskToBack(true);
    }

    private void reset() {
        selecting = false;
        selected.clear();
        openFolder = null;
        input.setText("");
        refresh();
    }

    /** The widget asks for the keyboard; the app icon shows the whole drawer. */
    private void keyboard(Intent intent) {
        if (!intent.getBooleanExtra(SHOW_KEYBOARD, false)) return;
        input.requestFocus();
        input.postDelayed(new Runnable() {
            public void run() {
                ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input, 0);
            }
        }, 100);
    }

    private void loadIcons() {
        final Context c = getApplicationContext();
        final List<App> list = AppStore.apps;
        worker.execute(new Runnable() {
            public void run() {
                for (int i = 0; i < list.size(); i++) {
                    AppStore.loadIcon(c, list.get(i), iconSize);
                    if (i % 24 == 23) runOnUiThread(redraw);
                }
                AppStore.writeList(c, list);
                runOnUiThread(new Runnable() {
                    public void run() { refresh(); }
                });
            }
        });
    }

    private final Runnable redraw = new Runnable() {
        public void run() { adapter.notifyDataSetChanged(); }
    };

    // ---- What is on screen ----

    private SharedPreferences folders() {
        return getSharedPreferences("folders", MODE_PRIVATE);
    }

    private SharedPreferences usage() {
        return getSharedPreferences("usage", MODE_PRIVATE);
    }

    private Set<String> members(String folder) {
        return new HashSet<>(folders().getStringSet(folder, Collections.<String>emptySet()));
    }

    private void refresh() {
        String q = Matcher.normalize(input.getText().toString());
        String qKey = Matcher.key(q);
        boolean searching = q.length() > 0;
        if (openFolder != null && !folders().contains(openFolder)) openFolder = null;

        Set<String> inFolders = new HashSet<>();
        List<String> names = new ArrayList<>(folders().getAll().keySet());
        Collections.sort(names);
        for (String f : names) inFolders.addAll(members(f));
        Set<String> open = openFolder == null ? null : members(openFolder);

        List<App> list = new ArrayList<>();
        for (App a : AppStore.apps) {
            a.score = Matcher.score(a.name, a.key, q, qKey);
            if (a.score == Matcher.NONE) continue;
            if (!searching && (open != null ? !open.contains(a.id) : inFolders.contains(a.id))) continue;
            a.uses = usage().getInt(a.id, 0);
            list.add(a);
        }
        // Best match first, then the chosen order; the stable sort keeps names alphabetical.
        Collections.sort(list, new Comparator<App>() {
            public int compare(App x, App y) {
                if (x.score != y.score) return x.score - y.score;
                if (mode == 0) return y.uses - x.uses;
                if (mode == 2) return x.color - y.color;
                return 0;
            }
        });

        shown.clear();
        if (!searching && openFolder == null) shown.addAll(names);
        shown.addAll(list);
        adapter.notifyDataSetChanged();
        header();
    }

    private void header() {
        boolean actions = selecting || openFolder != null;
        findViewById(R.id.tabs).setVisibility(actions ? View.GONE : View.VISIBLE);
        findViewById(R.id.actions).setVisibility(actions ? View.VISIBLE : View.GONE);
        for (int i = 0; i < tabs.length; i++) {
            ((TextView) findViewById(tabs[i])).setTextColor(i == mode ? 0xFFFF8A00 : 0xFF8E8E93);
        }
        if (selecting) {
            button(R.id.a1, "پوشه‌بندی (" + selected.size() + ")", new Runnable() {
                public void run() { chooseFolder(); }
            });
            button(R.id.a2, openFolder != null ? "خروج از پوشه" : "انتخاب همه", new Runnable() {
                public void run() {
                    if (openFolder != null) {
                        move(null);
                    } else {
                        for (Object o : shown) if (o instanceof App) selected.add(((App) o).id);
                        refresh();
                    }
                }
            });
            button(R.id.a3, "لغو", new Runnable() {
                public void run() {
                    selecting = false;
                    selected.clear();
                    refresh();
                }
            });
        } else if (openFolder != null) {
            button(R.id.a1, "→ " + openFolder, new Runnable() {
                public void run() { reset(); }
            });
            button(R.id.a2, "تغییر نام", new Runnable() {
                public void run() { rename(); }
            });
            button(R.id.a3, "حذف پوشه", new Runnable() {
                public void run() {
                    folders().edit().remove(openFolder).apply();
                    reset();
                }
            });
        }
    }

    private void button(int id, String text, final Runnable action) {
        TextView t = findViewById(id);
        t.setText(text);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { action.run(); }
        });
    }

    // ---- Actions ----

    private void click(Object item) {
        if (item instanceof String) {
            if (!selecting) {
                openFolder = (String) item;
                refresh();
            }
            return;
        }
        App a = (App) item;
        if (selecting) {
            if (!selected.remove(a.id)) selected.add(a.id);
            refresh();
            return;
        }
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(a.pkg, a.cls))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            usage().edit().putInt(a.id, usage().getInt(a.id, 0) + 1).apply();
            moveTaskToBack(true);
        } catch (RuntimeException ignored) {
        }
    }

    private void longClick(Object item) {
        if (!(item instanceof App) || selecting) return;
        final App a = (App) item;
        String[] options = {"انتخاب (برای پوشه‌بندی)", "اطلاعات برنامه", "حذف نصب"};
        new AlertDialog.Builder(this).setTitle(a.label)
                .setItems(options, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            selecting = true;
                            selected.add(a.id);
                            refresh();
                        } else {
                            startActivity(new Intent(which == 1
                                    ? Settings.ACTION_APPLICATION_DETAILS_SETTINGS : Intent.ACTION_DELETE,
                                    Uri.parse("package:" + a.pkg)));
                        }
                    }
                }).show();
    }

    private void chooseFolder() {
        if (selected.isEmpty()) return;
        final List<String> names = new ArrayList<>(folders().getAll().keySet());
        Collections.sort(names);
        names.add("+ پوشه جدید");
        new AlertDialog.Builder(this)
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which < names.size() - 1) {
                            move(names.get(which));
                        } else {
                            askName("", new Named() {
                                public void done(String name) { move(name); }
                            });
                        }
                    }
                }).show();
    }

    /** Moves the selected apps into a folder, or out of all folders when target is null. */
    private void move(String target) {
        SharedPreferences.Editor edit = folders().edit();
        for (String name : folders().getAll().keySet()) {
            if (name.equals(target)) continue;
            Set<String> set = members(name);
            if (set.removeAll(selected)) {
                if (set.isEmpty()) edit.remove(name);
                else edit.putStringSet(name, set);
            }
        }
        if (target != null) {
            Set<String> set = members(target);
            set.addAll(selected);
            edit.putStringSet(target, set);
        }
        edit.apply();
        selecting = false;
        selected.clear();
        refresh();
    }

    private void rename() {
        final String old = openFolder;
        askName(old, new Named() {
            public void done(String name) {
                if (name.equals(old)) return;
                Set<String> set = members(old);
                set.addAll(members(name));
                folders().edit().remove(old).putStringSet(name, set).apply();
                openFolder = name;
                refresh();
            }
        });
    }

    private interface Named {
        void done(String name);
    }

    private void askName(String current, final Named result) {
        final EditText field = new EditText(this);
        field.setSingleLine();
        field.setText(current);
        new AlertDialog.Builder(this).setTitle("نام پوشه").setView(field)
                .setPositiveButton("تأیید", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String name = field.getText().toString().trim();
                        if (name.length() > 0) result.done(name);
                    }
                })
                .setNegativeButton("لغو", null).show();
    }

    // ---- Drawing ----

    /** A rounded tile showing the first four icons of the folder. */
    private Drawable folderIcon(String folder) {
        Bitmap b = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF2C2C2E);
        canvas.drawRoundRect(new RectF(0, 0, iconSize, iconSize), iconSize / 4f, iconSize / 4f, paint);
        Set<String> set = members(folder);
        int pad = iconSize / 10, cell = (iconSize - pad * 3) / 2, n = 0;
        for (App a : AppStore.apps) {
            if (n == 4 || !set.contains(a.id)) continue;
            Drawable d = AppStore.icon(this, a, iconSize);
            if (d == null) continue;
            Drawable copy = d.getConstantState().newDrawable();
            int x = pad + (n % 2) * (cell + pad), y = pad + (n / 2) * (cell + pad);
            copy.setBounds(x, y, x + cell, y + cell);
            copy.draw(canvas);
            n++;
        }
        Drawable out = new BitmapDrawable(getResources(), b);
        out.setBounds(0, 0, iconSize, iconSize);
        return out;
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = getLayoutInflater().inflate(R.layout.row, parent, false);
            TextView t = (TextView) v;
            Object item = shown.get(i);
            Drawable icon;
            boolean marked = false;
            if (item instanceof String) {
                t.setText((String) item);
                icon = folderIcon((String) item);
            } else {
                App a = (App) item;
                t.setText(a.label);
                icon = AppStore.icon(MainActivity.this, a, iconSize);
                if (icon == null) {
                    icon = new android.graphics.drawable.ColorDrawable(0);
                    icon.setBounds(0, 0, iconSize, iconSize);
                }
                marked = selected.contains(a.id);
            }
            t.setCompoundDrawables(null, icon, null, null);
            t.setBackgroundColor(marked ? 0x55FF8A00 : 0);
            return t;
        }
    }
}

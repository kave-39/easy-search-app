package ir.sabok.search;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/** The app list and icons, cached in memory and on disk so the screen fills at once. */
final class AppStore {

    static final class App {
        final String pkg, cls, label, name, key, id;
        final long updated;
        volatile int color;
        int score, uses;

        App(String pkg, String cls, String label, long updated, int color) {
            this.pkg = pkg;
            this.cls = cls;
            this.label = label;
            this.updated = updated;
            this.color = color;
            id = pkg + "/" + cls;
            name = Matcher.normalize(label);
            key = Matcher.key(name);
        }
    }

    static List<App> apps = new ArrayList<>();
    static final ConcurrentHashMap<String, Drawable> icons = new ConcurrentHashMap<>();

    private static File listFile(Context c) {
        return new File(c.getCacheDir(), "apps.txt");
    }

    private static File iconFile(Context c, App a) {
        return new File(c.getCacheDir(), "i" + Integer.toHexString(a.id.hashCode()) + "_" + a.updated + ".png");
    }

    /** Small text file, fast enough to read before the first frame. */
    static void readList(Context c) {
        if (!apps.isEmpty()) return;
        List<App> out = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(new FileInputStream(listFile(c)), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) {
                String[] f = line.split("\t", -1);
                if (f.length == 5) {
                    out.add(new App(f[0], f[1], f[2], Long.parseLong(f[3]), Integer.parseInt(f[4])));
                }
            }
        } catch (IOException | NumberFormatException e) {
            return;
        }
        apps = out;
    }

    static void writeList(Context c, List<App> list) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(listFile(c)), "UTF-8")) {
            for (App a : list) {
                w.write(a.pkg + "\t" + a.cls + "\t" + a.label.replace('\t', ' ').replace('\n', ' ')
                        + "\t" + a.updated + "\t" + a.color + "\n");
            }
        } catch (IOException ignored) {
        }
    }

    /** Slow part: ask the system. Call on a background thread. */
    static List<App> query(Context c, List<App> old) {
        PackageManager pm = c.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<App> out = new ArrayList<>();
        for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(c.getPackageName())) continue;
            long updated = 0;
            try {
                updated = pm.getPackageInfo(pkg, 0).lastUpdateTime;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            int color = -1;
            for (App a : old) {
                if (a.pkg.equals(pkg) && a.updated == updated) color = a.color;
            }
            out.add(new App(pkg, r.activityInfo.name, r.loadLabel(pm).toString(), updated, color));
        }
        // Persian-aware alphabetical order.
        final Collator abc = Collator.getInstance(new Locale("fa"));
        Collections.sort(out, new Comparator<App>() {
            public int compare(App x, App y) { return abc.compare(x.name, y.name); }
        });
        return out;
    }

    /** Disk first, system second. Call on a background thread. */
    static void loadIcon(Context c, App a, int size) {
        String memory = a.id + a.updated;
        Drawable d = icons.get(memory);
        if (d == null) {
            File file = iconFile(c, a);
            Bitmap b = BitmapFactory.decodeFile(file.getPath());
            if (b == null) {
                try {
                    PackageManager pm = c.getPackageManager();
                    Drawable source = pm.getActivityIcon(new android.content.ComponentName(a.pkg, a.cls));
                    b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    source.setBounds(0, 0, size, size);
                    source.draw(new Canvas(b));
                } catch (PackageManager.NameNotFoundException e) {
                    return;
                }
                File part = new File(file.getPath() + ".part");
                try (FileOutputStream out = new FileOutputStream(part)) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, out);
                    part.renameTo(file);
                } catch (IOException ignored) {
                }
            }
            d = new BitmapDrawable(c.getResources(), b);
            d.setBounds(0, 0, size, size);
            icons.put(memory, d);
        }
        if (a.color < 0) a.color = IconColor.of(d.getConstantState().newDrawable());
    }

    /** Memory, else the saved file. A small PNG decodes fast enough to do while drawing. */
    static Drawable icon(Context c, App a, int size) {
        String memory = a.id + a.updated;
        Drawable d = icons.get(memory);
        if (d == null) {
            Bitmap b = BitmapFactory.decodeFile(iconFile(c, a).getPath());
            if (b == null) return null;
            d = new BitmapDrawable(c.getResources(), b);
            d.setBounds(0, 0, size, size);
            icons.put(memory, d);
        }
        return d;
    }
}

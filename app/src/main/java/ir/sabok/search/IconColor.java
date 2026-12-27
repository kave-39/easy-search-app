package ir.sabok.search;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

/** Sort key for an icon's main color: red, orange, ... purple, then white to black. */
final class IconColor {
    private static final int SIZE = 24;

    static int of(Drawable icon) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, SIZE, SIZE);
        icon.draw(new Canvas(b));
        float[] weight = new float[12], sum = new float[12], hsv = new float[3];
        float light = 0;
        int solid = 0, colored = 0;
        for (int x = 0; x < SIZE; x++) {
            for (int y = 0; y < SIZE; y++) {
                int p = b.getPixel(x, y);
                if (Color.alpha(p) < 128) continue;
                Color.colorToHSV(p, hsv);
                solid++;
                light += hsv[2];
                if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue;
                colored++;
                // Shift so that all reds fall together at the start.
                float hue = (hsv[0] + 15) % 360;
                int bin = (int) (hue / 30);
                weight[bin] += hsv[1];
                sum[bin] += hue * hsv[1];
            }
        }
        b.recycle();
        if (colored <= solid / 20) {
            return 1000 - (solid == 0 ? 0 : (int) (100 * light / solid));
        }
        int best = 0;
        for (int i = 1; i < 12; i++) if (weight[i] > weight[best]) best = i;
        return (int) (sum[best] / weight[best]);
    }
}

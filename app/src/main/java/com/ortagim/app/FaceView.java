package com.ortagim.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.Random;

/**
 * Yeşil kod yağmurundan oluşan dijital yüz. Konuşurken gözleri parlar ve ağzı oynar,
 * dinlerken gözleri yavaşça nabız gibi atar.
 */
public class FaceView extends View {
    private static final String GLYPHS = "ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎﾏﾐﾑﾒﾓﾔﾕﾖﾗﾘﾙﾚﾛﾜﾝ0123456789:=*+-<>";
    private final Random rnd = new Random();
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float cell;
    private int cols, rows;
    private char[][] grid;
    private float[] drop, speed;

    private boolean speaking, listening;
    private float mouth = 0f, mouthTarget = 0f, eye = 0.25f;
    private long lastMouth = 0, t0 = System.currentTimeMillis();

    private final Runnable tick = new Runnable() {
        @Override public void run() { step(); invalidate(); postDelayed(this, 40); }
    };

    public FaceView(Context c) {
        super(c);
        cell = 13 * getResources().getDisplayMetrics().density;
        txt.setTypeface(Typeface.MONOSPACE);
        txt.setTextSize(cell * 0.95f);
        txt.setTextAlign(Paint.Align.CENTER);
        line.setStyle(Paint.Style.STROKE);
        setBackgroundColor(Color.BLACK);
    }

    public void setSpeaking(boolean on) { speaking = on; }
    public void setListening(boolean on) { listening = on; }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); post(tick); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        cols = Math.max(1, (int) (w / cell) + 1);
        rows = Math.max(1, (int) (h / cell) + 1);
        grid = new char[cols][rows];
        for (int x = 0; x < cols; x++) for (int y = 0; y < rows; y++) grid[x][y] = g();
        drop = new float[cols];
        speed = new float[cols];
        for (int x = 0; x < cols; x++) { drop[x] = rnd.nextFloat() * rows * 2 - rows; speed[x] = 0.25f + rnd.nextFloat() * 0.6f; }
    }

    private char g() { return GLYPHS.charAt(rnd.nextInt(GLYPHS.length())); }

    private void step() {
        if (grid == null) return;
        for (int x = 0; x < cols; x++) {
            drop[x] += speed[x];
            if (drop[x] - 16 > rows) { drop[x] = -rnd.nextInt(rows); speed[x] = 0.25f + rnd.nextFloat() * 0.6f; }
        }
        for (int i = 0; i < cols * rows / 25; i++) grid[rnd.nextInt(cols)][rnd.nextInt(rows)] = g();

        long now = System.currentTimeMillis();
        if (speaking) {
            if (now - lastMouth > 90) { mouthTarget = 0.15f + rnd.nextFloat() * 0.85f; lastMouth = now; }
        } else mouthTarget = 0f;
        mouth += (mouthTarget - mouth) * 0.45f;

        float tt = (now - t0) / 1000f;
        float eyeTarget = speaking ? 0.8f + 0.2f * (float) Math.sin(tt * 14)
                : listening ? 0.5f + 0.25f * (float) Math.sin(tt * 4) : 0.22f + 0.05f * (float) Math.sin(tt * 1.5);
        eye += (eyeTarget - eye) * 0.3f;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (grid == null) return;
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h * 0.52f;
        float ry = h * 0.43f, rx = Math.min(w * 0.30f, ry * 0.74f);

        float eyeY = cy - ry * 0.10f, eyeDx = rx * 0.40f, eyeRx = rx * 0.19f, eyeRy = rx * 0.075f;
        float browY = eyeY - ry * 0.13f;
        float noseTop = eyeY + ry * 0.04f, noseBot = cy + ry * 0.25f;
        float mouthY = cy + ry * 0.47f, mouthRx = rx * 0.36f, mouthRy = rx * 0.025f + mouth * rx * 0.16f;

        for (int x = 0; x < cols; x++) {
            float px = x * cell + cell / 2f;
            for (int y = 0; y < rows; y++) {
                float py = y * cell + cell;
                float dx = (px - cx) / rx, dy = (py - cell / 2f - cy) / ry;
                float d = dx * dx + dy * dy;
                float trail = drop[x] - y;
                int rain = (trail >= 0 && trail < 16) ? (int) (150 * (1 - trail / 16f)) : 0;
                boolean head = trail >= 0 && trail < 1;

                int a;
                if (d < 1f) {
                    float yy = py - cell / 2f;
                    boolean inEye = sq((Math.abs(px - cx) - eyeDx) / (eyeRx * 1.5f)) + sq((yy - eyeY) / (eyeRy * 3.2f)) < 1f;
                    boolean inMouth = sq((px - cx) / mouthRx) + sq((yy - mouthY) / (mouthRy + cell * 0.6f)) < 1f && mouth > 0.08f;
                    if (inEye || inMouth) continue; // göz çukuru / açık ağız karanlık kalır
                    a = 70 + (int) (110 * Math.max(0, d - 0.62f) / 0.38f); // kenarlar parlak: yüz hacmi
                    if (Math.abs(yy - browY) < cell * 0.8f && Math.abs(Math.abs(px - cx) - eyeDx) < eyeRx * 1.3f) a = 230; // kaşlar
                    if (Math.abs(px - cx) < cell * 0.7f && yy > noseTop && yy < noseBot) a = Math.max(a, 170); // burun
                    if (Math.abs(yy - mouthY) < cell * 0.7f && Math.abs(px - cx) < mouthRx * 1.1f) a = Math.max(a, 200); // dudaklar
                    if (Math.abs(yy - (cy + ry * 0.05f)) < cell && Math.abs(Math.abs(px - cx) - rx * 0.62f) < rx * 0.15f) a = Math.max(a, 150); // elmacık
                    a = Math.min(255, a + rain / 3 + (speaking ? 25 : 0));
                    txt.setColor(Color.argb(a, 80, 255, 140));
                } else {
                    if (rain == 0) continue;
                    a = rain / 2;
                    txt.setColor(head ? Color.argb(200, 210, 255, 220) : Color.argb(a, 0, 200, 70));
                }
                c.drawText(String.valueOf(grid[x][y]), px, py, txt);
            }
        }

        // Yüz kenarı ışıması
        RectF oval = new RectF(cx - rx, cy - ry, cx + rx, cy + ry);
        line.setStrokeWidth(cell * 0.9f);
        line.setColor(Color.argb(40, 0, 255, 100));
        c.drawOval(oval, line);
        line.setStrokeWidth(cell * 0.15f);
        line.setColor(Color.argb(140, 120, 255, 170));
        c.drawOval(oval, line);

        // Gözler: konuşurken yanar
        for (int s = -1; s <= 1; s += 2) {
            float ex = cx + s * eyeDx;
            float r = eyeRx * (1.6f + eye * 1.6f);
            int core = Color.argb(255, 230, 255, 240);
            glow.setShader(new RadialGradient(ex, eyeY, r,
                    new int[]{core, Color.argb((int) (220 * eye), 60, 255, 150), Color.argb(0, 0, 255, 100)},
                    new float[]{0f, 0.25f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(ex, eyeY, r, glow);
            glow.setShader(null);
            glow.setColor(Color.argb((int) (120 + 135 * eye), 220, 255, 230));
            c.drawOval(new RectF(ex - eyeRx * 0.55f, eyeY - eyeRy, ex + eyeRx * 0.55f, eyeY + eyeRy), glow);
        }

        // Ağız içi parıltı
        if (mouth > 0.08f) {
            glow.setColor(Color.argb((int) (60 + 120 * mouth), 60, 255, 140));
            c.drawOval(new RectF(cx - mouthRx * 0.8f, mouthY - mouthRy * 0.5f, cx + mouthRx * 0.8f, mouthY + mouthRy * 0.5f), glow);
        }
    }

    private static float sq(float v) { return v * v; }
}

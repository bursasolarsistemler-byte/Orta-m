package com.gardas.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Gardaş'ın yüzü: kod yağmuru içinde parlayan dijital bir yüz.
 * Konuşurken ağzı oynar, gözleri parlar; dinlerken etrafında halka atar;
 * düşünürken gözleri gezinir; devre dışıyken gözleri yarı kapalı; kapalıyken söner.
 */
public class FaceView extends View {
    public static final int OFF = 0, SLEEP = 1, IDLE = 2, HEAR = 3, THINK = 4, SPEAK = 5;

    private final Paint rain = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final RectF r = new RectF();
    private final Path path = new Path();
    private static final String CH = "01アカサタナハマヤラワ0123456789GARDAŞ$#+*<>";
    private float[] drops = new float[0];
    private float[] speed = new float[0];
    private char[][] glyphs = new char[0][];
    private float cw;
    private final long start = SystemClock.uptimeMillis();
    private long nextBlink = 0, blinkAt = -1000;
    private float lookX = 0, lookY = 0;

    public FaceView(Context c) {
        super(c);
        if (Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null);
        rain.setTypeface(Typeface.MONOSPACE);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        fill.setStyle(Paint.Style.FILL);
        dark.setStyle(Paint.Style.FILL);
        dark.setColor(Color.BLACK);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        cw = dp(13);
        rain.setTextSize(cw);
        int cols = Math.max(1, (int) (w / cw) + 1);
        int rows = Math.max(1, (int) (h / cw) + 12);
        drops = new float[cols];
        speed = new float[cols];
        glyphs = new char[cols][rows];
        for (int i = 0; i < cols; i++) {
            drops[i] = rnd.nextInt(rows);
            speed[i] = 0.15f + rnd.nextFloat() * 0.35f;
            for (int j = 0; j < rows; j++) glyphs[i][j] = CH.charAt(rnd.nextInt(CH.length()));
        }
    }

    private int state() {
        Context c = getContext();
        if (Speaker.get(c).isSpeaking()) return SPEAK;
        Core core = Core.get(c);
        if (core.thinking) return THINK;
        if (!G.power(c)) return OFF;
        if (!G.active(c)) return SLEEP;
        if (VoiceService.hearing && core.windowOpen()) return HEAR;
        return IDLE;
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        float t = (now - start) / 1000f;
        int st = state();
        cv.drawColor(Color.BLACK);

        // ---- kod yağmuru ----
        int rainCol = st == OFF ? 0x5A6A6A : st == SLEEP ? 0x1E5AA8 : st == THINK ? 0xC8A000 : 0x19C819;
        float rainSpeed = st == OFF ? 0.25f : st == SPEAK ? 1.6f : 1f;
        for (int i = 0; i < drops.length; i++) {
            char[] g = glyphs[i];
            int head = (int) drops[i];
            for (int k = 0; k < 14; k++) {
                int row = head - k;
                if (row < 0 || row >= g.length) continue;
                int a = k == 0 ? 230 : Math.max(0, 150 - k * 11);
                if (st == OFF) a /= 3;
                rain.setColor(k == 0 ? Color.argb(a, 200, 255, 200) : (a << 24) | rainCol);
                cv.drawText(String.valueOf(g[row]), i * cw, row * cw, rain);
            }
            drops[i] += speed[i] * rainSpeed;
            if (drops[i] * cw > h + 14 * cw) { drops[i] = -rnd.nextInt(20); speed[i] = 0.15f + rnd.nextFloat() * 0.35f; }
            if (rnd.nextInt(30) == 0 && g.length > 0) g[rnd.nextInt(g.length)] = CH.charAt(rnd.nextInt(CH.length()));
        }

        // ---- renk ----
        int col;
        switch (st) {
            case OFF: col = 0xFF5F6B6B; break;
            case SLEEP: col = 0xFF2F7BDB; break;
            case HEAR: col = 0xFF39FF14; break;
            case THINK: col = 0xFFFFC400; break;
            default: col = 0xFF00E5FF;
        }
        float cx = w / 2f, cy = h / 2f, R = Math.min(w, h) * 0.38f;

        // yüzün arkasını karart ki çizgiler okunsun
        dark.setColor(0xCC000000);
        r.set(cx - R * 0.82f, cy - R, cx + R * 0.82f, cy + R * 1.05f);
        cv.drawOval(r, dark);

        float glow = st == SPEAK ? dp(16) + dp(8) * (float) Math.abs(Math.sin(t * 9)) : st == OFF ? 0 : dp(8);
        line.setColor(col);
        line.setStrokeWidth(dp(2.5f));
        if (glow > 0) line.setShadowLayer(glow, 0, 0, col); else line.clearShadowLayer();

        // kafa
        cv.drawOval(r, line);
        // devre çizgileri
        line.setStrokeWidth(dp(1.5f));
        path.reset();
        path.moveTo(cx - R * 0.82f, cy); path.lineTo(cx - R * 0.6f, cy); path.lineTo(cx - R * 0.5f, cy + R * 0.12f);
        path.moveTo(cx + R * 0.82f, cy); path.lineTo(cx + R * 0.6f, cy); path.lineTo(cx + R * 0.5f, cy + R * 0.12f);
        path.moveTo(cx, cy - R); path.lineTo(cx, cy - R * 0.72f);
        path.moveTo(cx - R * 0.35f, cy - R * 0.92f); path.lineTo(cx - R * 0.25f, cy - R * 0.62f); path.lineTo(cx - R * 0.1f, cy - R * 0.62f);
        path.moveTo(cx + R * 0.35f, cy - R * 0.92f); path.lineTo(cx + R * 0.25f, cy - R * 0.62f); path.lineTo(cx + R * 0.1f, cy - R * 0.62f);
        cv.drawPath(path, line);
        fill.setColor(col);
        fill.clearShadowLayer();
        cv.drawCircle(cx - R * 0.5f, cy + R * 0.12f, dp(3), fill);
        cv.drawCircle(cx + R * 0.5f, cy + R * 0.12f, dp(3), fill);
        cv.drawCircle(cx, cy - R * 0.72f, dp(3), fill);

        // ---- gözler ----
        if (now > nextBlink) { blinkAt = now; nextBlink = now + 2500 + rnd.nextInt(3500); }
        float bp = (now - blinkAt) / 170f;
        float open = bp < 1 ? Math.abs(1 - 2 * bp) : 1f;
        if (st == SLEEP) open = 0.18f;
        if (st == OFF) open = 0f;
        float tx = 0, ty = 0;
        if (st == THINK) { tx = (float) Math.cos(t * 2.6) * 0.6f; ty = -0.4f + (float) Math.sin(t * 2.6) * 0.25f; }
        else if (st == HEAR) { tx = 0; ty = 0; }
        else { tx = (float) Math.sin(t * 0.37) * 0.35f; ty = (float) Math.sin(t * 0.23) * 0.15f; }
        lookX += (tx - lookX) * 0.08f;
        lookY += (ty - lookY) * 0.08f;

        float ex = R * 0.33f, ey = cy - R * 0.15f, ew = R * 0.2f, eh = R * 0.12f;
        float eyeGlow = st == SPEAK ? dp(28) : st == HEAR ? dp(20) : st == OFF ? 0 : dp(12);
        for (int s = -1; s <= 1; s += 2) {
            float ecx = cx + s * ex;
            if (open < 0.08f) {
                line.setStrokeWidth(dp(3));
                cv.drawLine(ecx - ew, ey, ecx + ew, ey, line);
                continue;
            }
            fill.setColor(col);
            if (eyeGlow > 0) fill.setShadowLayer(eyeGlow, 0, 0, col);
            r.set(ecx - ew, ey - eh * open, ecx + ew, ey + eh * open);
            cv.drawOval(r, fill);
            fill.clearShadowLayer();
            // göz bebeği
            dark.setColor(0xFF001014);
            float pr = eh * 0.55f * Math.min(1f, open * 1.4f);
            cv.drawCircle(ecx + lookX * ew * 0.45f, ey + lookY * eh * 0.5f, pr, dark);
            fill.setColor(Color.WHITE);
            cv.drawCircle(ecx + lookX * ew * 0.45f - pr * 0.35f, ey + lookY * eh * 0.5f - pr * 0.35f, pr * 0.28f, fill);
        }
        // kaşlar
        line.setStrokeWidth(dp(3));
        float browLift = st == HEAR ? R * 0.05f : st == THINK ? R * 0.03f : 0;
        for (int s = -1; s <= 1; s += 2) {
            float ecx = cx + s * ex;
            float inner = ey - R * 0.2f - browLift + (st == SLEEP || st == OFF ? R * 0.03f : 0);
            float outer = ey - R * 0.24f - browLift;
            cv.drawLine(ecx - s * ew * 0.9f, inner, ecx + s * ew * 0.9f, outer, line);
        }

        // ---- ağız ----
        float my = cy + R * 0.48f, mw = R * 0.34f;
        line.setStrokeWidth(dp(3));
        if (st == SPEAK) {
            float a = (0.25f + 0.75f * Math.abs((float) (Math.sin(t * 13) * Math.sin(t * 7.1 + 1)))) * R * 0.17f;
            float ww = mw * (0.75f + 0.25f * (float) Math.abs(Math.sin(t * 5.3)));
            r.set(cx - ww, my - a / 2, cx + ww, my + a / 2);
            dark.setColor(0xFF001014);
            cv.drawRoundRect(r, a / 2, a / 2, dark);
            cv.drawRoundRect(r, a / 2, a / 2, line);
            // ses çubukları
            fill.setColor(col);
            int bars = 7;
            for (int i = 0; i < bars; i++) {
                float bx = cx - ww * 0.7f + i * (ww * 1.4f / (bars - 1));
                float bh = a * 0.35f * (0.3f + (float) Math.abs(Math.sin(t * (9 + i) + i)));
                cv.drawRect(bx - dp(1.5f), my - bh / 2, bx + dp(1.5f), my + bh / 2, fill);
            }
        } else if (st == OFF || st == SLEEP) {
            cv.drawLine(cx - mw * 0.6f, my, cx + mw * 0.6f, my, line);
        } else {
            r.set(cx - mw, my - R * 0.12f, cx + mw, my + R * 0.08f);
            cv.drawArc(r, 20, 140, false, line);
        }

        // ---- dinleme halkası ----
        if (st == HEAR || st == IDLE) {
            float pulse = (t % 1.6f) / 1.6f;
            int a = (int) ((st == HEAR ? 160 : 50) * (1 - pulse));
            line.clearShadowLayer();
            line.setStrokeWidth(dp(2));
            line.setColor((a << 24) | (col & 0xFFFFFF));
            r.set(cx - R * (0.9f + 0.25f * pulse), cy - R * (1.08f + 0.25f * pulse),
                    cx + R * (0.9f + 0.25f * pulse), cy + R * (1.13f + 0.25f * pulse));
            cv.drawOval(r, line);
        }
        if (st == SLEEP) {
            rain.setColor(0xCC2F7BDB);
            float zt = t % 2.4f;
            rain.setTextSize(dp(16 + zt * 6));
            cv.drawText("z", cx + R * 0.6f + zt * dp(12), cy - R * 0.7f - zt * dp(18), rain);
            rain.setTextSize(cw);
        }

        postInvalidateDelayed(33);
    }
}

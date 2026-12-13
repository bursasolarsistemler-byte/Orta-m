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

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Nokta bulutundan oluşan dijital yüz. Üzerinde ağ örgüsü, etrafında ışıklı düğümlere
 * uzanan çizgiler ve kod panelleri var. Konuşurken çizgiler dalgalanır, veri akar,
 * ağız oynar ve gözler parlar; dinlerken etrafında nabız gibi bir halka atar.
 */
public class FaceView extends View {
    private final Random rnd = new Random(7);
    private final float dp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mono = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Yüz noktaları (baş koordinatı: genişlik ~1.5, yükseklik ~2.1)
    private int n;
    private float[] pu, pv, pz, pa;
    // Ağ düğümleri ve kenarları
    private int[] nodes;
    private int[] ea, eb;
    // Dış düğümler
    private int na = 34;
    private float[] aAng, aR, aPh, aSize, aBend, aSpeed;
    private int[] aFrom;
    private boolean[] aRing;
    // Kod panelleri
    private static class Panel { float x, y, w, h; String[] lines; int color; }
    private final List<Panel> panels = new ArrayList<>();
    private static final String[] TOK = {"fn", "node", "sync()", "=>", "{", "}", "[x]", "0x3f", "core.mem", "voice.tr", "link",
            "::", "<>", "λ", "σ", "Δ", "map(", ")", "ai.think", "load", "ok", "1024", "buf", "net.ping", "emo=+1", "learn", "ctx"};

    private boolean speaking, listening;
    private float level = 0f, mouth = 0f, mouthTarget = 0f, listenLvl = 0f;
    private long lastMouth = 0, t0 = System.currentTimeMillis(), lastPanel = 0;

    private float[] ptsBuf, lineBuf, nodeBuf;

    private final Runnable tick = new Runnable() {
        @Override public void run() { step(); invalidate(); postDelayed(this, 33); }
    };

    public FaceView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);
        mono.setTypeface(Typeface.MONOSPACE);
        mono.setTextSize(9.5f * dp);
        p.setStrokeCap(Paint.Cap.ROUND);
        build();
    }

    public void setSpeaking(boolean on) { speaking = on; }
    public void setListening(boolean on) { listening = on; }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); post(tick); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }

    // ---------- Yüz modeli ----------

    private static float headHalfWidth(float v) {
        float a;
        if (v < 0.1f) {
            float k = (0.1f - v) / 1.1f;
            a = 0.74f * (float) Math.sqrt(Math.max(0, 1 - k * k));
        } else {
            a = 0.74f - 0.30f * (float) Math.pow((v - 0.1f) / 0.95f, 1.6f);
            if (v > 0.8f) {
                float k = (v - 0.8f) / 0.27f;
                a *= (float) Math.sqrt(Math.max(0, 1 - k * k));
            }
        }
        return a;
    }

    private static float sq(float x) { return x * x; }

    /** -1 = nokta yok, aksi halde parlaklık (0..1). */
    private static float shade(float u, float v) {
        float a = headHalfWidth(v);
        boolean inHead = a > 0.01f && Math.abs(u) < a && v > -1f && v < 1.07f;
        boolean inEar = sq((Math.abs(u) - 0.76f) / 0.08f) + sq((v - 0.12f) / 0.17f) < 1f;
        if (!inHead && !inEar) return -1;
        if (inEar && !inHead) return 0.45f;
        float b = 0.25f;
        float edge = Math.abs(u) / a;
        b += 0.45f * Math.max(0, edge - 0.72f) / 0.28f;
        if (v < -0.5f) b += 0.12f * (-0.5f - v);
        float de = sq((Math.abs(u) - 0.3f) / 0.17f) + sq((v - 0.02f) / 0.085f);
        if (de < 0.45f) return -1;                  // göz
        if (de < 1.4f) b -= 0.22f;                  // göz çukuru
        if (v > -0.17f && v < -0.08f && Math.abs(u) > 0.1f && Math.abs(u) < 0.5f) b += 0.35f; // kaş
        if (Math.abs(u) < 0.055f && v > -0.05f && v < 0.36f) b += 0.32f;                       // burun sırtı
        if (sq(u / 0.12f) + sq((v - 0.37f) / 0.055f) < 1f) b += 0.28f;                         // burun ucu
        if (sq((Math.abs(u) - 0.065f) / 0.035f) + sq((v - 0.41f) / 0.022f) < 1f) b -= 0.3f;    // burun delikleri
        if (sq((Math.abs(u) - 0.45f) / 0.16f) + sq((v - 0.22f) / 0.11f) < 1f) b += 0.18f;      // elmacık
        if (Math.abs(u) < 0.23f && Math.abs(v - 0.595f) < 0.012f) return -1;                  // ağız çizgisi
        if (Math.abs(u) < 0.22f && v > 0.555f && v < 0.585f) b += 0.22f;                      // üst dudak
        if (Math.abs(u) < 0.2f && v > 0.605f && v < 0.66f) b += 0.3f;                          // alt dudak
        if (sq(u / 0.2f) + sq((v - 0.88f) / 0.1f) < 1f) b += 0.2f;                             // çene
        if (Math.abs(Math.abs(u) - 0.12f) < 0.05f && v > 0.42f && v < 0.56f) b -= 0.1f;        // nazolabial
        return Math.max(0.05f, Math.min(1f, b));
    }

    private void build() {
        int target = 3400;
        float[] u = new float[target], v = new float[target], a = new float[target];
        int c = 0, guard = 0;
        while (c < target && guard++ < 200000) {
            float x = rnd.nextFloat() * 1.8f - 0.9f, y = rnd.nextFloat() * 2.1f - 1.02f;
            float b = shade(x, y);
            if (b < 0) continue;
            if (rnd.nextFloat() > 0.3f + b * 0.8f) continue;
            u[c] = x; v[c] = y; a[c] = b; c++;
        }
        n = c;
        pu = u; pv = v; pa = a; pz = new float[n];
        for (int i = 0; i < n; i++) {
            float hw = Math.max(0.05f, headHalfWidth(pv[i]));
            pz[i] = (float) Math.sqrt(Math.max(0, 1 - sq(Math.min(1f, Math.abs(pu[i]) / hw))));
        }

        // Ağ düğümleri: aralıklı seçilmiş noktalar
        List<Integer> nl = new ArrayList<>();
        for (int i = 0; i < n && nl.size() < 150; i++) {
            if (pa[i] < 0.3f) continue;
            boolean ok = true;
            for (int j : nl) if (sq(pu[i] - pu[j]) + sq(pv[i] - pv[j]) < 0.011f) { ok = false; break; }
            if (ok) nl.add(i);
        }
        nodes = new int[nl.size()];
        for (int i = 0; i < nodes.length; i++) nodes[i] = nl.get(i);
        List<int[]> edges = new ArrayList<>();
        for (int i = 0; i < nodes.length; i++) {
            float[] best = {9, 9, 9};
            int[] bi = {-1, -1, -1};
            for (int j = 0; j < nodes.length; j++) {
                if (i == j) continue;
                float d = sq(pu[nodes[i]] - pu[nodes[j]]) + sq(pv[nodes[i]] - pv[nodes[j]]);
                for (int k = 0; k < 3; k++) if (d < best[k]) {
                    for (int m = 2; m > k; m--) { best[m] = best[m - 1]; bi[m] = bi[m - 1]; }
                    best[k] = d; bi[k] = j; break;
                }
            }
            for (int k = 0; k < 3; k++) if (bi[k] > i && best[k] < 0.09f) edges.add(new int[]{i, bi[k]});
        }
        ea = new int[edges.size()];
        eb = new int[edges.size()];
        for (int i = 0; i < ea.length; i++) { ea[i] = edges.get(i)[0]; eb[i] = edges.get(i)[1]; }

        // Dış düğümler
        aAng = new float[na]; aR = new float[na]; aPh = new float[na]; aSize = new float[na];
        aBend = new float[na]; aSpeed = new float[na]; aFrom = new int[na]; aRing = new boolean[na];
        for (int i = 0; i < na; i++) {
            float ang = (float) (2 * Math.PI * i / na + (rnd.nextFloat() - 0.5f) * 0.12f);
            aAng[i] = ang;
            aR[i] = 1.2f + rnd.nextFloat() * 0.5f;
            aPh[i] = rnd.nextFloat() * 6.28f;
            aSize[i] = (3.5f + rnd.nextFloat() * 4.5f) * dp;
            aBend[i] = (rnd.nextFloat() - 0.5f) * 0.5f;
            aSpeed[i] = 0.15f + rnd.nextFloat() * 0.25f;
            aRing[i] = rnd.nextFloat() < 0.3f;
            float cx = (float) Math.cos(ang), cy = (float) Math.sin(ang);
            float best = -9; int bi = 0;
            for (int j = 0; j < nodes.length; j++) {
                float d = pu[nodes[j]] * cx + pv[nodes[j]] * cy * 0.75f;
                if (d > best) { best = d; bi = j; }
            }
            aFrom[i] = bi;
        }
        ptsBuf = new float[n * 2];
        lineBuf = new float[Math.max(4, ea.length * 4)];
        nodeBuf = new float[nodes.length * 2];
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        panels.clear();
        float s = scale(w, h), cx = w / 2f, cy = h * 0.5f;
        RectF head = new RectF(cx - 0.95f * s, cy - 1.1f * s, cx + 0.95f * s, cy + 1.15f * s);
        Random r = new Random(3);
        for (int tries = 0; tries < 400 && panels.size() < 12; tries++) {
            Panel pn = new Panel();
            pn.lines = new String[2 + r.nextInt(2)];
            for (int i = 0; i < pn.lines.length; i++) pn.lines[i] = codeLine(r);
            float tw = 0;
            for (String l : pn.lines) tw = Math.max(tw, mono.measureText(l));
            pn.w = tw + 8 * dp;
            pn.h = pn.lines.length * 11.5f * dp + 6 * dp;
            pn.x = r.nextFloat() * Math.max(1, w - pn.w);
            pn.y = r.nextFloat() * Math.max(1, h - pn.h);
            RectF rr = new RectF(pn.x, pn.y, pn.x + pn.w, pn.y + pn.h);
            if (RectF.intersects(rr, head)) continue;
            boolean clash = false;
            for (Panel o : panels) if (RectF.intersects(rr, new RectF(o.x - 6 * dp, o.y - 6 * dp, o.x + o.w + 6 * dp, o.y + o.h + 6 * dp))) { clash = true; break; }
            if (clash) continue;
            pn.color = r.nextBoolean() ? Color.rgb(120, 220, 255) : Color.rgb(205, 140, 255);
            panels.add(pn);
        }
    }

    private String codeLine(Random r) {
        StringBuilder sb = new StringBuilder();
        int k = 2 + r.nextInt(3);
        for (int i = 0; i < k; i++) { if (i > 0) sb.append(' '); sb.append(TOK[r.nextInt(TOK.length)]); }
        return sb.toString();
    }

    private static float scale(float w, float h) { return Math.min(w / 3.0f, h / 2.55f); }

    private void step() {
        long now = System.currentTimeMillis();
        level += ((speaking ? 1f : 0f) - level) * 0.12f;
        listenLvl += ((listening ? 1f : 0f) - listenLvl) * 0.1f;
        if (speaking) {
            if (now - lastMouth > 85) { mouthTarget = 0.15f + rnd.nextFloat() * 0.85f; lastMouth = now; }
        } else mouthTarget = 0f;
        mouth += (mouthTarget - mouth) * 0.4f;
        if (now - lastPanel > (speaking ? 150 : 500) && !panels.isEmpty()) {
            Panel pn = panels.get(rnd.nextInt(panels.size()));
            pn.lines[rnd.nextInt(pn.lines.length)] = codeLine(rnd);
            lastPanel = now;
        }
    }

    // ---------- Çizim ----------

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w < 10 || h < 10) return;
        float t = (System.currentTimeMillis() - t0) / 1000f;
        float s = scale(w, h), cx = w / 2f, cy = h * 0.5f;

        // ızgara
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1);
        p.setColor(Color.argb(22, 120, 140, 255));
        float g = 36 * dp;
        for (float x = (w / 2f) % g; x < w; x += g) c.drawLine(x, 0, x, h, p);
        for (float y = (h / 2f) % g; y < h; y += g) c.drawLine(0, y, w, y, p);

        // kod panelleri
        for (Panel pn : panels) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.8f * dp);
            p.setColor(Color.argb(70 + (int) (60 * level), Color.red(pn.color), Color.green(pn.color), Color.blue(pn.color)));
            c.drawRect(pn.x, pn.y, pn.x + pn.w, pn.y + pn.h, p);
            mono.setColor(Color.argb(150 + (int) (80 * level), Color.red(pn.color), Color.green(pn.color), Color.blue(pn.color)));
            for (int i = 0; i < pn.lines.length; i++) c.drawText(pn.lines[i], pn.x + 4 * dp, pn.y + 4 * dp + (i + 1) * 11.5f * dp - 2 * dp, mono);
        }

        // baş dönüşü
        float yaw = 0.1f * (float) Math.sin(t * 0.33f) + level * 0.025f * (float) Math.sin(t * 2.7f);
        float pitch = 0.04f * (float) Math.sin(t * 0.47f);
        float cosY = (float) Math.cos(yaw), sinY = (float) Math.sin(yaw);

        // noktalar: 3 parlaklık grubu
        p.setStyle(Paint.Style.FILL);
        for (int bin = 0; bin < 3; bin++) {
            int k = 0;
            for (int i = 0; i < n; i++) {
                float b = pa[i] * (0.7f + 0.3f * pz[i]);
                int bi = b < 0.35f ? 0 : b < 0.6f ? 1 : 2;
                if (bi != bin) continue;
                ptsBuf[k++] = px(i, cx, s, cosY, sinY);
                ptsBuf[k++] = py(i, cy, s, pitch);
            }
            p.setStrokeWidth((1.2f + bin * 0.5f) * dp);
            int al = bin == 0 ? 95 : bin == 1 ? 165 : 235;
            p.setColor(Color.argb(Math.min(255, al + (int) (20 * level)), 225, 230, 240));
            c.drawPoints(ptsBuf, 0, k, p);
        }

        // ağ örgüsü
        int k = 0;
        for (int e = 0; e < ea.length; e++) {
            int i = nodes[ea[e]], j = nodes[eb[e]];
            lineBuf[k++] = px(i, cx, s, cosY, sinY); lineBuf[k++] = py(i, cy, s, pitch);
            lineBuf[k++] = px(j, cx, s, cosY, sinY); lineBuf[k++] = py(j, cy, s, pitch);
        }
        p.setStrokeWidth(0.8f * dp);
        p.setColor(Color.argb(80 + (int) (70 * level), 235, 240, 255));
        c.drawLines(lineBuf, 0, k, p);
        for (int i = 0; i < nodes.length; i++) {
            nodeBuf[i * 2] = px(nodes[i], cx, s, cosY, sinY);
            nodeBuf[i * 2 + 1] = py(nodes[i], cy, s, pitch);
        }
        p.setStrokeWidth(3.2f * dp);
        p.setColor(Color.argb(240, 255, 255, 255));
        c.drawPoints(nodeBuf, p);

        // dış çizgiler ve düğümler
        float[] seg = new float[8];
        for (int i = 0; i < na; i++) {
            float wave = (float) Math.sin(t * (1.1f + 5f * level) + aPh[i]);
            float r = aR[i] + wave * (0.02f + 0.09f * level);
            float ang = aAng[i] + aBend[i] * 0.1f * (float) Math.sin(t * 0.8f + aPh[i]) * (1 + 2 * level);
            int fi = nodes[aFrom[i]];
            float x0 = px(fi, cx, s, cosY, sinY), y0 = py(fi, cy, s, pitch);
            float mr = 1.0f + 0.05f * wave * level;
            float x1 = cx + s * mr * (float) Math.cos(aAng[i]) * 0.95f, y1 = cy + s * mr * (float) Math.sin(aAng[i]) * 1.15f;
            float x2 = cx + s * r * (float) Math.cos(ang + aBend[i] * 0.35f), y2 = cy + s * r * 1.12f * (float) Math.sin(ang + aBend[i] * 0.35f);
            p.setStrokeWidth((0.9f + 0.6f * level) * dp);
            p.setColor(Color.argb(110 + (int) (110 * level), 220, 225, 240));
            seg[0] = x0; seg[1] = y0; seg[2] = x1; seg[3] = y1; seg[4] = x1; seg[5] = y1; seg[6] = x2; seg[7] = y2;
            c.drawLines(seg, p);

            // akan veri noktası
            float f = (t * (aSpeed[i] + 0.9f * level) + aPh[i]) % 1f;
            float qx, qy;
            if (f < 0.5f) { float q = f * 2; qx = x2 + (x1 - x2) * q; qy = y2 + (y1 - y2) * q; }
            else { float q = (f - 0.5f) * 2; qx = x1 + (x0 - x1) * q; qy = y1 + (y0 - y1) * q; }
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(140 + (int) (115 * level), 255, 190, 230));
            c.drawCircle(qx, qy, (1.6f + 1.2f * level) * dp, p);

            float rad = aSize[i] * (1 + 0.25f * level * (0.5f + 0.5f * wave));
            if (aRing[i]) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f * dp);
                p.setColor(Color.argb(170, 190, 200, 215));
                c.drawCircle(x2, y2, rad, p);
            } else {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb(45 + (int) (70 * level), 240, 140, 210));
                c.drawCircle(x2, y2, rad * 1.9f, p);
                p.setColor(Color.argb(235, 245, 185, 220));
                c.drawCircle(x2, y2, rad, p);
                p.setColor(Color.argb(200, 255, 240, 250));
                c.drawCircle(x2 - rad * 0.3f, y2 - rad * 0.3f, rad * 0.35f, p);
            }
            p.setStyle(Paint.Style.STROKE);
        }

        // gözler
        float eyeGlow = Math.max(level, 0.5f * listenLvl) * (0.8f + 0.2f * (float) Math.sin(t * 9));
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            float eu = sgn * 0.3f, ev = 0.02f;
            float ex = cx + s * (eu * cosY + 0.55f * sinY * 0.35f), ey = cy + s * (ev + pitch * 0.3f);
            float erx = 0.12f * s, ery = 0.055f * s;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(230, 8, 10, 18));
            c.drawOval(new RectF(ex - erx, ey - ery, ex + erx, ey + ery), p);
            float gr = erx * (1.2f + 2.2f * eyeGlow);
            if (gr > 1) {
                glow.setShader(new RadialGradient(ex, ey, gr,
                        new int[]{Color.argb((int) (255 * Math.min(1, 0.25f + eyeGlow)), 230, 250, 255),
                                Color.argb((int) (180 * eyeGlow), 90, 200, 255), Color.argb(0, 60, 120, 255)},
                        new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
                c.drawCircle(ex, ey, gr, glow);
                glow.setShader(null);
            }
            p.setColor(Color.argb(170 + (int) (85 * eyeGlow), 200, 235, 255));
            c.drawCircle(ex, ey, ery * 0.55f, p);
        }

        // dinleme halkası
        if (listenLvl > 0.02f) {
            float pr = 1.12f + 0.05f * (float) Math.sin(t * 4);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.4f * dp);
            p.setColor(Color.argb((int) (120 * listenLvl), 100, 220, 255));
            c.drawOval(new RectF(cx - s * 0.95f * pr, cy - s * 1.12f * pr, cx + s * 0.95f * pr, cy + s * 1.16f * pr), p);
        }
    }

    private float px(int i, float cx, float s, float cosY, float sinY) {
        return cx + s * (pu[i] * cosY + pz[i] * 0.35f * sinY);
    }

    private float py(int i, float cy, float s, float pitch) {
        float v = pv[i];
        if (mouth > 0.01f && v > 0.5f && v < 0.75f && Math.abs(pu[i]) < 0.3f) {
            float f = 1 - Math.abs(pu[i]) / 0.3f;
            v += (v < 0.595f ? -0.35f : 1f) * mouth * 0.06f * f * (v < 0.595f ? 1 : (1 - (v - 0.6f) / 0.15f));
        }
        return cy + s * (v + pitch * pz[i] * 0.3f);
    }
}

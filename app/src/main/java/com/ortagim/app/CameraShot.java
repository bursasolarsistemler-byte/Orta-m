package com.ortagim.app;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Arka kamerayla ekransız tek fotoğraf çeker (önce 1,2 sn ışığa alışır). */
public class CameraShot {
    public interface Done { void onPhoto(byte[] jpeg); }

    public static void take(Context ctx, Done done) {
        HandlerThread th = new HandlerThread("cam");
        th.start();
        Handler h = new Handler(th.getLooper());
        final boolean[] sent = {false};
        final Object[] holder = new Object[3]; // device, reader, surfaceTexture
        Runnable fail = () -> finish(done, null, sent, holder, th);
        h.postDelayed(fail, 9000);
        try {
            CameraManager cm = ctx.getSystemService(CameraManager.class);
            String id = null;
            for (String c : cm.getCameraIdList()) {
                Integer f = cm.getCameraCharacteristics(c).get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraCharacteristics.LENS_FACING_BACK) { id = c; break; }
            }
            if (id == null && cm.getCameraIdList().length > 0) id = cm.getCameraIdList()[0];
            if (id == null) { h.post(fail); return; }
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size best = new Size(1280, 960);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
                long bestDiff = Long.MAX_VALUE;
                for (Size s : sizes) {
                    long diff = Math.abs((long) s.getWidth() * s.getHeight() - 1600L * 1200L);
                    if (diff < bestDiff) { bestDiff = diff; best = s; }
                }
            }
            ImageReader reader = ImageReader.newInstance(best.getWidth(), best.getHeight(), ImageFormat.JPEG, 2);
            holder[1] = reader;
            reader.setOnImageAvailableListener(r -> {
                byte[] bytes = null;
                try (Image img = r.acquireLatestImage()) {
                    if (img != null) {
                        ByteBuffer b = img.getPlanes()[0].getBuffer();
                        bytes = new byte[b.remaining()];
                        b.get(bytes);
                    }
                } catch (Exception ignored) { }
                h.removeCallbacks(fail);
                finish(done, bytes, sent, holder, th);
            }, h);
            SurfaceTexture st = new SurfaceTexture(10);
            st.setDefaultBufferSize(640, 480);
            holder[2] = st;
            Surface preview = new Surface(st);
            final Integer orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);

            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice dev) {
                    holder[0] = dev;
                    try {
                        dev.createCaptureSession(Arrays.asList(preview, reader.getSurface()), new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession s) {
                                try {
                                    CaptureRequest.Builder pb = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                    pb.addTarget(preview);
                                    pb.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                    pb.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                    s.setRepeatingRequest(pb.build(), null, h);
                                    h.postDelayed(() -> {
                                        try {
                                            CaptureRequest.Builder cb = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                            cb.addTarget(reader.getSurface());
                                            cb.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                            cb.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                            cb.set(CaptureRequest.JPEG_ORIENTATION, orient == null ? 90 : orient);
                                            cb.set(CaptureRequest.JPEG_QUALITY, (byte) 85);
                                            s.capture(cb.build(), null, h);
                                        } catch (Exception e) { h.post(fail); }
                                    }, 1200);
                                } catch (Exception e) { h.post(fail); }
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s) { h.post(fail); }
                        }, h);
                    } catch (Exception e) { h.post(fail); }
                }
                @Override public void onDisconnected(CameraDevice dev) { dev.close(); h.post(fail); }
                @Override public void onError(CameraDevice dev, int e) { dev.close(); h.post(fail); }
            }, h);
        } catch (SecurityException e) {
            h.post(fail);
        } catch (Exception e) {
            h.post(fail);
        }
    }

    private static synchronized void finish(Done done, byte[] bytes, boolean[] sent, Object[] holder, HandlerThread th) {
        if (sent[0]) return;
        sent[0] = true;
        try { if (holder[0] != null) ((CameraDevice) holder[0]).close(); } catch (Exception ignored) { }
        try { if (holder[1] != null) ((ImageReader) holder[1]).close(); } catch (Exception ignored) { }
        try { if (holder[2] != null) ((SurfaceTexture) holder[2]).release(); } catch (Exception ignored) { }
        try { done.onPhoto(bytes); } catch (Exception ignored) { }
        th.quitSafely();
    }
}

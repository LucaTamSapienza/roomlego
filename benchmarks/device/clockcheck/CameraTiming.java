package it.roomlego.clockcheck;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.*;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Size;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Opt-in test. Read only image timestamps and release each buffer immediately. */
public final class CameraTiming extends Check {
    private final CountDownLatch end = new CountDownLatch(1);
    private final long[] frameDelays = new long[100];
    private final long[] monoDelays = new long[100];
    private int frames;
    private volatile CameraDevice camera;
    private volatile String issue = "none";
    private volatile boolean stopped;
    private ImageReader sink;
    private Handler handler;

    private void fail(String error) { issue = error; end.countDown(); }

    private synchronized void timestamp(ImageReader reader) {
        if (stopped || frames == frameDelays.length) return;
        try (Image image = reader.acquireLatestImage()) {
            if (image == null) return;
            final long stamp = image.getTimestamp();
            frameDelays[frames] = SystemClock.elapsedRealtimeNanos() - stamp;
            monoDelays[frames] = System.nanoTime() - stamp;
            if (++frames == frameDelays.length) end.countDown();
        } catch (IllegalStateException closed) { if (!stopped) fail("reader"); }
    }

    private final CameraDevice.StateCallback state = new CameraDevice.StateCallback() {
        public void onOpened(CameraDevice opened) {
            camera = opened;
            if (stopped) { opened.close(); return; }
            try {
                opened.createCaptureSession(Collections.singletonList(sink.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        public void onConfigured(CameraCaptureSession session) {
                            if (stopped) { session.close(); return; }
                            try {
                                CaptureRequest.Builder preview = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                preview.addTarget(sink.getSurface());
                                session.setRepeatingRequest(preview.build(), null, handler);
                            } catch (Exception e) { fail(e.getClass().getSimpleName()); }
                        }
                        public void onConfigureFailed(CameraCaptureSession session) { fail("configuration"); }
                    }, handler);
            } catch (Exception e) { fail(e.getClass().getSimpleName()); }
        }
        public void onDisconnected(CameraDevice device) { device.close(); fail("disconnected"); }
        public void onError(CameraDevice device,int error) { device.close(); fail("device_" + error); }
    };

    @Override public void onStart() {
        Context ctx = getTargetContext();
        CameraManager cameras = (CameraManager)ctx.getSystemService(Context.CAMERA_SERVICE);
        SensorManager mgr = (SensorManager)ctx.getSystemService(Context.SENSOR_SERVICE);
        HandlerThread thread = new HandlerThread("Camera timing");
        thread.start();
        handler = new Handler(thread.getLooper());
        Bundle result = new Bundle();
        try {
            Sensor sensor = mgr.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (sensor == null) sensor = mgr.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            mgr.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, handler);
            for (String id : cameras.getCameraIdList()) {
                CameraCharacteristics info = cameras.getCameraCharacteristics(id);
                if (info.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) continue;
                Size[] sizes = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                                   .getOutputSizes(ImageFormat.YUV_420_888);
                Size selected = sizes[0];
                for (Size s : sizes) {
                    if (Math.abs(s.getWidth()-1280)+Math.abs(s.getHeight()-960)
                        < Math.abs(selected.getWidth()-1280)+Math.abs(selected.getHeight()-960)) selected=s;
                }
                sink=ImageReader.newInstance(selected.getWidth(),selected.getHeight(),ImageFormat.YUV_420_888,3);
                sink.setOnImageAvailableListener(this::timestamp,handler);
                cameras.openCamera(id,state,handler);
                end.await(5,TimeUnit.SECONDS);
                break;
            }
        } catch (Exception e) { fail(e.getClass().getSimpleName()); }
        finally {
            stopped = true;
            if (camera != null) camera.close();
            if (sink != null) sink.close();
            mgr.unregisterListener(this);
            thread.quitSafely();
        }
        result.putString("sensor",summary());
        result.putString("camera",cameraSummary());
        finish(frames>5 ? -1 : 0,result);
    }

    private synchronized String cameraSummary() {
        if (frames==0) return "no frames, " + issue;
        Arrays.sort(frameDelays,0,frames);
        Arrays.sort(monoDelays,0,frames);
        return String.format(Locale.US, "n=%d elapsed_delta_ms min=%.2f p10=%.2f p50=%.2f p90=%.2f mono_p50=%.2f status=%s",
                frames,frameDelays[0]/1e6,frameDelays[frames/10]/1e6,frameDelays[frames/2]/1e6,
                frameDelays[frames*9/10]/1e6,monoDelays[frames/2]/1e6,issue);
    }
}

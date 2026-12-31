package it.roomlego.clockcheck;

import android.app.Instrumentation;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Aggregate callback timing only. No permissions, no images or motion values. */
public class Check extends Instrumentation implements SensorEventListener {
    private final long[] delay = new long[240];
    private final long[] gaps = new long[delay.length];
    private final CountDownLatch done = new CountDownLatch(1);
    private int count = 0;
    private long previous = 0;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        SensorManager mgr = (SensorManager) getTargetContext().getSystemService(Context.SENSOR_SERVICE);
        Sensor rotation = mgr.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (rotation == null) rotation = mgr.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        HandlerThread thread = new HandlerThread("Timing");
        thread.start();
        try {
            if (rotation != null && mgr.registerListener(this, rotation, SensorManager.SENSOR_DELAY_GAME,
                    new Handler(thread.getLooper()))) done.await(7, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } finally {
            mgr.unregisterListener(this);
            thread.quitSafely();
        }
        Bundle result = new Bundle();
        result.putString("timing", summary());
        finish(count >= 30 ? -1 : 0, result);
    }

    protected synchronized String summary() {
        if (count < 2) return "insufficient samples";
        long[] times = Arrays.copyOf(delay, count);
        Arrays.sort(times);
        long[] distances = Arrays.copyOfRange(gaps, 1, count);
        Arrays.sort(distances);
        return String.format(Locale.US, "n=%d delta_ms min=%.2f p10=%.2f p50=%.2f p90=%.2f interval_ms p50=%.2f",
                count, times[0]/1e6, times[count/10]/1e6, times[count/2]/1e6, times[count*9/10]/1e6,
                distances[(count-1)/2]/1e6);
    }

    @Override public synchronized void onSensorChanged(SensorEvent event) {
        if (count == delay.length) return;
        delay[count] = SystemClock.elapsedRealtimeNanos() - event.timestamp;
        gaps[count] = event.timestamp - previous;
        previous = event.timestamp;
        if (++count == delay.length) done.countDown();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int value) {}
}

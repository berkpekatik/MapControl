package com.mapcontrol.dvr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.MediaExtractor;
import android.media.MediaFormat;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mapcontrol.ProcessRole;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** CPU kayit yolu (varsayilan): kamera olmadan da cozulebilir MP4 uretir. Yalnizca emulatorde calistir. */
@RunWith(AndroidJUnit4.class)
public class CameraRecorderCpuTest {

    private Object previousRole;

    /** Kamera kodu yalniz :cam surecinde calisir; test sureci o rolu ustlenir. */
    @Before
    public void actAsCamProcess() throws Exception {
        Field f = roleField();
        previousRole = f.get(null);
        f.set(null, ProcessRole.CAM);
    }

    @After
    public void restoreRole() throws Exception {
        roleField().set(null, previousRole);
    }

    private static Field roleField() throws Exception {
        Field f = ProcessRole.class.getDeclaredField("cached");
        f.setAccessible(true);
        return f;
    }

    /** Donanim kodlayicisi duzeni: ic ice UV (NV12) ve satir sonu dolgusu. */
    @Test
    public void copiesIntoPaddedNv12() {
        int w = 960, h = 600, stride = 1024;
        ByteBuffer src = ByteBuffer.allocateDirect(w * h * 3 / 2);
        for (int i = 0; i < src.capacity(); i++) src.put(i, (byte) (i * 31 + i / w));
        ByteBuffer y = ByteBuffer.allocateDirect(stride * h);
        ByteBuffer uv = ByteBuffer.allocateDirect(stride * h / 2);
        uv.position(1);
        ByteBuffer[] planes = {y, uv, uv.slice()};
        int[] rows = {stride, stride, stride};
        int[] pixels = {1, 2, 2};
        assertTrue(HabNative.copyI420ToPlanes(src, w, h, planes, rows, pixels));
        int uBase = w * h, vBase = uBase + w * h / 4;
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) assertEquals(src.get(r * w + c), y.get(r * stride + c));
            assertEquals("dolguya yazildi", 0, y.get(r * stride + w));
        }
        for (int r = 0; r < h / 2; r++) {
            for (int c = 0; c < w / 2; c++) {
                assertEquals(src.get(uBase + r * w / 2 + c), uv.get(r * stride + 2 * c));
                assertEquals(src.get(vBase + r * w / 2 + c), uv.get(r * stride + 2 * c + 1));
            }
        }
        // Kucuk hedef: tasmak yerine reddedilir.
        assertFalse(HabNative.copyI420ToPlanes(src, w, h,
                new ByteBuffer[]{ByteBuffer.allocateDirect(100), uv, uv}, rows, pixels));
    }

    @Test
    public void everyResolutionProducesPlayableFile() throws Exception {
        for (int[] wh : CameraRecorder.RESOLUTIONS) {
            for (int fps : CameraRecorder.FPS_OPTIONS) record(wh, fps);
        }
    }

    private void record(int[] wh, int fps) throws Exception {
        File dir = new File(InstrumentationRegistry.getInstrumentation().getTargetContext()
                .getExternalFilesDir(null), "cpuTest" + wh[0] + "_" + fps);
        AtomicReference<String> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        CameraRecorder.Listener listener = new CameraRecorder.Listener() {
            @Override public void onStarted(File file) {}
            @Override public void onStopped(File file, long elapsedMs) { done.countDown(); }
            @Override public void onError(String message) { error.set(message); done.countDown(); }
        };
        CameraRecorder recorder = new CameraRecorder();
        recorder.setOverlayProvider(() -> new String[]{"2026-12-12 12:00:00", "50 KM/SA"});
        recorder.setFps(fps);
        recorder.start(dir, listener, wh[0], wh[1], null, 0, false, true);
        Thread.sleep(3000);
        long stopAt = android.os.SystemClock.elapsedRealtime();
        recorder.stop(listener);
        assertTrue("kayit kapanmadi", done.await(15, TimeUnit.SECONDS));
        assertNull(error.get());
        assertTrue("kapanis EOS zaman asimini bekledi",
                android.os.SystemClock.elapsedRealtime() - stopAt < 2500);

        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(recorder.getOutFile().getAbsolutePath());
        MediaFormat f = ex.getTrackFormat(0);
        assertEquals(wh[0], f.getInteger(MediaFormat.KEY_WIDTH));
        assertEquals(wh[1], f.getInteger(MediaFormat.KEY_HEIGHT));
        ex.selectTrack(0);
        int samples = 0;
        long lastUs = 0;
        do {
            samples++;
            lastUs = Math.max(lastUs, ex.getSampleTime());
        } while (ex.advance());
        ex.release();
        assertTrue("kare sayisi az: " + samples, samples > 20);
        assertEquals("kare hizi", fps, (samples - 1) * 1_000_000.0 / lastUs, 1.0);
    }
}

package it.roomlego;

import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashSet;

import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

/** Exercise the app renderer on an offscreen surface. No access to app data or the display buffer. */
public final class SelectionProbe {
    private static final int SIZE = 128;
    private static final PlanElement A = new PlanElement.Item("left");
    private static final PlanElement B = new PlanElement.Item("right");

    private static Volume3D block(double x, double y, PlanElement target) {
        return new Volume3D(new Bounds(x, y, x + 1, y + 1), 0, 1, 0xD79932,
                null, Layer3D.FURNITURE, 0, target);
    }

    private static void draw(Renderer3D renderer, boolean left, boolean right, PlanElement... targets) {
        renderer.setSelection(new HashSet<>(Arrays.asList(targets)));
        renderer.onDrawFrame(null);
        ByteBuffer pixels = ByteBuffer.allocateDirect(SIZE * SIZE * 4);
        glReadPixels(0, 0, SIZE, SIZE, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        if (glGetError() != GL_NO_ERROR) throw new AssertionError("Offscreen read failed");
        // Both left blocks must change together. Sample their centres and an unrelated block.
        int[] rgb = {sample(pixels, 35, 35), sample(pixels, 35, 93), sample(pixels, 93, 93)};
        for (int i = 0; i < rgb.length; i++) {
            int expected = (i < 2 ? left : right) ? 0x6185FF : 0xD79932;
            for (int shift = 0; shift <= 16; shift += 8) {
                if (Math.abs(((rgb[i] >> shift) & 255) - ((expected >> shift) & 255)) > 4)
                    throw new AssertionError("Unexpected colour on block " + i + " " + Integer.toHexString(rgb[i]));
            }
        }
        System.out.printf("%d selected: %06x %06x %06x%n", targets.length, rgb[0], rgb[1], rgb[2]);
    }

    private static int sample(ByteBuffer pixels, int x, int y) {
        int offset = 4 * (y * SIZE + x);
        return (pixels.get(offset) & 255) << 16 | (pixels.get(offset + 1) & 255) << 8 |
                (pixels.get(offset + 2) & 255);
    }

    public static void main(String[] args) {
        EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (!eglInitialize(display, null, 0, null, 0)) throw new AssertionError("EGL initialize");
        EGLSurface surface = EGL_NO_SURFACE;
        EGLContext context = EGL_NO_CONTEXT;
        try {
            int[] attrs = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                    EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_DEPTH_SIZE, 16, EGL_NONE};
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            if (!eglChooseConfig(display, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0)
                throw new AssertionError("EGL config");
            context = eglCreateContext(display, configs[0], EGL_NO_CONTEXT,
                    new int[]{EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE}, 0);
            surface = eglCreatePbufferSurface(display, configs[0],
                    new int[]{EGL_WIDTH, SIZE, EGL_HEIGHT, SIZE, EGL_NONE}, 0);
            if (!eglMakeCurrent(display, surface, surface, context)) throw new AssertionError("EGL make current");
            System.out.println(glGetString(GL_RENDERER));
            Renderer3D renderer = new Renderer3D(() -> { throw new AssertionError("GL renderer error"); });
            renderer.setFrame(new PreparedScene(new Scene3D(Arrays.asList(
                    new Volume3D(new Bounds(0, 0, 4, 4), -.1, 0, 0xEEE8DE, null, Layer3D.FLOOR, 0, null),
                    block(.5, .5, A), block(.5, 2.5, A), block(2.5, .5, B)))));
            renderer.setView(new View3D(ViewMode3D.TOP, null, true, new Orbit3D(0, Math.PI / 2, 1)));
            renderer.onSurfaceCreated(null, null);
            renderer.onSurfaceChanged(null, SIZE, SIZE);
            draw(renderer, false, false);
            draw(renderer, true, false, A);
            draw(renderer, true, true, A, B);
            draw(renderer, false, false);
        } finally {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface);
            if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context);
            eglTerminate(display);
        }
    }
}

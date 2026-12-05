package com.alexanderstarchenko.newyearvibe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.PowerManager;
import android.service.wallpaper.WallpaperService;
import android.view.Display;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.WindowManager;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;
import javax.microedition.khronos.opengles.GL10;

public class NewYearWallpaperService extends WallpaperService {
    protected int getServiceDefaultScene() {
        return AppConfig.SCENE_FOREST;
    }

    protected String getServiceTag() {
        return "forest";
    }

    @Override
    public Engine onCreateEngine() {
        return new NewYearEngine();
    }

    private final class NewYearEngine extends Engine
            implements SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {

        private final SnowSim3D sim = new SnowSim3D();
        private final NewYearRenderer3D renderer = new NewYearRenderer3D();
        private final SoundEngineAndroid sound = new SoundEngineAndroid();
        private final ShakeDetector shakeDetector = new ShakeDetector();

        private final Object lock = new Object();
        private Thread renderThread;
        private volatile boolean running = false;
        private volatile boolean visible = false;
        private volatile boolean surfaceReady = false;
        private volatile boolean surfaceSizeDirty = false;
        private volatile boolean powerSaveMode = false;
        private volatile SurfaceHolder activeHolder;
        private volatile int surfaceW = 1;
        private volatile int surfaceH = 1;

        private volatile AppConfig cfg;
        private long lastResetNonce = 0L;
        private volatile float tiltX = 0.0f;
        private volatile float tiltY = 0.0f;
        private volatile float homeOffsetX = 0.5f;
        private volatile int displayRotation = Surface.ROTATION_0;

        private float prevTouchX = 0.0f;
        private float prevTouchY = 0.0f;
        private long prevTouchTimeMs = 0L;

        private SensorManager sensorManager;
        private Sensor tiltSensor;
        private Sensor shakeSensor;
        private PowerManager powerManager;
        private BroadcastReceiver powerReceiver;

        @SuppressWarnings("deprecation")
        private void updateDisplayRotation() {
            try {
                Display d = null;
                DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
                if (dm != null) {
                    d = dm.getDisplay(Display.DEFAULT_DISPLAY);
                }
                if (d == null) {
                    WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
                    if (wm != null) {
                        d = wm.getDefaultDisplay();
                    }
                }
                if (d != null) {
                    displayRotation = d.getRotation();
                }
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void onCreate(SurfaceHolder surfaceHolder) {
            super.onCreate(surfaceHolder);
            setTouchEventsEnabled(true);
            updateDisplayRotation();

            SharedPreferences prefs = ConfigStore.prefs(NewYearWallpaperService.this);
            prefs.registerOnSharedPreferenceChangeListener(this);
            cfg = ConfigStore.load(NewYearWallpaperService.this);
            if (!isPreview()) {
                String curTag = getServiceTag();
                String prevTag = ConfigStore.getLastAppliedService(NewYearWallpaperService.this);
                if (!curTag.equals(prevTag)) {
                    if ("tree".equals(curTag)) {
                        cfg.scene = AppConfig.SCENE_TREE;
                        ConfigStore.save(NewYearWallpaperService.this, cfg);
                    } else if ("tree".equals(prevTag)) {
                        cfg.scene = AppConfig.SCENE_FOREST;
                        ConfigStore.save(NewYearWallpaperService.this, cfg);
                    }
                    ConfigStore.setLastAppliedService(NewYearWallpaperService.this, curTag);
                }
            }
            lastResetNonce = prefs.getLong(ConfigStore.KEY_RESET_SNOW_NONCE, 0L);
            sim.resetSnow(cfg);

            sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager != null) {
                tiltSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (tiltSensor == null) {
                    tiltSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                }
                shakeSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
                if (shakeSensor == null) {
                    shakeSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                }
            }

            powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (powerManager != null) {
                powerSaveMode = powerManager.isPowerSaveMode();
            }

            powerReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (powerManager != null) {
                        powerSaveMode = powerManager.isPowerSaveMode();
                        updateSensorRegistration();
                    }
                }
            };
            IntentFilter filter = new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(powerReceiver, filter);
            }

            running = true;
            renderThread = new Thread(this::renderLoop, "NewYearVibeGL");
            renderThread.start();
        }

        @Override
        public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            updateDisplayRotation();
            synchronized (lock) {
                activeHolder = holder;
                surfaceReady = true;
                surfaceSizeDirty = true;
                lock.notifyAll();
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            updateDisplayRotation();
            synchronized (lock) {
                activeHolder = holder;
                surfaceW = Math.max(1, width);
                surfaceH = Math.max(1, height);
                surfaceReady = true;
                surfaceSizeDirty = true;
                lock.notifyAll();
            }
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            synchronized (lock) {
                surfaceReady = false;
                activeHolder = null;
                lock.notifyAll();
            }
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            this.visible = visible;
            if (visible) {
                updateDisplayRotation();
                SharedPreferences prefs = ConfigStore.prefs(NewYearWallpaperService.this);
                AppConfig loaded = ConfigStore.load(NewYearWallpaperService.this);
                cfg = loaded;
                long nonce = prefs.getLong(ConfigStore.KEY_RESET_SNOW_NONCE, 0L);
                synchronized (lock) {
                    if (nonce != lastResetNonce) {
                        lastResetNonce = nonce;
                        sim.resetSnow(loaded);
                    } else {
                        sim.notifyActivity();
                    }
                    lock.notifyAll();
                }
            } else {
                synchronized (lock) {
                    lock.notifyAll();
                }
            }
            updateSensorRegistration();
            AppConfig snap = cfg;
            if (snap != null) {
                sound.update(NewYearWallpaperService.this, snap.enableFireplaceSound, visible, snap.soundVolume);
                if (visible && snap.enableShakeBells && snap.soundVolume > 0) {
                    sound.preloadShakeBells(NewYearWallpaperService.this);
                }
            }
        }

        @Override
        public void onOffsetsChanged(float xOffset, float yOffset, float xOffsetStep, float yOffsetStep,
                                     int xPixelOffset, int yPixelOffset) {
            homeOffsetX = xOffset;
            synchronized (lock) {
                sim.notifyActivity();
            }
        }

        @Override
        public void onTouchEvent(MotionEvent event) {
            if (event == null || surfaceW <= 0 || surfaceH <= 0) return;
            AppConfig snap = cfg;
            if (snap == null) return;

            float normX = event.getX() / surfaceW;
            float normY = event.getY() / surfaceH;
            long now = System.currentTimeMillis();
            int action = event.getActionMasked();

            if (action == MotionEvent.ACTION_DOWN) {
                prevTouchX = normX;
                prevTouchY = normY;
                prevTouchTimeMs = now;

                synchronized (lock) {
                    sim.onTouch(normX, normY, 0.0f, 0.0f, false, snap);
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                float dtSec = Math.max(0.008f, (now - prevTouchTimeMs) / 1000.0f);
                float vx = (normX - prevTouchX) / dtSec;
                float vy = (normY - prevTouchY) / dtSec;
                prevTouchX = normX;
                prevTouchY = normY;
                prevTouchTimeMs = now;

                synchronized (lock) {
                    sim.onTouch(normX, normY, vx, vy, false, snap);
                }
            }
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
            if (ConfigStore.KEY_CONFIG_JSON.equals(key) || key == null) {
                AppConfig loaded = ConfigStore.load(NewYearWallpaperService.this);
                cfg = loaded;
                updateSensorRegistration();
                sound.update(NewYearWallpaperService.this, loaded.enableFireplaceSound, visible, loaded.soundVolume);
                if (visible && loaded.enableShakeBells && loaded.soundVolume > 0) {
                    sound.preloadShakeBells(NewYearWallpaperService.this);
                }
                synchronized (lock) {
                    sim.notifyActivity();
                    lock.notifyAll();
                }
            } else if (ConfigStore.KEY_RESET_SNOW_NONCE.equals(key)) {
                long nonce = prefs.getLong(ConfigStore.KEY_RESET_SNOW_NONCE, 0L);
                if (nonce != lastResetNonce) {
                    lastResetNonce = nonce;
                    synchronized (lock) {
                        sim.resetSnow(cfg);
                    }
                }
            }
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.sensor == null || event.values == null || event.values.length < 2) return;
            AppConfig snap = cfg;
            int type = event.sensor.getType();
            boolean powerSave = (snap != null) && powerSaveMode && snap.autoBatterySaver;

            if (type == Sensor.TYPE_GRAVITY || type == Sensor.TYPE_ACCELEROMETER) {
                if (snap == null || !snap.enable3dTilt || powerSave) {
                    tiltX = 0.0f;
                    tiltY = 0.0f;
                } else {
                    float ax = event.values[0];
                    float ay = event.values[1];
                    float rx;
                    float ry;
                    switch (displayRotation) {
                        case Surface.ROTATION_90:
                            rx = ay;
                            ry = ax;
                            break;
                        case Surface.ROTATION_180:
                            rx = ax;
                            ry = -ay;
                            break;
                        case Surface.ROTATION_270:
                            rx = -ay;
                            ry = -ax;
                            break;
                        case Surface.ROTATION_0:
                        default:
                            rx = -ax;
                            ry = ay;
                            break;
                    }
                    float gx = Math.max(-1.0f, Math.min(1.0f, rx / 7.5f));
                    float gy = Math.max(-1.0f, Math.min(1.0f, (ry - 4.5f) / 7.5f));
                    tiltX = tiltX * 0.78f + gx * 0.22f;
                    tiltY = tiltY * 0.78f + gy * 0.22f;
                }
            }

            if ((type == Sensor.TYPE_LINEAR_ACCELERATION || type == Sensor.TYPE_ACCELEROMETER)
                    && event.values.length >= 3
                    && visible && snap != null && snap.enableShakeBells && snap.soundVolume > 0 && !powerSave) {
                long nowMs = android.os.SystemClock.elapsedRealtime();
                float strength = (type == Sensor.TYPE_LINEAR_ACCELERATION)
                        ? shakeDetector.onLinearAccel(event.values[0], event.values[1], event.values[2], nowMs)
                        : shakeDetector.onRawAccelerometer(event.values[0], event.values[1], event.values[2], nowMs);
                if (strength > 0.0f) {
                    sound.playShakeBells(NewYearWallpaperService.this, snap.soundVolume, strength);
                }
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
        }

        @Override
        public void onDestroy() {
            running = false;
            visible = false;
            synchronized (lock) {
                lock.notifyAll();
            }
            if (renderThread != null) {
                try {
                    renderThread.join(1500L);
                } catch (InterruptedException ignored) {
                }
                renderThread = null;
            }
            if (sensorManager != null) {
                sensorManager.unregisterListener(this);
            }
            if (powerReceiver != null) {
                try {
                    unregisterReceiver(powerReceiver);
                } catch (Throwable ignored) {
                }
                powerReceiver = null;
            }
            ConfigStore.prefs(NewYearWallpaperService.this)
                    .unregisterOnSharedPreferenceChangeListener(this);
            sound.shutdown();
            super.onDestroy();
        }

        private void updateSensorRegistration() {
            AppConfig snap = cfg;
            boolean powerSave = (snap != null) && powerSaveMode && snap.autoBatterySaver;
            boolean needTilt = visible && snap != null && snap.enable3dTilt && !powerSave;
            boolean needShake = visible && snap != null && snap.enableShakeBells
                    && snap.soundVolume > 0 && !powerSave;
            if (sensorManager != null) {
                sensorManager.unregisterListener(this);
                if (needTilt && needShake && tiltSensor != null && tiltSensor == shakeSensor) {
                    sensorManager.registerListener(this, tiltSensor, SensorManager.SENSOR_DELAY_GAME);
                } else {
                    if (needTilt && tiltSensor != null) {
                        sensorManager.registerListener(this, tiltSensor, SensorManager.SENSOR_DELAY_UI);
                    }
                    if (needShake && shakeSensor != null) {
                        sensorManager.registerListener(this, shakeSensor, SensorManager.SENSOR_DELAY_GAME);
                    }
                }
            }
            if (!needTilt) {
                tiltX = 0.0f;
                tiltY = 0.0f;
            }
            if (!needShake) {
                shakeDetector.reset();
            }
        }

        private void renderLoop() {
            EGL10 egl = (EGL10) EGLContext.getEGL();
            EGLDisplay display = EGL10.EGL_NO_DISPLAY;
            EGLConfig eglConfig = null;
            EGLContext context = EGL10.EGL_NO_CONTEXT;
            EGLSurface eglSurface = EGL10.EGL_NO_SURFACE;
            SurfaceHolder boundHolder = null;
            boolean contextInitialized = false;

            long prevNs = System.nanoTime();
            float density = getResources().getDisplayMetrics().density;

            try {
                while (running) {
                    SurfaceHolder targetHolder;
                    int curW;
                    int curH;
                    boolean sizeDirty;

                    synchronized (lock) {
                        while (running && (!visible || !surfaceReady || activeHolder == null)) {
                            // Destroy EGL surface if surface was lost while paused
                            if ((!surfaceReady || activeHolder == null) && eglSurface != EGL10.EGL_NO_SURFACE
                                    && display != EGL10.EGL_NO_DISPLAY) {
                                egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                                egl.eglDestroySurface(display, eglSurface);
                                eglSurface = EGL10.EGL_NO_SURFACE;
                                boundHolder = null;
                            }
                            lock.wait();
                            prevNs = System.nanoTime();
                        }
                        if (!running) break;
                        targetHolder = activeHolder;
                        curW = surfaceW;
                        curH = surfaceH;
                        sizeDirty = surfaceSizeDirty;
                        surfaceSizeDirty = false;
                    }

                    // Initialize EGL display/config on first active frame
                    if (display == EGL10.EGL_NO_DISPLAY) {
                        display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
                        int[] version = new int[2];
                        if (display == EGL10.EGL_NO_DISPLAY || !egl.eglInitialize(display, version)) {
                            display = EGL10.EGL_NO_DISPLAY;
                            Thread.sleep(100L);
                            continue;
                        }
                        int[] configSpec = {
                                EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                                EGL10.EGL_RED_SIZE, 8,
                                EGL10.EGL_GREEN_SIZE, 8,
                                EGL10.EGL_BLUE_SIZE, 8,
                                EGL10.EGL_ALPHA_SIZE, 8,
                                EGL10.EGL_NONE
                        };
                        EGLConfig[] configs = new EGLConfig[1];
                        int[] numConfig = new int[1];
                        if (!egl.eglChooseConfig(display, configSpec, configs, 1, numConfig) || numConfig[0] <= 0) {
                            Thread.sleep(200L);
                            continue;
                        }
                        eglConfig = configs[0];
                    }

                    if (context == EGL10.EGL_NO_CONTEXT) {
                        int[] ctxAttribs = {0x3098, 2, EGL10.EGL_NONE}; // EGL_CONTEXT_CLIENT_VERSION = 2
                        context = egl.eglCreateContext(display, eglConfig, EGL10.EGL_NO_CONTEXT, ctxAttribs);
                        if (context == null || context == EGL10.EGL_NO_CONTEXT) {
                            context = EGL10.EGL_NO_CONTEXT;
                            Thread.sleep(200L);
                            continue;
                        }
                        contextInitialized = false;
                    }

                    if (boundHolder != targetHolder || eglSurface == EGL10.EGL_NO_SURFACE) {
                        if (eglSurface != EGL10.EGL_NO_SURFACE) {
                            egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                            egl.eglDestroySurface(display, eglSurface);
                        }
                        eglSurface = egl.eglCreateWindowSurface(display, eglConfig, targetHolder, null);
                        if (eglSurface == null || eglSurface == EGL10.EGL_NO_SURFACE) {
                            eglSurface = EGL10.EGL_NO_SURFACE;
                            Thread.sleep(50L);
                            continue;
                        }
                        boundHolder = targetHolder;
                        egl.eglMakeCurrent(display, eglSurface, eglSurface, context);
                        if (!contextInitialized) {
                            renderer.onSurfaceCreated();
                            contextInitialized = true;
                        }
                        sizeDirty = true;
                    } else {
                        egl.eglMakeCurrent(display, eglSurface, eglSurface, context);
                    }

                    if (sizeDirty) {
                        renderer.onSurfaceChanged(curW, curH, density);
                    }

                    long frameStartNs = System.nanoTime();
                    float dt = (frameStartNs - prevNs) / 1_000_000_000.0f;
                    prevNs = frameStartNs;
                    if (dt < 0.001f) dt = 0.016f;
                    if (dt > 0.08f) dt = 0.08f;

                    AppConfig snap = cfg;
                    boolean lowPower = powerSaveMode && snap.autoBatterySaver;
                    int activeScene = isPreview() ? getServiceDefaultScene() : snap.scene;

                    synchronized (lock) {
                        sim.step(dt, snap, lowPower, tiltX, tiltY, homeOffsetX);
                        renderer.render(sim, snap, activeScene);
                    }

                    if (!egl.eglSwapBuffers(display, eglSurface)) {
                        int err = egl.eglGetError();
                        if (err == 0x300E) { // EGL_CONTEXT_LOST
                            egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                            egl.eglDestroySurface(display, eglSurface);
                            egl.eglDestroyContext(display, context);
                            eglSurface = EGL10.EGL_NO_SURFACE;
                            context = EGL10.EGL_NO_CONTEXT;
                            boundHolder = null;
                            contextInitialized = false;
                            continue;
                        } else if (err == 0x300D || err == 0x300B) { // EGL_BAD_SURFACE / EGL_BAD_NATIVE_WINDOW
                            egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                            egl.eglDestroySurface(display, eglSurface);
                            eglSurface = EGL10.EGL_NO_SURFACE;
                            boundHolder = null;
                            continue;
                        }
                    }

                    int fps = lowPower ? Math.min(24, snap.targetFps) : snap.targetFps;
                    long targetFrameMs = Math.max(15L, 1000L / Math.max(15, fps));
                    long elapsedMs = (System.nanoTime() - frameStartNs) / 1_000_000L;
                    long sleepMs = targetFrameMs - elapsedMs;
                    if (sleepMs > 1L) {
                        Thread.sleep(sleepMs);
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                if (display != EGL10.EGL_NO_DISPLAY) {
                    egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                    if (eglSurface != EGL10.EGL_NO_SURFACE) egl.eglDestroySurface(display, eglSurface);
                    if (context != EGL10.EGL_NO_CONTEXT) egl.eglDestroyContext(display, context);
                    egl.eglTerminate(display);
                }
            }
        }
    }
}

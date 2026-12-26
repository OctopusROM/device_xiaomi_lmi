/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lmi;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.FileObserver;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Slog;
import android.view.Display;
import android.view.DisplayAddress;
import android.view.SurfaceControlHdrLayerInfoListener;

import com.android.server.SystemService;
import com.android.server.display.DisplayControl;

import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Drives the J11 panel's global HBM request, not the framework's SDR brightness. */
public final class LmiHdrService extends SystemService implements DisplayManager.DisplayListener {
    private static final String TAG = "LmiHdrService";
    private static final String CONTROL =
            "/sys/devices/platform/soc/soc:qcom,dsi-display-primary/hdr_hbm";
    private static final Path BACKLIGHT = Path.of("/sys/class/backlight/panel0-backlight");
    private static final int MAX_BACKLIGHT = 2047;
    private static final int RETRY_MS = 100;
    private static final int MAX_RETRIES = 3;

    private Handler mHandler;
    // All state below is confined to the worker, including sysfs I/O.
    private DisplayManager mDisplays;
    private PowerManager mPower;
    private FileObserver mBacklightObserver;
    private HdrListener mListener;
    private long mHdrArea;
    private boolean mAllowed;
    private boolean mReady;
    private Boolean mRequested;
    private int mRetries;
    private final Runnable mRetry = this::refresh;

    public LmiHdrService(Context context) {
        super(context);
    }

    @Override
    public void onStart() {
        // No Binder API. Wait for the display and settings services to finish booting.
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase != PHASE_BOOT_COMPLETED) return;
        HandlerThread thread = new HandlerThread(TAG);
        thread.start();
        mHandler = new Handler(thread.getLooper());
        mHandler.post(this::startListening);
    }

    private void startListening() {
        try {
            if (!Files.isWritable(Path.of(CONTROL))
                    || readLevel("max_brightness") != MAX_BACKLIGHT) {
                Slog.w(TAG, "No compatible J11 HDR control; keeping normal brightness");
                mHandler.getLooper().quitSafely();
                return;
            }
            // Clear a request left by a previous system_server before registering callbacks.
            writeRequest(false);
            Context context = getContext();
            mDisplays = context.getSystemService(DisplayManager.class);
            mPower = context.getSystemService(PowerManager.class);
            mDisplays.registerDisplayListener(this, mHandler,
                    DisplayManager.EVENT_TYPE_DISPLAY_ADDED
                            | DisplayManager.EVENT_TYPE_DISPLAY_REMOVED
                            | DisplayManager.EVENT_TYPE_DISPLAY_STATE
                            | DisplayManager.EVENT_TYPE_DISPLAY_CHANGED);
            mPower.addThermalStatusListener(mHandler::post, status -> refresh());
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    refresh();
                }
            }, new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    null, mHandler, Context.RECEIVER_NOT_EXPORTED);

            ContentObserver settings = new ContentObserver(mHandler) {
                @Override
                public void onChange(boolean selfChange) {
                    updateSettings();
                }
            };
            for (String key : new String[] {"hdr_display", "hdr_brightness_enabled",
                    "hdr_brightness_boost_level", "hdr_max_brightness_percent"}) {
                context.getContentResolver().registerContentObserver(
                        Settings.Secure.getUriFor(key), false, settings, UserHandle.USER_ALL);
            }
            // The panel cooling cap and brightness ramps can change the real backlight
            // without a corresponding change to the framework's brightness target.
            mBacklightObserver = new FileObserver(BACKLIGHT.resolve("brightness").toFile(),
                    FileObserver.MODIFY) {
                @Override
                public void onEvent(int event, String path) {
                    mHandler.post(() -> {
                        if (mHdrArea > 0) refresh();
                    });
                }
            };
            mBacklightObserver.startWatching();
            mReady = true;
            updateSettings();
        } catch (IOException | RuntimeException | LinkageError e) {
            Slog.e(TAG, "Unable to start HDR control", e);
        }
    }

    @Override
    public void onUserSwitching(TargetUser from, TargetUser to) {
        if (mHandler != null) mHandler.post(this::updateSettings);
    }

    private void updateSettings() {
        if (!mReady) return;
        try {
            ContentResolver resolver = getContext().getContentResolver();
            int user = UserHandle.USER_CURRENT;
            mAllowed = Settings.Secure.getIntForUser(resolver, "hdr_display", 1, user) != 0
                    && Settings.Secure.getIntForUser(
                            resolver, "hdr_brightness_enabled", 1, user) != 0
                    && Settings.Secure.getFloatForUser(
                            resolver, "hdr_brightness_boost_level", 1, user) > 0
                    && Settings.Secure.getIntForUser(
                            resolver, "hdr_max_brightness_percent", 100, user) >= 100;
        } catch (RuntimeException e) {
            mAllowed = false;
            Slog.w(TAG, "Failed to read HDR settings", e);
        }
        refresh();
    }

    private final class HdrListener extends SurfaceControlHdrLayerInfoListener {
        final long displayId;

        HdrListener(long id) {
            displayId = id;
        }

        @Override
        public void onHdrInfoChanged(IBinder token, int layers, int width, int height,
                int flags, float ratio) {
            mHandler.post(() -> {
                if (mListener != this) return;
                mHdrArea = layers > 0 && width > 0 && height > 0 ? (long) width * height : 0;
                refresh();
            });
        }
    }

    private void updateListener(Display display) {
        DisplayAddress address = display != null && display.getType() == Display.TYPE_INTERNAL
                && display.getState() == Display.STATE_ON
                ? display.getAddress() : null;
        if (address instanceof DisplayAddress.Physical physical
                && mListener != null && mListener.displayId == physical.getPhysicalDisplayId()) {
            return;
        }
        mHdrArea = 0;
        if (mListener != null) {
            HdrListener old = mListener;
            mListener = null;
            old.unregisterAll();
        }
        if (address instanceof DisplayAddress.Physical physical) {
            long id = physical.getPhysicalDisplayId();
            IBinder token = DisplayControl.getPhysicalDisplayToken(id);
            if (token == null) return;
            HdrListener listener = new HdrListener(id);
            listener.register(token);
            mListener = listener;
        }
    }

    private void refresh() {
        if (!mReady) return;
        mHandler.removeCallbacks(mRetry);
        boolean target = false;
        try {
            Display display = mDisplays.getDisplay(Display.DEFAULT_DISPLAY);
            updateListener(display);
            if (mHdrArea > 0 && display != null && mAllowed) {
                Display.Mode mode = display.getMode();
                // Match minimumHdrPercentOfScreen in display_port_129.xml (20%).
                long screenArea = (long) mode.getPhysicalWidth() * mode.getPhysicalHeight();
                target = mHdrArea * 5 >= screenArea && !mPower.isPowerSaveMode()
                        && mPower.getCurrentThermalStatus() < PowerManager.THERMAL_STATUS_SEVERE
                        && readLevel("brightness") == MAX_BACKLIGHT;
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            Slog.w(TAG, "HDR state unavailable; releasing high brightness", e);
        }
        try {
            if (mRequested == null || mRequested != target) writeRequest(target);
            mRetries = 0;
        } catch (IOException | RuntimeException e) {
            // A concurrent panel transition can reject the write. Never cache a failed
            // request or retry an obsolete target; re-evaluate all gates first.
            mRequested = null;
            if (mRetries < MAX_RETRIES) {
                mRetries++;
                mHandler.postDelayed(mRetry, RETRY_MS);
            } else {
                Slog.w(TAG, "Cannot set HDR high brightness to " + target, e);
            }
        }
    }

    private static int readLevel(String name) throws IOException {
        return Integer.parseInt(Files.readString(BACKLIGHT.resolve(name)).trim());
    }

    private void writeRequest(boolean enabled) throws IOException {
        byte[] value = {(byte) (enabled ? '1' : '0'), '\n'};
        try {
            FileDescriptor fd = Os.open(CONTROL, OsConstants.O_WRONLY | OsConstants.O_CLOEXEC, 0);
            try {
                if (Os.write(fd, value, 0, value.length) != value.length) {
                    throw new IOException("Short HDR control write");
                }
            } finally {
                Os.close(fd);
            }
            mRequested = enabled;
        } catch (ErrnoException e) {
            throw e.rethrowAsIOException();
        }
    }

    @Override
    public void onDisplayChanged(int id) {
        if (id == Display.DEFAULT_DISPLAY) refresh();
    }

    @Override
    public void onDisplayAdded(int id) {
        onDisplayChanged(id);
    }

    @Override
    public void onDisplayRemoved(int id) {
        onDisplayChanged(id);
    }
}

// SPDX-License-Identifier: Apache-2.0

package na;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.android.camera.effect.renders.m;
import com.android.camera.log.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Composite the camera's own layers when lmi delivers a JPEG, not a YUV buffer. */
final class StillWatermark {
    private final Canvas canvas;
    private final int width;
    private final int height;
    private final int rotation;

    private StillWatermark(Bitmap photo, int angle) {
        // Keep the encoded pixels in their original EXIF orientation. The
        // donor's layout classes always take a landscape size, even when
        // the HAL physically rotated the JPEG to portrait.
        int w = photo.getWidth();
        int h = photo.getHeight();
        boolean swap = angle == 90 || angle == 270;
        int displayWidth = swap ? h : w;
        int displayHeight = swap ? w : h;
        width = Math.max(w, h);
        height = Math.min(w, h);
        rotation = displayWidth < displayHeight ? 90 : 0;
        canvas = new Canvas(photo);
        canvas.translate(w / 2f, h / 2f);
        canvas.rotate(-angle);
        canvas.translate(-displayWidth / 2f, -displayHeight / 2f);
    }

    static void apply(ph.q task, byte[] jpeg) {
        ph.r params = task.q;
        if (params.K == null || params.d) {
            return;
        }
        boolean device = params.b || params.b();
        boolean time = params.A != null && !params.A.isEmpty();
        if (!params.c && !device && !time) {
            return;
        }
        Bitmap photo = null;
        try {
            le.b exif = task.d(jpeg);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inMutable = true;
            photo = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (photo == null || exif == null) {
                return;
            }
            StillWatermark compositor = new StillWatermark(photo, exif.r());
            boolean drawn = params.c
                    ? compositor.punchIn(params)
                    : compositor.regular(params, device, time);
            if (!drawn) {
                return;
            }

            int quality = params.L > 0 && params.L <= 100 ? params.L : 97;
            ByteArrayOutputStream pixels = new ByteArrayOutputStream(jpeg.length);
            if (!photo.compress(Bitmap.CompressFormat.JPEG, quality, pixels)) {
                return;
            }
            ByteArrayOutputStream result = new ByteArrayOutputStream(pixels.size() + 65536);
            exif.N(new ByteArrayInputStream(pixels.toByteArray()), result);
            task.k(result.toByteArray());
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError error) {
            Log.e("StillWatermark", "Keeping original JPEG", error);
        } finally {
            if (photo != null) {
                photo.recycle();
            }
        }
    }

    private boolean regular(ph.r params, boolean device, boolean time) {
        // The same renderers used by the donor's YUV processor. Positions,
        // text and switches are the snapshot taken at shutter time.
        ql.b settings = params.K;
        boolean drawn = false;
        if (device) {
            cd.b camera = cd.b.D();
            oa.c model = new oa.c(camera.z(), camera.A(), cd.b.Y1(), cd.b.Z1());
            oa.a mark = new oa.a(width, height, rotation, settings.d, settings.b, settings.c,
                    settings.h != null ? settings.h : ql.e.e, model, false);
            drawn = drawTexture(mark.d(), mark.g, mark.h, mark.k, mark.l);
        }
        if (time) {
            oa.b mark = new oa.b(width, height, rotation,
                    settings.i != null ? settings.i : ql.e.g, params.A, settings.b, settings.c, false);
            drawn |= drawTexture(mark.d(), mark.g, mark.h, mark.k, mark.l);
        }
        return drawn;
    }

    private boolean drawTexture(byte[] png, int x, int y, int w, int h) {
        if (png == null) {
            return false;
        }
        Bitmap texture = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (texture == null) {
            return false;
        }
        try {
            return draw(texture, x, y, w, h);
        } finally {
            texture.recycle();
        }
    }

    private boolean punchIn(ph.r params) {
        g0.m item = params.Q;
        Bitmap layer = item != null ? item.m : null;
        Rect preview = params.e0;
        if (layer == null || layer.isRecycled() || preview == null || preview.isEmpty()) {
            return false;
        }
        int[] bounds = item.a(params.c0);
        if (bounds == null || bounds.length < 4 || bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) {
            return false;
        }
        float[] scale = {
            (float) width / Math.max(preview.width(), preview.height()),
            (float) height / Math.min(preview.width(), preview.height())
        };
        ql.b settings = params.K;
        m mark = new m(layer, width, height, rotation, settings.j != null ? settings.j : ql.e.e,
                scale, settings.b, settings.c, bounds, params.f, params.g);
        // The preview owns this bitmap. Never recycle it or request location again.
        return draw(layer, mark.r, mark.s, mark.m, mark.n);
    }

    private boolean draw(Bitmap layer, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return false;
        }
        // The texture is upright; only its center is in sensor coordinates.
        if (rotation == 90) {
            int oldX = x;
            x = height - y;
            y = oldX;
        }
        RectF dest = new RectF(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f);
        canvas.drawBitmap(layer, null, dest, new Paint(Paint.FILTER_BITMAP_FLAG));
        return true;
    }
}

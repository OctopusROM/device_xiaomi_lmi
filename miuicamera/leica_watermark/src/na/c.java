// SPDX-License-Identifier: Apache-2.0

package na;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.location.Location;
import android.util.Size;

import com.android.camera.data.data.n;
import com.android.camera.data.data.x;
import com.android.camera.log.Log;
import com.xiaomi.gl.texture.Jpeg;
import com.xiaomi.libyuv.YuvUtils;
import com.xiaomi.protocol.ICustomCaptureResult;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Replacement for MiuiCamera's CV/Leica watermark processor (na.c).
 *
 * On lmi's legacy Qualcomm HAL, MIVI2/MIVI3 HAL watermark vendor tags do not
 * exist and normal still capture delivers JPEG bytes rather than I420 YUV.
 * This implementation runs the app-side Leica watermark engine on both JPEG
 * and I420 inputs, preserving orientation, EXIF metadata, and output sizing.
 */
public final class c {
    private static final String TAG = "ParallelSaveRequest";

    public static void a(
            le.b exif,
            TotalCaptureResult captureResult,
            int width,
            int height,
            ji.a wmData) {
        boolean isLeica = ((uh.b) y0.a.a()).v(b1.l.class).c;
        int mode = y0.a.g().C();
        n8.e.a builder = new n8.e.a(exif);
        builder.b(0, width, height);
        builder.c = wmData.j;
        builder.j = wmData.k;
        builder.a(captureResult);
        builder.o = Boolean.FALSE;
        builder.p = Boolean.TRUE;
        builder.d = -1L;
        builder.e = Long.valueOf(wmData.h);
        builder.r = Integer.valueOf(wmData.i);
        builder.q = wmData.f;
        builder.s = true;
        builder.t = isLeica;
        builder.u = mode;
        builder.c();
    }

    public static g.d b(ji.a wmData) {
        boolean hasLocation = wmData.l && wmData.k != null;
        wb.b meta = wg.f.d(wmData.q, wmData.r, hasLocation, wmData.m, false);
        if (meta == null) {
            return null;
        }
        sb.a writer = new sb.a();
        writer.a(meta);
        try {
            return writer.b(null);
        } catch (g.c | IOException e) {
            Log.e("XmpMetaUtil", "getXmpMeta Error", e);
            Log.e("XmpMetaUtil", "getXmpMeta Error, return null", new Object[0]);
            return null;
        }
    }

    public static ji.b c(TotalCaptureResult captureResult) {
        ji.b info = new ji.b();
        if (captureResult == null) {
            return info;
        }
        Long exposure = captureResult.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Float aperture = captureResult.get(CaptureResult.LENS_APERTURE);
        Integer orientation = captureResult.get(CaptureResult.JPEG_ORIENTATION);

        long exposureTime = exposure != null ? exposure.longValue() : 0L;
        float fNumber = aperture != null ? aperture.floatValue() : 0f;
        int jpegOrientation = orientation != null ? orientation.intValue() : 0;

        Integer sensitivity = captureResult.get(CaptureResult.SENSOR_SENSITIVITY);
        Integer boost = captureResult.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
        int iso = sensitivity != null ? sensitivity.intValue() : 0;
        if (sensitivity != null && boost != null && boost.intValue() > 100) {
            iso = (sensitivity.intValue() * boost.intValue()) / 100;
        }
        iso = e.c.b(iso);

        Float focal35 = (Float) mb.x.e(captureResult, mb.v.a);
        float focal35Val = focal35 != null ? focal35.floatValue() : 0f;

        info.a = exposureTime;
        info.b = iso;
        info.c = (short) Math.round(focal35Val);
        info.d = fNumber;
        info.e = jpegOrientation;
        return info;
    }

    public static void d(ph.q taskData) {
        if (taskData == null || taskData.q == null) {
            return;
        }
        byte[] rawData = taskData.i;
        if (rawData == null || rawData.length < 2) {
            return;
        }

        boolean isJpeg = (rawData[0] == (byte) 0xFF) && (rawData[1] == (byte) 0xD8);
        if (!taskData.q.a) {
            if (isJpeg && taskData.c == 0) {
                StillWatermark.apply(taskData, rawData);
            }
            return;
        }
        try {
            process(taskData, rawData, isJpeg);
        } catch (RuntimeException | LinkageError | OutOfMemoryError t) {
            Log.e(TAG, "processCvWatermark failed, keeping original image", t);
        }
    }

    private static void process(ph.q taskData, byte[] rawData, boolean isJpeg) {
        ph.c.b().f(500, 6);

        ph.r params = taskData.q;
        int quality = params.L;
        if (quality <= 0 || quality > 100) {
            quality = 97;
        }

        TotalCaptureResult captureResult = taskData.h;
        if (captureResult == null && taskData.g != null) {
            captureResult = ICustomCaptureResult.toTotalCaptureResult(taskData.g, 0);
        }
        ji.b meta = c(captureResult);
        Location location = params.z;
        byte[] iccData = cd.b.J1(taskData.s) ? dp.w.g() : null;

        le.b origExif = null;
        byte[] yuvData;
        int srcW;
        int srcH;
        boolean ownsYuvBuffer = false;

        if (isJpeg) {
            origExif = le.a.c(rawData);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(rawData, 0, rawData.length, bounds);
            srcW = bounds.outWidth;
            srcH = bounds.outHeight;
            if (srcW <= 0 || srcH <= 0) {
                return;
            }
            int[] decodedDims = new int[] { srcW, srcH };
            yuvData = decodeJpegToI420(rawData, decodedDims);
            if (yuvData == null) {
                return;
            }
            srcW = decodedDims[0];
            srcH = decodedDims[1];
            ownsYuvBuffer = true;

            // Use the JPEG EXIF orientation to rotate decoded pixels upright
            // regardless of whether the HAL physically rotated the JPEG.
            meta.e = origExif != null ? origExif.r() : 0;
            fillMissingMetaFromExif(meta, origExif);
        } else {
            if (params.i == null) {
                return;
            }
            srcW = params.i.getWidth();
            srcH = params.i.getHeight();
            // HEIF and other compressed inputs are not I420. Never pass a
            // short buffer to the native crop/rotate routines.
            if (srcW <= 0 || srcH <= 0 || ((srcW | srcH) & 1) != 0
                    || rawData.length != (long) srcW * srcH * 3 / 2) {
                return;
            }
            yuvData = rawData;
        }

        String dumpPath = taskData.V;
        mi.a.a(dumpPath, "origin", yuvData, srcW, srcH);

        if (params.D != null && params.D.getWidth() == params.D.getHeight() && srcW != srcH) {
            long cropStart = System.currentTimeMillis();
            int side = Math.min(srcW, srcH) & ~1;
            if (side > 0) {
                byte[] cropped = ki.c.a.a.b(side * side * 3 / 2);
                int offsetX = srcW > side ? ((srcW - side) / 2) & ~1 : 0;
                int offsetY = srcH > side ? ((srcH - side) / 2) & ~1 : 0;
                YuvUtils.I420Crop(yuvData, srcW, srcH, cropped, side, side, offsetX, offsetY);
                if (ownsYuvBuffer) {
                    ki.c.a.a.c(yuvData);
                }
                yuvData = cropped;
                ownsYuvBuffer = true;
                srcW = side;
                srcH = side;
                mi.a.a(dumpPath, "square", yuvData, srcW, srcH);
                Log.d(
                        TAG,
                        "processCvWatermark: crop square cost="
                                + (System.currentTimeMillis() - cropStart)
                                + "ms",
                        new Object[0]);
            }
        }

        long exposureTime = params.C == 0L ? meta.a : params.C;
        ji.d inputImage = new ji.d(yuvData, srcW, srcH);
        ji.a wmData = new ji.a(inputImage, meta.e);
        wmData.f = meta.c;
        wmData.g = meta.d;
        wmData.h = exposureTime;
        wmData.i = meta.b;
        wmData.k = location;
        wmData.j = taskData.I;
        wmData.l = params.X;
        wmData.m = params.Y;
        wmData.n = cd.b.D().y();
        wmData.p = dumpPath;
        wmData.o = iccData != null;
        wmData.e = x.x();
        wmData.s = x.o0();

        // WaterMakerLeica.g() consumes and releases inputImage.a via ki.c.a.a.c().
        ji.d result = na.b.b().b.g(wmData);
        if (result == null || result.a == null || result.b <= 0 || result.c <= 0) {
            return;
        }
        byte[] outJpeg;
        long encStart = System.currentTimeMillis();
        try {
            outJpeg = Jpeg.i420CompressToJpeg(result.a, result.b, result.c, quality);
        } finally {
            ki.c.a.a.c(result.a);
        }
        if (outJpeg == null || outJpeg.length == 0) {
            Log.e(TAG, "processCvWatermark: i420CompressToJpeg returned empty data", new Object[0]);
            return;
        }

        Log.d(
                TAG,
                "processCvWatermark: YUV compressToJpeg quality="
                        + quality
                        + ", has iccData="
                        + (iccData != null)
                        + ", cost="
                        + (System.currentTimeMillis() - encStart)
                        + "ms",
                new Object[0]);

        long exifStart = System.currentTimeMillis();
        // Build the new metadata separately. A failed render must not leave
        // the original JPEG paired with the new image's EXIF or crop rectangle.
        le.b newExif = le.a.c(outJpeg);
        if (newExif == null || taskData.o0 == null) {
            return;
        }
        if (captureResult == null && origExif != null) {
            copyBasicExifFallback(origExif, newExif);
        }
        a(newExif, captureResult, result.b, result.c, wmData);
        // The compositor already rotated the pixels. EXIF 1 means normal;
        // the donor's 0 is not a valid EXIF orientation.
        newExif.Q("Orientation", "1");
        if ((taskData.s != 171 || (taskData.c != 16 && taskData.c != 102)) && !n.J()) {
            Log.d(TAG, "write XMP", new Object[0]);
            g.d xmp = b(wmData);
            if (xmp != null) {
                newExif.V(xmp);
            }
        }
        Log.w(
                TAG,
                "processCvWatermark: write exif cost="
                        + (System.currentTimeMillis() - exifStart)
                        + "ms",
                new Object[0]);

        params.D = new Size(result.b, result.c);
        params.a0 = wmData.q;
        params.b0 = wmData.r;
        params.v = 0;
        taskData.F = true;
        taskData.o0.b = newExif;
        taskData.o0.a = iccData != null;
        taskData.k(outJpeg);
    }

    private static byte[] decodeJpegToI420(byte[] jpegBytes, int[] dimsOut) {
        int w = dimsOut[0];
        int h = dimsOut[1];
        if ((w & 1) == 0 && (h & 1) == 0) {
            byte[] nv21 = Jpeg.decodeJpegToYuv420sp(jpegBytes);
            int expected = w * h * 3 / 2;
            if (nv21 != null && nv21.length == expected) {
                byte[] i420 = ki.c.a.a.b(expected);
                YuvUtils.NV21ToI420(nv21, i420, w, h);
                return i420;
            }
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length, opts);
        if (bmp == null) {
            return null;
        }
        try {
            int bw = bmp.getWidth() & ~1;
            int bh = bmp.getHeight() & ~1;
            if (bw <= 0 || bh <= 0) {
                return null;
            }
            Bitmap aligned =
                    (bw == bmp.getWidth()
                                    && bh == bmp.getHeight()
                                    && bmp.getConfig() == Bitmap.Config.ARGB_8888)
                            ? bmp
                            : Bitmap.createBitmap(bmp, 0, 0, bw, bh);
            Bitmap rgbaBmp =
                    aligned.getConfig() == Bitmap.Config.ARGB_8888
                            ? aligned
                            : aligned.copy(Bitmap.Config.ARGB_8888, false);
            try {
                byte[] rgba = ki.c.a.a.b(rgbaBmp.getByteCount());
                try {
                    rgbaBmp.copyPixelsToBuffer(ByteBuffer.wrap(rgba));
                    byte[] i420 = ki.c.a.a.b(bw * bh * 3 / 2);
                    YuvUtils.RGBAToI420(rgba, i420, bw, bh);
                    dimsOut[0] = bw;
                    dimsOut[1] = bh;
                    return i420;
                } finally {
                    ki.c.a.a.c(rgba);
                }
            } finally {
                if (rgbaBmp != aligned && rgbaBmp != null) {
                    rgbaBmp.recycle();
                }
                if (aligned != bmp) {
                    aligned.recycle();
                }
            }
        } finally {
            bmp.recycle();
        }
    }

    private static void fillMissingMetaFromExif(ji.b meta, le.b origExif) {
        if (origExif == null) {
            return;
        }
        if (meta.c <= 0) {
            int fl35 = origExif.g("FocalLengthIn35mmFilm", 0);
            if (fl35 > 0) {
                meta.c = (short) fl35;
            }
        }
        if (meta.b <= 0) {
            int iso = origExif.g("ISOSpeedRatings", 0);
            if (iso <= 0) {
                iso = origExif.g("PhotographicSensitivity", 0);
            }
            if (iso > 0) {
                meta.b = e.c.b(iso);
            }
        }
        if (meta.d <= 0f) {
            double fn = parseExifNumber(origExif.e("FNumber"));
            if (fn > 0.0) {
                meta.d = (float) fn;
            }
        }
        if (meta.a <= 0L) {
            double sec = parseExifNumber(origExif.e("ExposureTime"));
            if (sec > 0.0) {
                meta.a = Math.round(sec * 1_000_000_000.0);
            }
        }
    }

    private static void copyBasicExifFallback(le.b src, le.b dst) {
        String[] tags = new String[] { "Make", "Model", "FNumber", "FocalLength" };
        for (String tag : tags) {
            String value = src.e(tag);
            if (value != null && !value.isEmpty()) {
                dst.Q(tag, value);
            }
        }
    }

    private static double parseExifNumber(String raw) {
        if (raw == null) {
            return 0.0;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return 0.0;
        }
        try {
            int slash = s.indexOf('/');
            if (slash > 0 && slash < s.length() - 1) {
                double num = Double.parseDouble(s.substring(0, slash).trim());
                double den = Double.parseDouble(s.substring(slash + 1).trim());
                return den > 0.0 ? num / den : 0.0;
            }
            return Double.parseDouble(s);
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }
}

package net.pintaleria.app;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.function.IntConsumer;

/** Convierte los cuadros grabados del proceso en un video MP4 dentro de la Galería. */
final class VideoExport {
    private static final int FPS = 30;
    private final File[] frames;
    private final int w, h;
    private byte[] yy, uu, vv;

    private VideoExport(File[] frames) throws IOException {
        this.frames = frames;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(frames[0].getPath(), o);
        if (o.outWidth <= 0) throw new IOException("Cuadro ilegible");
        w = Math.max(16, o.outWidth / 16 * 16);
        h = Math.max(16, o.outHeight / 16 * 16);
    }

    static Uri run(Context c, File[] frames, int seconds, String name, IntConsumer progress) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name + ".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Pintaleria");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri u = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (u == null) throw new IOException("Galería no disponible");
        try {
            try (ParcelFileDescriptor fd = c.getContentResolver().openFileDescriptor(u, "rw")) {
                if (fd == null) throw new IOException("Sin archivo");
                new VideoExport(frames).encode(fd, seconds, progress);
            }
            v.clear();
            v.put(MediaStore.Video.Media.IS_PENDING, 0);
            c.getContentResolver().update(u, v, null, null);
            return u;
        } catch (Exception e) {
            c.getContentResolver().delete(u, null, null);
            throw e;
        }
    }

    private void encode(ParcelFileDescriptor fd, int seconds, IntConsumer progress) throws Exception {
        int moving = Math.max(1, Math.min(seconds * FPS, frames.length * 6)), total = moving + FPS * 3 / 2;
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaMuxer mux = null;
        boolean started = false;
        try {
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            mux = new MediaMuxer(fd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int track = -1, sent = 0, loaded = -1, last = -1;
            boolean done = false;
            long quiet = System.nanoTime();
            while (!done) {
                if (sent <= total) {
                    int i = codec.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        if (sent == total) codec.queueInputBuffer(i, 0, 0, sent * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        else {
                            int src = Math.min(frames.length - 1, (int) ((long) sent * frames.length / moving));
                            if (src != loaded) { load(frames[src]); loaded = src; }
                            Image img = codec.getInputImage(i);
                            if (img == null) throw new IOException("Formato de video no disponible");
                            put(img.getPlanes()[0], yy, w, h);
                            put(img.getPlanes()[1], uu, w / 2, h / 2);
                            put(img.getPlanes()[2], vv, w / 2, h / 2);
                            codec.queueInputBuffer(i, 0, w * h * 3 / 2, sent * 1_000_000L / FPS, 0);
                            int pc = sent * 100 / total;
                            if (pc != last) { last = pc; progress.accept(pc); }
                        }
                        sent++;
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(codec.getOutputFormat());
                    mux.start();
                    started = true;
                } else if (o >= 0) {
                    ByteBuffer b = codec.getOutputBuffer(o);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && started) mux.writeSampleData(track, b, info);
                    codec.releaseOutputBuffer(o, false);
                    done = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    quiet = System.nanoTime();
                }
                if (System.nanoTime() - quiet > 20_000_000_000L) throw new IOException("El codificador no responde");
            }
            mux.stop();
            started = false;
        } finally {
            try { codec.stop(); } catch (IllegalStateException ignored) { /* ya detenido */ }
            codec.release();
            if (mux != null) {
                if (started) try { mux.stop(); } catch (IllegalStateException ignored) { /* incompleto: se borra afuera */ }
                mux.release();
            }
        }
    }

    private void load(File f) throws IOException {
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        if (b == null) return;     // cuadro dañado: se repite el anterior
        Bitmap s = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(s);
        c.drawColor(Color.WHITE);
        c.drawBitmap(b, null, new RectF(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] p = new int[w * h];
        s.getPixels(p, 0, w, 0, 0, w, h);
        if (yy == null) { yy = new byte[w * h]; uu = new byte[w * h / 4]; vv = new byte[w * h / 4]; }
        for (int y = 0, i = 0; y < h; y++) for (int x = 0; x < w; x++, i++) {
            int r = (p[i] >> 16) & 255, g = (p[i] >> 8) & 255, d = p[i] & 255;
            yy[i] = (byte) (((66 * r + 129 * g + 25 * d + 128) >> 8) + 16);
            if ((x & 1) == 0 && (y & 1) == 0) {
                int j = (y / 2) * (w / 2) + x / 2;
                uu[j] = (byte) (((-38 * r - 74 * g + 112 * d + 128) >> 8) + 128);
                vv[j] = (byte) (((112 * r - 94 * g - 18 * d + 128) >> 8) + 128);
            }
        }
    }

    private static void put(Image.Plane pl, byte[] src, int w, int h) {
        ByteBuffer b = pl.getBuffer();
        int rs = pl.getRowStride(), ps = pl.getPixelStride();
        for (int y = 0; y < h; y++) {
            if (ps == 1) { b.position(y * rs); b.put(src, y * w, w); }
            else for (int x = 0; x < w; x++) b.put(y * rs + x * ps, src[y * w + x]);
        }
    }
}

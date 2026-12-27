package com.vanvatcorporation.doubleclips.utils;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * The model behind Remove Background, downloaded the first time it is needed (it is ~44 MB, so it is not shipped in the app).
 *
 * <p>It is the "silueta" salient-object network (a U²-Net variant, Apache-2.0) as an ONNX file, run by ONNX Runtime (MIT):
 * both open source, nothing proprietary like Google's ML Kit (which F-Droid flags as non-free). The same file is used on Android and
 * Desktop (iOS uses Apple's own Vision).
 *
 * <p>Every address is tried in turn and the file is only kept when its SHA-256 matches, so a half download or a wrong file on a
 * server is never used. Put the file on your own server and list that address FIRST in {@link #URLS}; the GitHub one is the
 * fallback (and the origin of the file).
 */
public final class BackgroundModel {
    private BackgroundModel() {}

    public static final String FILE_NAME = "silueta.onnx";
    public static final String SHA256 = "75da6c8d2f8096ec743d071951be73b4a8bc7b3e51d9a6625d63644f90ffeedb";
    public static final long SIZE_BYTES = 44173029L;
    public static final String[] URLS = {
            "https://app.vanvatcorp.com/doubleclips/models/silueta.onnx",
            "https://github.com/danielgatis/rembg/releases/download/v0.0.0/silueta.onnx",
    };

    public interface Progress {
        /** 0 ... 1 of the download. */
        void update(double fraction);
    }

    public static File file(Context context) {
        File dir = new File(context.getFilesDir(), "models");
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, FILE_NAME);
    }

    /** True once a verified copy is on disk. */
    public static boolean isReady(Context context) {
        File f = file(context);
        return f.isFile() && f.length() == SIZE_BYTES;
    }

    /** The model file, downloading it first when it is not there yet. Blocks: call it off the main thread. */
    public static File ensure(Context context, Progress progress) throws IOException {
        File target = file(context);
        if (isReady(context)) return target;
        File part = new File(target.getPath() + ".part");
        IOException last = null;
        for (String address : URLS) {
            try {
                download(address, part, progress);
                String sum = sha256(part);
                if (!SHA256.equalsIgnoreCase(sum)) throw new IOException("The downloaded model is not the expected file (" + address + ")");
                if (target.exists() && !target.delete()) throw new IOException("Could not replace " + target);
                if (!part.renameTo(target)) throw new IOException("Could not save the model to " + target);
                return target;
            } catch (IOException e) {
                last = e;
                part.delete();
            }
        }
        throw new IOException(I18n.f("Could not download the background model: %s", last == null ? "-" : last.getMessage()), last);
    }

    private static void download(String address, File to, Progress progress) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(true);
        int code = connection.getResponseCode();
        if (code != 200) throw new IOException("HTTP " + code + " from " + address);
        long total = connection.getContentLengthLong() > 0 ? connection.getContentLengthLong() : SIZE_BYTES;
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            long done = 0;
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                done += read;
                if (progress != null) progress.update(Math.min(1.0, done / (double) total));
            }
        } finally {
            connection.disconnect();
        }
    }

    static String sha256(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}

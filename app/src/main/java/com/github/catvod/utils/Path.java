package com.github.catvod.utils;

import com.github.catvod.Runtime;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * d17：插件可用的文件路径。全部落在沙箱目录（spider_sandbox）里：插件看到的「根目录」不是外部存储，
 * 也不是叠幕自己的 files。
 */
public class Path {

    private static File mk(File f) {
        if (!f.exists()) f.mkdirs();
        return f;
    }

    public static boolean exists(String path) {
        return new File(path).exists();
    }

    public static boolean exists(File file) {
        return file != null && file.exists() && file.length() > 0;
    }

    public static File root() {
        return mk(new File(Runtime.context().getFilesDir(), "root"));
    }

    public static File cache() {
        return Runtime.context().getCacheDir();
    }

    public static File files() {
        return Runtime.context().getFilesDir();
    }

    public static String rootPath() {
        return root().getAbsolutePath();
    }

    public static File tv() {
        return mk(new File(root(), "TV"));
    }

    public static File so() {
        return mk(new File(files(), "so"));
    }

    public static File js() {
        return mk(new File(cache(), "js"));
    }

    public static File py() {
        return mk(new File(cache(), "py"));
    }

    public static File jar() {
        return mk(new File(cache(), "jar"));
    }

    public static File root(String name) {
        return new File(root(), name);
    }

    public static File root(String child, String name) {
        return new File(mk(new File(root(), child)), name);
    }

    public static File cache(String name) {
        return new File(cache(), name);
    }

    public static File files(String name) {
        return new File(files(), name);
    }

    public static File js(String name) {
        return new File(js(), name);
    }

    public static File py(String name) {
        return new File(py(), name);
    }

    public static File jar(String name) {
        return new File(jar(), name);
    }

    public static String read(File file) {
        try (InputStream is = new FileInputStream(file)) {
            return read(is);
        } catch (Exception e) {
            return "";
        }
    }

    public static String read(InputStream is) {
        try {
            return new String(readToByte(is), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static byte[] readToByte(File file) {
        try (InputStream is = new FileInputStream(file)) {
            return readToByte(is);
        } catch (Exception e) {
            return new byte[0];
        }
    }

    public static byte[] readToByte(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static File write(File file, InputStream is) {
        try {
            return write(file, readToByte(is));
        } catch (Exception e) {
            return file;
        }
    }

    public static File write(File file, byte[] data) {
        try {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(data);
            }
        } catch (Exception ignored) {
        }
        return file;
    }

    public static File create(File file) {
        try {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            if (!file.exists()) file.createNewFile();
        } catch (Exception ignored) {
        }
        return file;
    }

    public static void clear(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.isDirectory()) clear(f);
            f.delete();
        }
    }
}

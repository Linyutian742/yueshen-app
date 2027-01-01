package cn.yueshen.kernel.core;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 用 Android Keystore 的 AES-256-GCM 把文件加密进应用私有目录，桌面不生成独立应用。 */
public final class VaultManager {
    private static final String ALIAS = "ys_vault_v1";
    private static final int MAX = 20 * 1024 * 1024;
    private VaultManager() {}

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            KeyStore.Entry e = ks.getEntry(ALIAS, null);
            return ((KeyStore.SecretKeyEntry) e).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "vault");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static JSONArray meta(Context c) { return Store.arr(c, Store.KEY_VAULT); }

    private static void saveMeta(Context c, JSONArray a) { Store.arr(c, Store.KEY_VAULT, a); }

    public static JSONArray list(Context c) {
        JSONArray a = meta(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            try { o.put("encrypted", true); } catch (Exception ignored) {}
        }
        return a;
    }

    public static JSONObject importUri(Context c, String uriStr) {
        JSONObject out = new JSONObject();
        try {
            Uri uri = Uri.parse(uriStr);
            String name = "文件_" + System.currentTimeMillis();
            try (Cursor cur = c.getContentResolver().query(uri, null, null, null, null)) {
                if (cur != null && cur.moveToFirst()) {
                    int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) name = cur.getString(idx);
                }
            }
            byte[] data;
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                if (in == null) throw new Exception("无法读取文件");
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > MAX) throw new Exception("文件不能超过 20MB");
                }
                data = bos.toByteArray();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(data);
            String id = UUID.randomUUID().toString();
            try (FileOutputStream fos = new FileOutputStream(new File(dir(c), id + ".bin"))) {
                fos.write(iv.length);
                fos.write(iv);
                fos.write(ct);
            }
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("size", data.length);
            o.put("time", android.text.format.DateFormat.format("MM-dd HH:mm", System.currentTimeMillis()).toString());
            JSONArray a = meta(c);
            a.put(o);
            saveMeta(c, a);
            Store.log(c, "清理", "加密存入隐私保险箱：" + name);
            out.put("ok", true);
            out.put("name", name);
        } catch (Exception e) {
            try { out.put("ok", false); out.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    private static byte[] decrypt(Context c, String id) throws Exception {
        File f = new File(dir(c), id + ".bin");
        byte[] raw = java.nio.file.Files.readAllBytes(f.toPath());
        int ivLen = raw[0] & 0xff;
        byte[] iv = java.util.Arrays.copyOfRange(raw, 1, 1 + ivLen);
        byte[] ct = java.util.Arrays.copyOfRange(raw, 1 + ivLen, raw.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        return cipher.doFinal(ct);
    }

    public static JSONObject delete(Context c, String id) {
        JSONObject out = new JSONObject();
        try {
            new File(dir(c), id + ".bin").delete();
            JSONArray a = meta(c), next = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !id.equals(o.optString("id"))) next.put(o);
            }
            saveMeta(c, next);
            Store.log(c, "清理", "从隐私保险箱删除 1 个加密文件");
            out.put("ok", true);
        } catch (Exception e) {
            try { out.put("ok", false); out.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    /** 解密导出到本应用外部私有下载目录，系统无需存储权限。 */
    public static JSONObject export(Context c, String id) {
        JSONObject out = new JSONObject();
        try {
            String name = "vault_file";
            JSONArray a = meta(c);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && id.equals(o.optString("id"))) name = o.optString("name");
            }
            byte[] data = decrypt(c, id);
            File d = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (d == null) d = new File(c.getFilesDir(), "export");
            if (!d.exists()) d.mkdirs();
            File f = new File(d, name);
            try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(data); }
            Store.log(c, "清理", "解密导出：" + name);
            out.put("ok", true);
            out.put("path", f.getAbsolutePath());
        } catch (Exception e) {
            try { out.put("ok", false); out.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }
}

/*
 * Proprietary & Confidential Software — Copyright (c) @CortX_Team.
 * Unauthorized reverse engineering, decompilation, tampering, or redistribution is strictly prohibited.
 */
package com.cortex.cortexapp8824;

import android.app.Activity;
import android.content.Context;
import android.os.Debug;
import android.webkit.WebView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class IntegrityGuard {
    private static final int M = 201;
    private static final int[] K_PART = new int[]{221,76,64,23,196,126,18,20,79,15,174,27,25,239,255,112,245,235,33,223,14,177,235,54,132,9,144,116,24,131,47,182};

    private IntegrityGuard() {}

    public static void harden(Activity act) {
        try {
            WebView.setWebContentsDebuggingEnabled(false);
            if (true) {
                if (Debug.isDebuggerConnected() || Debug.waitingForDebugger() || detectHooks(act)) {
                    act.finishAffinity();
                    System.exit(0);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static boolean detectHooks(Activity act) {
        try {
            String[] badClasses = new String[]{"de.robv.android.xposed.XposedBridge", "com.saurik.substrate.MS$2"};
            for (String cls : badClasses) {
                try { Class.forName(cls); return true; } catch (ClassNotFoundException ignored) {}
            }
            String[] badPaths = new String[]{"/data/local/tmp/frida-server", "/data/local/tmp/re.frida.server"};
            for (String p : badPaths) {
                if (new File(p).exists()) return true;
            }
            // Detect Virtual/Parallel Space cloners via anomalous data directory path
            String dataDir = act.getFilesDir().getAbsolutePath();
            String pkg = act.getPackageName();
            if (dataDir.contains("virtual") || dataDir.contains("parallel") || dataDir.contains("dual") || !dataDir.contains(pkg)) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static String decryptBundledAsset(Context ctx, String assetName) throws Exception {
        byte[] aesKey = new byte[K_PART.length];
        for (int i = 0; i < K_PART.length; i++) {
            aesKey[i] = (byte) ((K_PART[i] ^ ((M + i * 31) & 0xFF)) & 0xFF);
        }
        InputStream is = ctx.getAssets().open(assetName);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        is.close();
        byte[] encAll = bos.toByteArray();
        int macOffset = encAll.length - 32;
        byte[] ivAndCipher = Arrays.copyOfRange(encAll, 0, macOffset);
        byte[] fileMac = Arrays.copyOfRange(encAll, macOffset, encAll.length);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(aesKey, "HmacSHA256"));
        if (!MessageDigest.isEqual(mac.doFinal(ivAndCipher), fileMac)) {
            throw new SecurityException("Tampered payload");
        }
        byte[] iv = Arrays.copyOfRange(ivAndCipher, 0, 16);
        byte[] cipherBytes = Arrays.copyOfRange(ivAndCipher, 16, ivAndCipher.length);
        byte[] plainBytes = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(iv));
            plainBytes = cipher.doFinal(cipherBytes);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(aesKey, (byte) 0);
            if (plainBytes != null) Arrays.fill(plainBytes, (byte) 0);
        }
    }
}

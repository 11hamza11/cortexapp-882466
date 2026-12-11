package com.cortex.cortexapp8824;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class CryptoVault {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String VERIFY_KEY_HASH = "02016fe1d8349408e9ecd8dd65e6378cc3599f937957b359b73cb10f287c9a0e";
    private static final String APP_SALT = "e898c795cc22f96461d43ffb2751c941";

    private CryptoVault() {}

    @SuppressLint("HardwareIds")
    public static String getDeviceCode(Context ctx) {
        try {
            String aid = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (aid == null || aid.isEmpty()) aid = "FALLBACK_ID";
            String raw = aid + "|" + Build.BRAND + "|" + Build.MODEL + "|" + Build.HARDWARE + "|" + Build.BOARD + "|" + APP_SALT;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            for (int r = 0; r < 3; r++) h = md.digest(h);
            StringBuilder sb = new StringBuilder(14);
            for (int i = 0; i < 12; i++) {
                if (i == 4 || i == 8) sb.append('-');
                sb.append(ALPHABET.charAt((h[i] & 0xFF) % 32));
            }
            return sb.toString();
        } catch (Exception e) {
            return "ERR0-0000-0000";
        }
    }

    private static byte[] deriveWrapKey(String deviceCode, String pkg, String expiry) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] h = md.digest(("CX-WRAP-V2|" + deviceCode + "|" + pkg + "|" + expiry + "|" + APP_SALT).getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 2000; i++) {
            byte[] suffix = ("|" + i + "|" + deviceCode).getBytes(StandardCharsets.UTF_8);
            byte[] comb = new byte[h.length + suffix.length];
            System.arraycopy(h, 0, comb, 0, h.length);
            System.arraycopy(suffix, 0, comb, h.length, suffix.length);
            h = md.digest(comb);
        }
        return h;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        return sb.toString();
    }

    private static byte[] hmacSha256(byte[] key, byte[] msg) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(msg);
    }

    private static String computeVerifyHash(byte[] kBytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update("CX-VERIFY-V2|".getBytes(StandardCharsets.UTF_8));
        md.update(kBytes);
        md.update(("|" + APP_SALT).getBytes(StandardCharsets.UTF_8));
        return toHex(md.digest());
    }

    public static String verifyAndDecryptHtml(Context ctx, String token) throws Exception {
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalArgumentException("الرجاء إدخال رمز التفعيل.");
        }
        String cleanToken = token.trim().replaceAll("\\s+", "");
        String[] parts = cleanToken.split("\\.");
        if (parts.length != 4 || !"CX2".equals(parts[0])) {
            throw new IllegalArgumentException("صيغة رمز التفعيل غير صحيحة (يجب أن يبدأ بـ CX2.).");
        }
        String expiry = parts[1];
        String wrappedB64 = parts[2];
        String macB64 = parts[3];

        // Zero-Battery Internal Clock & Anti-Rollback Check (Signed with HMAC-SHA256)
        long nowMs = System.currentTimeMillis();
        android.content.SharedPreferences clkPrefs = ctx.getSharedPreferences("cx_clock_guard", Context.MODE_PRIVATE);
        long lastMs = clkPrefs.getLong("t_last", 0L);
        String lastMac = clkPrefs.getString("t_sig", "");
        if (lastMs > 0L) {
            String expectedSig = toHex(hmacSha256(APP_SALT.getBytes(StandardCharsets.UTF_8), ("CLK|" + lastMs).getBytes(StandardCharsets.UTF_8)));
            if (!expectedSig.equals(lastMac) || nowMs < (lastMs - 3600000L)) {
                throw new SecurityException("تم رصد تلاعب بساعة الهاتف! أعد ضبط الوقت الصحيح للمتابعة.");
            }
        }
        if (nowMs > lastMs) {
            String newSig = toHex(hmacSha256(APP_SALT.getBytes(StandardCharsets.UTF_8), ("CLK|" + nowMs).getBytes(StandardCharsets.UTF_8)));
            clkPrefs.edit().putLong("t_last", nowMs).putString("t_sig", newSig).apply();
        }

        if (!"LIFETIME".equals(expiry)) {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd", Locale.US);
            String today = sdf.format(new Date(nowMs));
            if (today.compareTo(expiry) > 0) {
                throw new IllegalArgumentException("انتهت صلاحية اشتراكك — تواصل معنا للتجديد.");
            }
            try {
                Date expDate = sdf.parse(expiry);
                if (expDate != null) {
                    long remDays = Math.max(0L, (expDate.getTime() + 86399000L - nowMs) / 86400000L);
                    clkPrefs.edit().putLong("rem_days", remDays).putString("exp_str", expiry).apply();
                }
            } catch (Exception ignored) {}
        } else {
            clkPrefs.edit().putLong("rem_days", -1L).putString("exp_str", "LIFETIME").apply();
        }

        String deviceCode = getDeviceCode(ctx);
        String pkg = ctx.getPackageName();

        byte[] wrapped = Base64.decode(wrappedB64, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        if (wrapped.length != 32) {
            throw new SecurityException("رمز التفعيل تالف.");
        }
        byte[] wrapKey = deriveWrapKey(deviceCode, pkg, expiry);
        byte[] aesKey = new byte[32];
        for (int i = 0; i < 32; i++) {
            aesKey[i] = (byte) (wrapped[i] ^ wrapKey[i]);
        }

        // Verify unwrapped key matches one-way hash (proves exact device + exact app + exact expiry!)
        if (!VERIFY_KEY_HASH.equals(computeVerifyHash(aesKey))) {
            throw new SecurityException("رمز التفعيل غير صالح أو مخصص لجهاز آخر!");
        }

        // Verify HMAC-SHA256 authentication tag
        String macMsg = "CX2|" + deviceCode + "|" + pkg + "|" + expiry + "|" + wrappedB64;
        byte[] expectedMac = Arrays.copyOfRange(hmacSha256(aesKey, macMsg.getBytes(StandardCharsets.UTF_8)), 0, 16);
        byte[] givenMac = Base64.decode(macB64, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        if (!MessageDigest.isEqual(expectedMac, givenMac)) {
            throw new SecurityException("توقيع رمز التفعيل غير صالح!");
        }

        // Read assets/app.enc: [16-byte IV || ciphertext || 32-byte HMAC-SHA256]
        InputStream is = ctx.getAssets().open("app.enc");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        is.close();
        byte[] encAll = bos.toByteArray();
        if (encAll.length < 64) throw new SecurityException("ملف التطبيق المشفر تالف.");

        int macOffset = encAll.length - 32;
        byte[] ivAndCipher = Arrays.copyOfRange(encAll, 0, macOffset);
        byte[] fileMac = Arrays.copyOfRange(encAll, macOffset, encAll.length);
        if (!MessageDigest.isEqual(hmacSha256(aesKey, ivAndCipher), fileMac)) {
            throw new SecurityException("فشل التحقق من سلامة ملف التطبيق المشفر!");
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
            Arrays.fill(wrapKey, (byte) 0);
            Arrays.fill(aesKey, (byte) 0);
            if (plainBytes != null) Arrays.fill(plainBytes, (byte) 0);
        }
    }
}

package com.wkrepo.system.service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 日程調整で使う推測できないトークン（CSRF・ゲスト用リンク・ゲストの修正用リンク）。
 * SecureRandom の 256 ビットを URL で使える Base64 にする（43 文字）。
 */
public final class ScheduleTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private ScheduleTokens() {
    }

    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 比較にかかる時間から一致した文字数を推測されないよう、定数時間で比べる */
    public static boolean matches(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }
}

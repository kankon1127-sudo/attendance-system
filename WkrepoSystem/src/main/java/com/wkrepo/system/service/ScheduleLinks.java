package com.wkrepo.system.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * 日程調整のゲスト用リンク・修正用リンク（他の人に渡すので完全な URL）。
 * app.base-url（メールのリンクと同じ設定）があればそれを先頭に使い、なければ処理中のリクエストの URL から作る。
 */
@Component
public class ScheduleLinks {

    private final String baseUrl;

    public ScheduleLinks(@Value("${app.base-url:}") String baseUrl) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
    }

    public String guestLink(String guestToken) {
        return base() + "/schedule/guest/" + guestToken;
    }

    public String editLink(String editToken) {
        return base() + "/schedule/guest/edit/" + editToken;
    }

    private String base() {
        return baseUrl.isEmpty() ? ServletUriComponentsBuilder.fromCurrentContextPath().toUriString() : baseUrl;
    }
}

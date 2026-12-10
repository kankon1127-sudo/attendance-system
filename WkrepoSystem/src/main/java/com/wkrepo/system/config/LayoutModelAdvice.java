package com.wkrepo.system.config;

import com.wkrepo.system.entity.User;
import com.wkrepo.system.service.NotificationService;
import com.wkrepo.system.service.ScheduleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * すべての画面（layout.html）で使う値。ヘッダーのベルに表示する未読通知の件数。
 * JSON を返す API でも呼ばれるが、件数を数えるだけの軽いクエリ。
 */
@ControllerAdvice
public class LayoutModelAdvice {

    private static final Logger logger = LoggerFactory.getLogger(LayoutModelAdvice.class);

    private final NotificationService notificationService;
    private final ScheduleService scheduleService;

    public LayoutModelAdvice(NotificationService notificationService, ScheduleService scheduleService) {
        this.notificationService = notificationService;
        this.scheduleService = scheduleService;
    }

    /** 勤務区分の保存値 → 画面の文言キー（勤怠・チーム・月報の画面で使う） */
    @ModelAttribute("statusLabels")
    public java.util.Map<String, String> statusLabels() {
        return com.wkrepo.system.service.AttendanceService.STATUS_LABEL_KEYS;
    }

    @ModelAttribute("unreadNotificationCount")
    public long unreadNotificationCount(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        Object user = session == null ? null : session.getAttribute("user");
        return user instanceof User loggedIn ? notificationService.unreadCount(loggedIn.getId()) : 0;
    }

    /** メニューの「日程調整」のバッジ：未回答の日程調整の件数。失敗しても画面は表示する */
    @ModelAttribute("pendingScheduleCount")
    public long pendingScheduleCount(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        Object user = session == null ? null : session.getAttribute("user");
        if (!(user instanceof User loggedIn)) {
            return 0;
        }
        try {
            return scheduleService.pendingCount(loggedIn);
        } catch (RuntimeException e) {
            logger.warn("日程調整の未回答件数を取得できません userId={}", loggedIn.getId(), e);
            return 0;
        }
    }
}

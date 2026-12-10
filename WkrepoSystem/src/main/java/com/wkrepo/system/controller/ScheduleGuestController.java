package com.wkrepo.system.controller;

import com.wkrepo.system.config.Messages;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleOption;
import com.wkrepo.system.entity.ScheduleResponse;
import com.wkrepo.system.exception.BusinessException;
import com.wkrepo.system.exception.ScheduleAccessException;
import com.wkrepo.system.exception.ScheduleValidationException;
import com.wkrepo.system.interceptor.ScheduleCsrfInterceptor;
import com.wkrepo.system.service.GuestRateLimiter;
import com.wkrepo.system.service.ScheduleLinks;
import com.wkrepo.system.service.ScheduleService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 日程調整のゲスト用画面（ログイン不要。PermissionInterceptor の対象外）。
 * リンクのトークンで 1 件のイベントだけを扱い、見せるのはタイトル・説明・候補日時・集計表（名前と ○△×）だけ。
 * <ul>
 *   <li>/schedule/guest/{token}：初回は名前を入れて回答。同じブラウザで回答済みなら（Cookie）修正になる。
 *       ?new=true で別の人として回答できる（ブラウザが覚えるのは最後に回答した人）</li>
 *   <li>/schedule/guest/edit/{editToken}：修正用リンク（回答後に表示）</li>
 * </ul>
 * 送信は同じ IP から 1 分間に 10 回まで（GuestRateLimiter）。
 */
@Controller
@RequestMapping("/schedule/guest")
public class ScheduleGuestController {

    /** ブラウザに保存する修正用トークンの Cookie 名（イベントごと） */
    static final String COOKIE_PREFIX = "schedule_guest_";
    private static final Duration COOKIE_AGE = Duration.ofDays(180);

    private final ScheduleService scheduleService;
    private final GuestRateLimiter rateLimiter;
    private final ScheduleLinks links;
    private final Messages messages;

    public ScheduleGuestController(ScheduleService scheduleService, GuestRateLimiter rateLimiter, ScheduleLinks links,
                                   Messages messages) {
        this.scheduleService = scheduleService;
        this.rateLimiter = rateLimiter;
        this.links = links;
        this.messages = messages;
    }

    @ModelAttribute("scheduleCsrf")
    public String csrfToken(HttpSession session) {
        return ScheduleCsrfInterceptor.token(session);
    }

    /**
     * ゲスト用リンク。同じブラウザで回答済みなら、その回答の修正画面になる。
     * ?new=true なら、回答済みでも新しい人の回答画面（1 台のブラウザで複数人が回答する・代わりに入力する場合）。
     */
    @GetMapping("/{token}")
    public String page(@PathVariable("token") String token,
                       @RequestParam(name = "new", defaultValue = "false") boolean newPerson,
                       HttpServletRequest request, Model model) {
        ScheduleEvent event = scheduleService.requireGuestEvent(token);
        ScheduleResponse remembered = scheduleService.guestResponseFor(event, cookieValue(request, event.getId()));
        if (newPerson) {
            model.addAttribute("rememberedName", remembered == null ? null : remembered.getGuestName());
            return render(model, request, event, token, null, null, null, null, Map.of());
        }
        return render(model, request, event, token, remembered, null, null, null, Map.of());
    }

    /** ゲストの初回の回答 */
    @PostMapping("/{token}/answer")
    public String answer(@PathVariable("token") String token, @RequestParam Map<String, String> params,
                         HttpServletRequest request, HttpServletResponse response, Model model,
                         RedirectAttributes redirect) {
        limit(request);
        ScheduleEvent event = scheduleService.requireGuestEvent(token);
        Map<Long, String> answers = ScheduleController.answerParams(params);
        ScheduleResponse saved;
        try {
            saved = scheduleService.submitGuestAnswer(token, params.get("guestName"), answers, params.get("comment"));
        } catch (BusinessException e) {
            redirect.addFlashAttribute("errorMessage", messages.of(e));
            return "redirect:/schedule/guest/" + token;
        } catch (ScheduleValidationException e) {
            ScheduleResponse remembered = scheduleService.guestResponseFor(event, cookieValue(request, event.getId()));
            model.addAttribute("rememberedName", remembered == null ? null : remembered.getGuestName());
            return render(model, request, event, token, null, answers, params.get("comment"), params.get("guestName"), e.getErrors());
        } catch (DataIntegrityViolationException e) {
            // 同じ名前の送信がほぼ同時に来た場合（DB の一意制約）
            return render(model, request, event, token, null, answers, params.get("comment"), params.get("guestName"),
                    Map.of("guestName", new ScheduleValidationException.FieldError("schedule.error.guestNameTaken", new Object[0])));
        }
        rememberInBrowser(request, response, event.getId(), saved.getGuestEditToken());
        redirect.addFlashAttribute("message", messages.get("schedule.message.answered"));
        redirect.addFlashAttribute("justAnswered", true);
        return "redirect:/schedule/guest/" + token;
    }

    /** 修正用リンク。開いたブラウザにも覚えさせる */
    @GetMapping("/edit/{editToken}")
    public String editPage(@PathVariable("editToken") String editToken, HttpServletRequest request,
                           HttpServletResponse response, Model model) {
        ScheduleResponse mine = scheduleService.requireGuestResponse(editToken);
        ScheduleEvent event = scheduleService.get(mine.getEventId());
        rememberInBrowser(request, response, event.getId(), editToken);
        return render(model, request, event, null, mine, null, null, null, Map.of());
    }

    /** ゲストの回答の修正（修正用トークンの本人の回答だけ） */
    @PostMapping("/edit/{editToken}")
    public String update(@PathVariable("editToken") String editToken, @RequestParam Map<String, String> params,
                         HttpServletRequest request, Model model, RedirectAttributes redirect) {
        limit(request);
        ScheduleResponse mine = scheduleService.requireGuestResponse(editToken);
        ScheduleEvent event = scheduleService.get(mine.getEventId());
        Map<Long, String> answers = ScheduleController.answerParams(params);
        try {
            scheduleService.updateGuestAnswer(editToken, answers, params.get("comment"));
        } catch (BusinessException e) {
            redirect.addFlashAttribute("errorMessage", messages.of(e));
            return "redirect:/schedule/guest/edit/" + editToken;
        } catch (ScheduleValidationException e) {
            return render(model, request, event, null, mine, answers, params.get("comment"), null, e.getErrors());
        }
        redirect.addFlashAttribute("message", messages.get("schedule.message.answered"));
        return "redirect:/schedule/guest/edit/" + editToken;
    }

    /** リンクが無効（404）・送信が多すぎる（429）は、ゲスト用のエラー画面 */
    @ExceptionHandler(ScheduleAccessException.class)
    public String error(ScheduleAccessException e, HttpServletResponse response, Model model) {
        response.setStatus(e.getStatus());
        model.addAttribute("errorMessage", messages.get(e.getMessage()));
        return "schedule-guest-error";
    }

    private void limit(HttpServletRequest request) {
        if (!rateLimiter.tryAcquire(request.getRemoteAddr())) {
            throw ScheduleAccessException.tooManyRequests();
        }
    }

    /**
     * ゲスト画面の表示。mine があれば修正（名前は固定）、なければ初回の回答。
     * 入力エラーで戻すときは、送られた値（selected / comment / guestName）をそのまま表示する。
     */
    private String render(Model model, HttpServletRequest request, ScheduleEvent event, String guestToken,
                          ScheduleResponse mine, Map<Long, String> selected, String comment, String guestName,
                          Map<String, ScheduleValidationException.FieldError> errors) {
        ScheduleService.Summary summary = scheduleService.guestSummary(event, mine);
        List<ScheduleOption> options = summary.options();
        Map<Long, String> current = new LinkedHashMap<>();
        if (selected != null) {
            current.putAll(selected);
        } else if (mine != null) {
            scheduleService.answersOf(mine).forEach((optionId, value) -> current.put(optionId, value.name()));
        }
        Map<String, String> errorMessages = new LinkedHashMap<>();
        errors.forEach((field, error) -> errorMessages.put(field, messages.get(error.messageKey(), error.args())));
        model.addAttribute("summary", summary);
        model.addAttribute("event", event);
        model.addAttribute("options", options);
        model.addAttribute("mine", mine);
        model.addAttribute("selected", current);
        model.addAttribute("comment", comment != null ? comment : mine == null ? null : mine.getComment());
        model.addAttribute("guestName", mine != null ? mine.getGuestName() : guestName);
        model.addAttribute("errors", errorMessages);
        model.addAttribute("newOptionIds", mine != null && selected == null
                ? options.stream().map(ScheduleOption::getId).filter(id -> !current.containsKey(id)).toList()
                : List.of());
        model.addAttribute("formAction", mine != null
                ? "/schedule/guest/edit/" + mine.getGuestEditToken()
                : "/schedule/guest/" + guestToken + "/answer");
        model.addAttribute("editLink", mine == null ? null : links.editLink(mine.getGuestEditToken()));
        model.addAttribute("commentMax", ScheduleService.COMMENT_MAX);
        model.addAttribute("nameMax", ScheduleService.GUEST_NAME_MAX);
        return "schedule-guest";
    }

    private static String cookieValue(HttpServletRequest request, Long eventId) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if ((COOKIE_PREFIX + eventId).equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /** 同じブラウザで開き直したときに修正できるよう、修正用トークンを Cookie に保存する（JavaScript からは読めない） */
    private static void rememberInBrowser(HttpServletRequest request, HttpServletResponse response, Long eventId,
                                          String editToken) {
        Cookie cookie = new Cookie(COOKIE_PREFIX + eventId, editToken);
        cookie.setPath("/schedule/guest");
        cookie.setHttpOnly(true);
        cookie.setSecure(request.isSecure());
        cookie.setMaxAge((int) COOKIE_AGE.toSeconds());
        cookie.setAttribute("SameSite", "Lax");
        response.addCookie(cookie);
    }
}

package com.wkrepo.system.controller;

import com.wkrepo.system.config.Messages;
import com.wkrepo.system.dto.ScheduleForm;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleOption;
import com.wkrepo.system.entity.ScheduleResponse;
import com.wkrepo.system.entity.User;
import com.wkrepo.system.exception.BusinessException;
import com.wkrepo.system.exception.ScheduleAccessException;
import com.wkrepo.system.exception.ScheduleConfirmationRequiredException;
import com.wkrepo.system.exception.ScheduleValidationException;
import com.wkrepo.system.interceptor.ScheduleCsrfInterceptor;
import com.wkrepo.system.service.ScheduleLinks;
import com.wkrepo.system.service.ScheduleOptionParser;
import com.wkrepo.system.service.ScheduleService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 日程調整（ログインした社員用）：一覧・新規作成・編集。権限はすべて ScheduleService で確認する。
 */
@Controller
@RequestMapping("/schedule")
public class ScheduleController {

    private static final String CURRENT_PAGE = "schedule";
    private static final List<String> TABS = List.of("mine", "toAnswer", "ended");

    private final ScheduleService scheduleService;
    private final Messages messages;
    private final ScheduleLinks links;

    public ScheduleController(ScheduleService scheduleService, Messages messages, ScheduleLinks links) {
        this.scheduleService = scheduleService;
        this.messages = messages;
        this.links = links;
    }

    /** 候補日時は最大 30 件。添字の大きい options[9999] で大量の行を作らせない */
    @InitBinder("form")
    void initBinder(WebDataBinder binder) {
        binder.setAutoGrowCollectionLimit(64);
        binder.setAllowedFields("title", "description", "deadline", "targetType", "targetUserIds", "confirmed", "guestEnabled",
                "options[*].id", "options[*].date", "options[*].start", "options[*].end");
    }

    @ModelAttribute("scheduleCsrf")
    public String csrfToken(HttpSession session) {
        return ScheduleCsrfInterceptor.token(session);
    }

    @GetMapping
    public String list(@RequestParam(name = "tab", required = false) String tab, HttpSession session, Model model) {
        User user = currentUser(session);
        ScheduleService.ListView view = scheduleService.list(user);
        // List.of の contains(null) は NullPointerException になるので null を先に除く
        String activeTab = tab != null && TABS.contains(tab) ? tab
                : view.toAnswer().stream().anyMatch(ScheduleService.ListRow::needsMyAnswer) || view.mine().isEmpty()
                ? "toAnswer" : "mine";
        model.addAttribute("view", view);
        model.addAttribute("activeTab", activeTab);
        return page(model, user, "schedule-list");
    }

    @GetMapping("/new")
    public String newForm(HttpSession session, Model model) {
        ScheduleForm form = new ScheduleForm();
        form.getOptions().add(new ScheduleForm.OptionRow());
        return form(model, currentUser(session), form, null, Map.of());
    }

    @PostMapping
    public String create(@ModelAttribute("form") ScheduleForm form, HttpSession session, Model model,
                         RedirectAttributes redirect) {
        User user = currentUser(session);
        ScheduleEvent created;
        try {
            created = scheduleService.create(user, form);
        } catch (ScheduleValidationException e) {
            return form(model, user, form, null, e.getErrors());
        }
        redirect.addFlashAttribute("message", messages.get("schedule.message.created"));
        return "redirect:/schedule/" + created.getId();
    }

    // ------------------------------------------------------------------ 集計・回答

    @GetMapping("/{id}")
    public String summary(@PathVariable("id") Long id, HttpSession session, Model model) {
        User user = currentUser(session);
        ScheduleService.Summary summary = scheduleService.summary(id, user);
        model.addAttribute("summary", summary);
        // ゲスト用リンクは作成者（編集できる人）にだけ見せる
        model.addAttribute("guestLink", summary.canEdit() ? guestLinkOf(summary.event()) : null);
        return page(model, user, "schedule-summary");
    }

    /** ゲスト用リンクを作り直す（古いリンクは無効になる）。作成者だけ */
    @PostMapping("/{id}/guest/regenerate")
    public String regenerateGuestLink(@PathVariable("id") Long id, HttpSession session, RedirectAttributes redirect) {
        scheduleService.regenerateGuestToken(id, currentUser(session));
        redirect.addFlashAttribute("message", messages.get("schedule.message.guestLinkRegenerated"));
        return "redirect:/schedule/" + id + "/edit";
    }

    private String guestLinkOf(ScheduleEvent event) {
        return event != null && event.isGuestEnabled() && event.getGuestToken() != null
                ? links.guestLink(event.getGuestToken()) : null;
    }

    @GetMapping("/{id}/answer")
    public String answerForm(@PathVariable("id") Long id, HttpSession session, Model model, RedirectAttributes redirect) {
        User user = currentUser(session);
        ScheduleEvent event = scheduleService.requireAnswerable(id, user);
        try {
            scheduleService.ensureAcceptingAnswers(event);
        } catch (BusinessException e) {
            redirect.addFlashAttribute("errorMessage", messages.of(e));
            return "redirect:/schedule/" + id;
        }
        ScheduleResponse mine = scheduleService.myResponse(id, user);
        Map<Long, String> selected = new LinkedHashMap<>();
        scheduleService.answersOf(mine).forEach((optionId, value) -> selected.put(optionId, value.name()));
        return answerPage(model, user, event, selected, mine == null ? null : mine.getComment(), mine != null, Map.of());
    }

    /** 本人の回答を保存する。他人の回答を指定するパラメータはない（常にログイン中の本人の回答） */
    @PostMapping("/{id}/answer")
    public String submitAnswer(@PathVariable("id") Long id, @RequestParam Map<String, String> params,
                               HttpSession session, Model model, RedirectAttributes redirect) {
        User user = currentUser(session);
        Map<Long, String> answers = answerParams(params);
        String comment = params.get("comment");
        try {
            scheduleService.submitAnswer(id, user, answers, comment);
        } catch (BusinessException e) {
            redirect.addFlashAttribute("errorMessage", messages.of(e));
            return "redirect:/schedule/" + id;
        } catch (ScheduleValidationException e) {
            ScheduleEvent event = scheduleService.requireAnswerable(id, user);
            boolean answeredBefore = scheduleService.myResponse(id, user) != null;
            return answerPage(model, user, event, answers, comment, answeredBefore, e.getErrors());
        }
        redirect.addFlashAttribute("message", messages.get("schedule.message.answered"));
        return "redirect:/schedule/" + id;
    }

    /** 作成者が回答を 1 件削除する（画面で確認してから送信） */
    @PostMapping("/{id}/responses/{responseId}/delete")
    public String deleteResponse(@PathVariable("id") Long id, @PathVariable("responseId") Long responseId,
                                 HttpSession session, RedirectAttributes redirect) {
        scheduleService.deleteResponse(id, responseId, currentUser(session));
        redirect.addFlashAttribute("message", messages.get("schedule.message.responseDeleted"));
        return "redirect:/schedule/" + id;
    }

    // ------------------------------------------------------------------ 確定・終了・削除（作成者・ADMIN）

    @PostMapping("/{id}/decide")
    public String decide(@PathVariable("id") Long id, @RequestParam(name = "optionId", required = false) Long optionId,
                         HttpSession session, RedirectAttributes redirect) {
        try {
            scheduleService.decide(id, optionId, currentUser(session));
        } catch (BusinessException e) {
            redirect.addFlashAttribute("errorMessage", messages.of(e));
            return "redirect:/schedule/" + id;
        }
        redirect.addFlashAttribute("message", messages.get("schedule.message.decided"));
        return "redirect:/schedule/" + id;
    }

    @PostMapping("/{id}/close")
    public String close(@PathVariable("id") Long id, HttpSession session, RedirectAttributes redirect) {
        scheduleService.close(id, currentUser(session));
        redirect.addFlashAttribute("message", messages.get("schedule.message.closed"));
        return "redirect:/schedule/" + id;
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable("id") Long id, HttpSession session, RedirectAttributes redirect) {
        scheduleService.delete(id, currentUser(session));
        redirect.addFlashAttribute("message", messages.get("schedule.message.deleted"));
        return "redirect:/schedule";
    }

    /** answer_{候補日時 ID}=OK/MAYBE/NO を取り出す（数字でない ID は無視） */
    static Map<Long, String> answerParams(Map<String, String> params) {
        Map<Long, String> answers = new LinkedHashMap<>();
        params.forEach((name, value) -> {
            if (name.startsWith("answer_")) {
                try {
                    answers.put(Long.valueOf(name.substring("answer_".length())), value);
                } catch (NumberFormatException ignored) {
                    // 不正なパラメータ名は無視する
                }
            }
        });
        return answers;
    }

    private String answerPage(Model model, User user, ScheduleEvent event, Map<Long, String> selected, String comment,
                              boolean answeredBefore, Map<String, ScheduleValidationException.FieldError> errors) {
        List<ScheduleOption> options = scheduleService.options(event.getId());
        Map<String, String> errorMessages = new LinkedHashMap<>();
        errors.forEach((field, error) -> errorMessages.put(field, messages.get(error.messageKey(), error.args())));
        model.addAttribute("event", event);
        model.addAttribute("options", options);
        model.addAttribute("selected", selected);
        model.addAttribute("comment", comment);
        model.addAttribute("answeredBefore", answeredBefore);
        // 回答済みの人に、後から追加された候補日時（未回答）を知らせる
        model.addAttribute("newOptionIds", answeredBefore && errors.isEmpty()
                ? options.stream().map(ScheduleOption::getId).filter(optionId -> !selected.containsKey(optionId)).toList()
                : List.of());
        model.addAttribute("errors", errorMessages);
        model.addAttribute("commentMax", ScheduleService.COMMENT_MAX);
        return page(model, user, "schedule-answer");
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable("id") Long id, HttpSession session, Model model) {
        User user = currentUser(session);
        ScheduleEvent event = scheduleService.requireEditable(id, user);
        return form(model, user, scheduleService.toForm(event), event, Map.of());
    }

    @PostMapping("/{id}/edit")
    public String update(@PathVariable("id") Long id, @ModelAttribute("form") ScheduleForm form, HttpSession session,
                         Model model, RedirectAttributes redirect) {
        User user = currentUser(session);
        ScheduleEvent event = scheduleService.requireEditable(id, user);
        try {
            scheduleService.update(id, user, form);
        } catch (ScheduleValidationException e) {
            return form(model, user, form, event, e.getErrors());
        } catch (ScheduleConfirmationRequiredException e) {
            model.addAttribute("confirmation", e);
            return form(model, user, form, event, Map.of());
        }
        redirect.addFlashAttribute("message", messages.get("schedule.message.updated"));
        return "redirect:/schedule/" + id;
    }

    /** 候補日時の一括入力を解析する（画面の「読み込む」ボタン）。行の追加は画面側で行う */
    @PostMapping("/options/parse")
    @ResponseBody
    public Map<String, Object> parseOptions(@RequestParam(name = "text", required = false) String text) {
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse(text, scheduleService.today());
        List<Map<String, String>> options = result.options().stream().map(parsed -> Map.of(
                "date", parsed.start().toLocalDate().toString(),
                "start", parsed.start().toLocalTime().toString(),
                "end", parsed.end() == null ? "" : parsed.end().toLocalTime().toString())).toList();
        List<String> errors = result.errors().stream()
                .map(error -> messages.get("schedule.form.bulkLineError", error.lineNumber(),
                        error.line(), messages.get(error.messageKey())))
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("options", options);
        body.put("errors", errors);
        return body;
    }

    /** 権限なし（403）・存在しない（404）は専用の画面を、そのステータスで返す */
    @ExceptionHandler(ScheduleAccessException.class)
    public String accessDenied(ScheduleAccessException e, HttpSession session, HttpServletResponse response, Model model) {
        response.setStatus(e.getStatus());
        model.addAttribute("errorMessage", messages.get(e.getMessage()));
        return page(model, currentUser(session), "schedule-error");
    }

    private String form(Model model, User user, ScheduleForm form, ScheduleEvent event,
                        Map<String, ScheduleValidationException.FieldError> errors) {
        Map<String, String> errorMessages = new LinkedHashMap<>();
        errors.forEach((field, error) -> errorMessages.put(field, messages.get(error.messageKey(), error.args())));
        Map<Long, ScheduleOption> existingOptions = event == null ? Map.of()
                : scheduleService.options(event.getId()).stream()
                .collect(Collectors.toMap(ScheduleOption::getId, Function.identity()));
        model.addAttribute("form", form);
        model.addAttribute("event", event);
        model.addAttribute("guestLink", guestLinkOf(event));
        model.addAttribute("errors", errorMessages);
        model.addAttribute("existingOptions", existingOptions);
        model.addAttribute("answerCounts", event == null ? Map.of() : scheduleService.answerCountsByOption(event.getId()));
        model.addAttribute("memberGroups", scheduleService.memberGroups());
        model.addAttribute("maxOptions", ScheduleService.MAX_OPTIONS);
        model.addAttribute("titleMax", ScheduleService.TITLE_MAX);
        model.addAttribute("descriptionMax", ScheduleService.DESCRIPTION_MAX);
        model.addAttribute("today", scheduleService.today().toString());
        return page(model, user, "schedule-form");
    }

    private static String page(Model model, User user, String view) {
        model.addAttribute("user", user);
        model.addAttribute("currentPage", CURRENT_PAGE);
        return view;
    }

    /** ログインは PermissionInterceptor が確認済み */
    private static User currentUser(HttpSession session) {
        return (User) session.getAttribute("user");
    }
}

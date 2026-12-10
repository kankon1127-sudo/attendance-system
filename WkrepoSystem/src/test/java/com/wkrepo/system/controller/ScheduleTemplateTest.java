package com.wkrepo.system.controller;

import com.wkrepo.system.TestData;
import com.wkrepo.system.dto.ScheduleForm;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleOption;
import com.wkrepo.system.entity.User;
import com.wkrepo.system.enums.ScheduleAnswerValue;
import com.wkrepo.system.enums.ScheduleStatus;
import com.wkrepo.system.service.ScheduleBestOption;
import com.wkrepo.system.service.ScheduleFormat;
import com.wkrepo.system.service.ScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 日程調整の画面を実際のテンプレートで描画する（Spring を起動しない）。
 * T12：利用者が入力した文字（タイトル・説明・コメント・名前）は HTML として解釈されず、文字のまま表示される。
 */
class ScheduleTemplateTest {

    private static final String XSS = "<script>alert(1)</script>";
    private static final String XSS_ESCAPED = "&lt;script&gt;alert(1)&lt;/script&gt;";

    private SpringTemplateEngine engine;
    private StaticApplicationContext applicationContext;
    private final User user = TestData.user(3L, "GENERAL", "開発部");
    private ScheduleEvent event;
    private ScheduleOption option1;
    private ScheduleOption option2;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("messages");
        messageSource.setDefaultEncoding("UTF-8");
        messageSource.setFallbackToSystemLocale(false);
        engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setTemplateEngineMessageSource(messageSource);
        applicationContext = new StaticApplicationContext();
        applicationContext.registerBean("scheduleFormat", ScheduleFormat.class);
        applicationContext.refresh();

        event = new ScheduleEvent();
        event.setId(7L);
        event.setTitle(XSS);
        event.setDescription("<b>太字にならない</b>");
        event.setCreatorId(user.getId());
        event.setDeadlineAt(LocalDateTime.of(2026, 12, 15, 23, 59, 59));
        option1 = option(11L, LocalDateTime.of(2026, 12, 18, 19, 0), null);
        option2 = option(12L, LocalDateTime.of(2026, 12, 19, 18, 0), LocalDateTime.of(2026, 12, 19, 20, 0));
    }

    @Test
    void t12SummaryShowsUserInputAsText() {
        ScheduleService.Respondent guest = new ScheduleService.Respondent(1L, null, "<img src=x onerror=alert(1)>", true,
                false, XSS, Map.of(option1.getId(), ScheduleAnswerValue.OK), null);
        ScheduleService.Respondent me = new ScheduleService.Respondent(2L, user.getId(), "User3", false, true, null,
                Map.of(option1.getId(), ScheduleAnswerValue.MAYBE, option2.getId(), ScheduleAnswerValue.NO), null);
        Map<Long, ScheduleBestOption.Tally> tallies = new LinkedHashMap<>();
        tallies.put(option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 1, 1, 0));
        tallies.put(option2.getId(), new ScheduleBestOption.Tally(option2.getId(), 0, 0, 1));
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "<i>作成者</i>", List.of(option1, option2),
                tallies, Set.of(option1.getId()), List.of(guest, me), List.of("<u>未回答</u>"), 1, 2, null,
                false, true, true, true, true, me);

        String html = render("schedule-summary", Map.of("summary", summary));

        assertThat(html).doesNotContain(XSS).contains(XSS_ESCAPED);
        // 作成者には確定・終了・削除。確定する日時の初期選択は最適な日時
        assertThat(html).contains("/schedule/7/decide").contains("/schedule/7/close").contains("/schedule/7/delete")
                .containsPattern("<option value=\"11\"[^>]*selected=\"selected\">★ 12/18\\(金\\) 19:00〜</option>")
                .doesNotContainPattern("<option value=\"12\"[^>]*selected");
        assertThat(html).doesNotContain("<img src=x").contains("&lt;img src=x onerror=alert(1)&gt;（ゲスト）");
        assertThat(html).doesNotContain("<b>太字").doesNotContain("<i>作成者").doesNotContain("<u>未回答");
        // 最適な日時の強調、○△× と未回答の表示
        assertThat(html).contains("is-best").contains("answer-OK").contains("answer-MAYBE").contains("answer-NO")
                .contains("answer-missing").contains("12/18(金) 19:00〜").contains("12/19(土) 18:00〜20:00");
    }

    @Test
    void summaryShowsCardsPerOptionForPhonesAndKeepsTheTableForWideScreens() {
        event.setTitle("歓迎会");
        ScheduleService.Respondent yamada = new ScheduleService.Respondent(1L, 5L, "山田", false, false, "19 時以降なら",
                Map.of(option1.getId(), ScheduleAnswerValue.OK, option2.getId(), ScheduleAnswerValue.NO), null);
        ScheduleService.Respondent guest = new ScheduleService.Respondent(2L, null, "<b>佐藤</b>", true, false, null,
                Map.of(option1.getId(), ScheduleAnswerValue.OK, option2.getId(), ScheduleAnswerValue.MAYBE), null);
        ScheduleService.Respondent suzuki = new ScheduleService.Respondent(3L, 6L, "鈴木", false, false, null,
                Map.of(option1.getId(), ScheduleAnswerValue.MAYBE), null);
        Map<Long, ScheduleBestOption.Tally> tallies = Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 2, 1, 0),
                option2.getId(), new ScheduleBestOption.Tally(option2.getId(), 0, 1, 1));
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "作成者", List.of(option1, option2),
                tallies, Set.of(option1.getId()), List.of(yamada, guest, suzuki), List.of("田中", "高橋"), 3, 5, null,
                false, true, false, false, false, null);

        String html = render("schedule-summary", Map.of("summary", summary)).replaceAll("\\s+", " ");

        // 表は 768px 以上だけ、カードは 768px 未満だけ
        assertThat(html).contains("class=\"summary-cards d-md-none\"").contains("class=\"summary-scroll d-none d-md-block\"");
        String cards = html.substring(html.indexOf("summary-cards"), html.indexOf("summary-scroll"));
        // 候補日時の順に 1 枚ずつ。最適な日時は ★ 付きで強調
        assertThat(cards.indexOf("12/18(金) 19:00〜")).isLessThan(cards.indexOf("12/19(土) 18:00〜20:00"));
        assertThat(cards).containsPattern("summary-card is-best\"> <div class=\"summary-card-head\"> "
                + "<i class=\"bi bi-star-fill best-mark\"[^>]*></i> <span>12/18\\(金\\) 19:00〜</span>");
        assertThat(cards.split("best-mark", -1)).hasSize(2);
        // ○△× ごとに人数と名前。「名前＋ゲスト標記＋、」でひとかたまり、名前の間でだけ折り返す。名前は文字として表示
        assertThat(cards).contains("answer-OK\">○</span> <span class=\"summary-card-count\">2 人</span> "
                + "<span class=\"summary-card-names\"><span class=\"name-chip\" title=\"山田\"><span>山田</span>、</span><wbr>"
                + "<span class=\"name-chip\" title=\"&lt;b&gt;佐藤&lt;/b&gt;\"><span>&lt;b&gt;佐藤&lt;/b&gt;</span>"
                + "<span class=\"guest-tag\">ゲスト</span></span></span>");
        assertThat(cards).doesNotContain("（ゲスト）");
        assertThat(cards).contains("answer-MAYBE\">△</span> <span class=\"summary-card-count\">1 人</span> "
                + "<span class=\"summary-card-names\"><span class=\"name-chip\" title=\"鈴木\"><span>鈴木</span></span></span>");
        // 0 人のときは人数だけ
        assertThat(cards).containsPattern("answer-NO\">×</span> <span class=\"summary-card-count\">0 人</span> </div>");
        // 「回答一覧」と ★ の説明は別の行
        assertThat(html).contains("<h6 class=\"mt-4 mb-1\">回答一覧</h6> <div class=\"best-legend mb-2\">");
        // カードの下にコメント（書いた人だけ）と未回答者一覧
        String comments = html.substring(html.indexOf("回答者のコメント"));
        assertThat(html.indexOf("回答者のコメント")).isGreaterThan(html.indexOf("summary-scroll"));
        assertThat(comments).contains("19 時以降なら").contains("<span>山田</span>").doesNotContain("鈴木")
                .doesNotContain("佐藤");
        assertThat(html).contains("未回答（2 人）").contains("田中、高橋");
        // 参加者には削除ボタンもコメントのない回答の一覧も出さない
        assertThat(html).doesNotContain("<span>回答を削除</span>").doesNotContain("/responses/").doesNotContain("<details");
    }

    @Test
    void managerCanDeleteAnswersWithAndWithoutComments() {
        ScheduleService.Respondent yamada = new ScheduleService.Respondent(1L, 5L, "山田", false, false, "遅れます",
                Map.of(option1.getId(), ScheduleAnswerValue.OK), null);
        ScheduleService.Respondent guest = new ScheduleService.Respondent(2L, null, "佐藤", true, false, "  ",
                Map.of(option1.getId(), ScheduleAnswerValue.NO), null);
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "作成者", List.of(option1), Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 1, 0, 1)), Set.of(option1.getId()),
                List.of(yamada, guest), List.of(), 2, 2, null, false, true, true, true, true, null);

        String html = render("schedule-summary", Map.of("summary", summary)).replaceAll("\\s+", " ");

        String comments = html.substring(html.indexOf("回答者のコメント"), html.indexOf("コメントのない回答（1 件）"));
        assertThat(comments).contains("遅れます").contains("/schedule/7/responses/1/delete").doesNotContain("佐藤");
        String uncommented = html.substring(html.indexOf("コメントのない回答（1 件）"));
        assertThat(uncommented).contains("<span>佐藤</span><span class=\"guest-tag\">ゲスト</span>")
                .contains("/schedule/7/responses/2/delete");
        // 削除ボタンには「回答を削除」と書き、押すと誰の回答かを確認する
        assertThat(html).contains("aria-label=\"山田 さんの回答を削除\"").contains("<i class=\"bi bi-trash\"></i> <span>回答を削除</span>")
                .contains("data-confirm=\"佐藤 さんの回答を削除します。元に戻せません。よろしいですか？\"")
                .contains("return window.confirm(");
    }

    @Test
    void summaryOfDecidedEventShowsTheDecidedOption() {
        event.setStatus(ScheduleStatus.DECIDED);
        event.setDecidedOptionId(option2.getId());
        Map<Long, ScheduleBestOption.Tally> tallies = Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 0, 0, 0),
                option2.getId(), new ScheduleBestOption.Tally(option2.getId(), 0, 0, 0));
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "作成者", List.of(option1, option2),
                tallies, Set.of(), List.of(), List.of(), 0, 2, option2, false, true, false, false, false, null);

        String html = render("schedule-summary", Map.of("summary", summary));

        assertThat(html).contains("12/19(土) 18:00〜20:00 に確定しました。").contains("is-decided")
                .doesNotContain("/schedule/7/answer").doesNotContain("/schedule/7/edit");
        // 通知文：タイトルは文字として表示され、確定日時が入る
        assertThat(html).contains("【" + XSS_ESCAPED + "】12/19(土) 18:00〜20:00 に決定しました。予定を空けておいてください。")
                .contains("id=\"copyNotice\"");
        // 参加者には確定・終了・削除を出さない
        assertThat(html).doesNotContain("/schedule/7/decide").doesNotContain("/schedule/7/close")
                .doesNotContain("/schedule/7/delete");
    }

    @Test
    void decidedNoticeHasNoTildeWhenThereIsNoEndTime() {
        event.setStatus(ScheduleStatus.DECIDED);
        event.setTitle("歓迎会");
        event.setDecidedOptionId(option1.getId());
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "作成者", List.of(option1), Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 0, 0, 0)), Set.of(), List.of(), List.of(),
                0, 1, option1, false, true, false, false, true, null);

        String html = render("schedule-summary", Map.of("summary", summary));

        assertThat(html).contains("【歓迎会】12/18(金) 19:00 に決定しました。")
                // 確定後も削除はできるが、確定・終了はもうできない
                .contains("/schedule/7/delete").doesNotContain("/schedule/7/decide").doesNotContain("/schedule/7/close");
    }

    @Test
    void t12ListAnswerAndFormPagesEscapeTheTitle() {
        ScheduleService.ListRow row = new ScheduleService.ListRow(event, XSS, 1, 2, true, false, true, false);
        String list = render("schedule-list", Map.of(
                "view", new ScheduleService.ListView(List.of(row), List.of(), List.of()), "activeTab", "mine"));
        assertThat(list).doesNotContain(XSS).contains(XSS_ESCAPED);

        Map<String, Object> answer = new HashMap<>();
        answer.put("event", event);
        answer.put("options", List.of(option1, option2));
        answer.put("selected", Map.of(option1.getId(), "OK"));
        answer.put("comment", XSS);
        answer.put("answeredBefore", true);
        answer.put("newOptionIds", List.of(option2.getId()));
        answer.put("errors", Map.of("answer_12", "○・△・× のどれかを選んでください。"));
        answer.put("commentMax", ScheduleService.COMMENT_MAX);
        String answerHtml = render("schedule-answer", answer);
        assertThat(answerHtml).doesNotContain(XSS).contains(XSS_ESCAPED)
                .containsPattern("id=\"answer_11_OK\"[^>]*checked=\"checked\"")
                .doesNotContainPattern("id=\"answer_11_MAYBE\"[^>]*checked")
                .doesNotContainPattern("id=\"answer_12_OK\"[^>]*checked")
                .contains("候補日時が 1 件追加されました");

        ScheduleForm form = new ScheduleForm();
        form.setTitle(XSS);
        form.getOptions().add(ScheduleForm.OptionRow.existing(option1.getId()));
        form.getOptions().add(new ScheduleForm.OptionRow(null, "2026-12-20", "10:00", ""));
        Map<String, Object> formModel = new HashMap<>();
        formModel.put("form", form);
        formModel.put("event", event);
        formModel.put("errors", Map.of("options[1]", "エラー"));
        formModel.put("existingOptions", Map.of(option1.getId(), option1));
        formModel.put("answerCounts", Map.of(option1.getId(), 3L));
        formModel.put("memberGroups", List.of(new ScheduleService.MemberGroup("開発部", List.of(user))));
        formModel.put("maxOptions", ScheduleService.MAX_OPTIONS);
        formModel.put("titleMax", ScheduleService.TITLE_MAX);
        formModel.put("descriptionMax", ScheduleService.DESCRIPTION_MAX);
        formModel.put("today", "2026-12-10");
        String formHtml = render("schedule-form", formModel);
        assertThat(formHtml).doesNotContain(XSS).contains("value=\"" + XSS_ESCAPED + "\"")
                .contains("3 人回答済み").contains("data-key=\"2026-12-18 19:00|\"");
    }

    @Test
    void guestPageShowsOnlyNamesAndEscapesInput() {
        user.setEmail("taro@example.com");
        event.setGuestEnabled(true);
        event.setGuestToken("guest-token");
        ScheduleService.Respondent member = new ScheduleService.Respondent(1L, user.getId(), "User3", false, false,
                "社員のコメント", Map.of(option1.getId(), ScheduleAnswerValue.OK), null);
        ScheduleService.Respondent guest = new ScheduleService.Respondent(2L, null, "<img src=x onerror=alert(1)>", true,
                false, null, Map.of(option1.getId(), ScheduleAnswerValue.MAYBE), null);
        Map<Long, ScheduleBestOption.Tally> tallies = Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 1, 1, 0),
                option2.getId(), new ScheduleBestOption.Tally(option2.getId(), 0, 0, 0));
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "作成者の名前", List.of(option1, option2), tallies,
                Set.of(option1.getId()), List.of(member, guest), List.of("未回答の社員"), 1, 2, null,
                false, false, false, false, false, null);

        String html = render("schedule-guest", guestModel(summary, null, Map.of()));

        assertThat(html).doesNotContain(XSS).contains(XSS_ESCAPED)
                .doesNotContain("<img src=x").contains("&lt;img src=x onerror=alert(1)&gt;（ゲスト）");
        // 社員の情報は名前と ○△× だけ（メール・社員番号・コメント・未回答者・作成者は出さない）
        assertThat(html).contains("User3").doesNotContain("taro@example.com").doesNotContain("EMP3")
                .doesNotContain("社員のコメント").doesNotContain("未回答の社員").doesNotContain("作成者の名前");
        // 社員用の画面へのリンクやメニューはない
        assertThat(html).doesNotContain("/schedule/7").doesNotContain("href=\"/home\"").doesNotContain("sidebar");
        assertThat(html).contains("このリンクを知っている人は誰でも回答と集計を見られます")
                .contains("action=\"/schedule/guest/guest-token/answer\"").contains("name=\"guestName\"")
                .contains("noindex");
    }

    @Test
    void guestPageInEditModeShowsTheEditLinkAndFixedName() {
        event.setGuestEnabled(true);
        event.setGuestToken("guest-token");
        com.wkrepo.system.entity.ScheduleResponse mine = new com.wkrepo.system.entity.ScheduleResponse();
        mine.setGuestName("山田");
        mine.setGuestEditToken("edit-token");
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "", List.of(option1), Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 0, 0, 0)), Set.of(), List.of(), List.of(),
                0, 0, null, false, false, false, false, false, null);

        Map<String, Object> model = guestModel(summary, mine, Map.of("guestName", "この名前はすでに使われています。"));
        model.put("editLink", "http://localhost/schedule/guest/edit/edit-token");
        model.put("formAction", "/schedule/guest/edit/edit-token");
        String html = render("schedule-guest", model);

        assertThat(html).contains("value=\"http://localhost/schedule/guest/edit/edit-token\"")
                .contains("action=\"/schedule/guest/edit/edit-token\"")
                .containsPattern("id=\"guestName\"[^>]*readonly")
                .contains("この名前はすでに使われています。")
                // 同じブラウザで別の人も回答できる
                .contains("href=\"/schedule/guest/guest-token?new=true\"").contains("別の人として回答する");
    }

    @Test
    void guestPageForAnotherPersonTellsWhoIsRememberedInThisBrowser() {
        event.setGuestEnabled(true);
        event.setGuestToken("guest-token");
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "", List.of(option1), Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 0, 0, 0)), Set.of(), List.of(), List.of(),
                0, 0, null, false, false, false, false, false, null);
        Map<String, Object> model = guestModel(summary, null, Map.of());
        model.put("rememberedName", "<b>山田</b>");

        String html = render("schedule-guest", model);

        assertThat(html).contains("このブラウザでは &lt;b&gt;山田&lt;/b&gt; さんが回答済みです。")
                .contains("href=\"/schedule/guest/guest-token\"")
                .contains("action=\"/schedule/guest/guest-token/answer\"")
                .doesNotContain("別の人として回答する")
                .doesNotContainPattern("id=\"guestName\"[^>]*readonly");
    }

    @Test
    void guestPageOfDecidedEventHasNoForm() {
        event.setStatus(ScheduleStatus.DECIDED);
        event.setDecidedOptionId(option1.getId());
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "", List.of(option1), Map.of(
                option1.getId(), new ScheduleBestOption.Tally(option1.getId(), 0, 0, 0)), Set.of(), List.of(), List.of(),
                0, 0, option1, false, false, false, false, false, null);

        String html = render("schedule-guest", guestModel(summary, null, Map.of()));

        assertThat(html).contains("12/18(金) 19:00〜 に確定しました。").doesNotContain("id=\"answerForm\"");
    }

    private Map<String, Object> guestModel(ScheduleService.Summary summary, com.wkrepo.system.entity.ScheduleResponse mine,
                                           Map<String, String> errors) {
        Map<String, Object> model = new HashMap<>();
        model.put("summary", summary);
        model.put("event", summary.event());
        model.put("options", summary.options());
        model.put("mine", mine);
        model.put("selected", Map.of());
        model.put("comment", null);
        model.put("guestName", mine == null ? null : mine.getGuestName());
        model.put("errors", errors);
        model.put("newOptionIds", List.of());
        model.put("formAction", "/schedule/guest/guest-token/answer");
        model.put("editLink", null);
        model.put("commentMax", ScheduleService.COMMENT_MAX);
        model.put("nameMax", ScheduleService.GUEST_NAME_MAX);
        return model;
    }

    private String render(String template, Map<String, Object> model) {
        MockServletContext servletContext = new MockServletContext();
        MockHttpServletRequest request = new MockHttpServletRequest(servletContext);
        JakartaServletWebApplication application = JakartaServletWebApplication.buildApplication(servletContext);
        Map<String, Object> variables = new HashMap<>(model);
        variables.put("user", user);
        variables.put("currentPage", "schedule");
        variables.put("scheduleCsrf", "token");
        variables.put("pendingScheduleCount", 1L);
        variables.put("unreadNotificationCount", 0L);
        WebContext context = new WebContext(application.buildExchange(request, new MockHttpServletResponse()),
                Locale.JAPANESE, variables);
        context.setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                new ThymeleafEvaluationContext(applicationContext, null));
        return engine.process(template, context);
    }

    private static ScheduleOption option(Long id, LocalDateTime start, LocalDateTime end) {
        ScheduleOption option = new ScheduleOption(7L, start, end, 0);
        option.setId(id);
        return option;
    }
}

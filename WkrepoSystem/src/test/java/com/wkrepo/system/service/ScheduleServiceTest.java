package com.wkrepo.system.service;

import com.wkrepo.system.dto.ScheduleForm;
import com.wkrepo.system.entity.ScheduleAnswer;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleOption;
import com.wkrepo.system.entity.ScheduleResponse;
import com.wkrepo.system.entity.User;
import com.wkrepo.system.enums.ScheduleAnswerValue;
import com.wkrepo.system.enums.ScheduleStatus;
import com.wkrepo.system.enums.ScheduleTargetType;
import com.wkrepo.system.exception.BusinessException;
import com.wkrepo.system.exception.ScheduleAccessException;
import com.wkrepo.system.exception.ScheduleConfirmationRequiredException;
import com.wkrepo.system.exception.ScheduleValidationException;
import com.wkrepo.system.repository.ScheduleAnswerRepository;
import com.wkrepo.system.repository.ScheduleEventRepository;
import com.wkrepo.system.repository.ScheduleOptionRepository;
import com.wkrepo.system.repository.ScheduleResponseRepository;
import com.wkrepo.system.repository.ScheduleTargetRepository;
import com.wkrepo.system.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 日程調整のサービス（メモリ上の H2）：作成・編集の入力チェック、見られる人・編集できる人、回答済みデータの削除確認、未回答件数 */
@DataJpaTest(properties = {"app.h2.file-setup.enabled=false", "spring.jpa.show-sql=false"})
class ScheduleServiceTest {

    /** 2026/12/10（木）10:00 日本時間 */
    private static final Clock CLOCK = Clock.fixed(
            ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, ScheduleService.ZONE).toInstant(), ScheduleService.ZONE);

    @Autowired
    private ScheduleEventRepository eventRepository;
    @Autowired
    private ScheduleOptionRepository optionRepository;
    @Autowired
    private ScheduleTargetRepository targetRepository;
    @Autowired
    private ScheduleResponseRepository responseRepository;
    @Autowired
    private ScheduleAnswerRepository answerRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TestEntityManager entityManager;

    private ScheduleService service;
    private User creator;
    private User member;
    private User member2;
    private User member3;
    private User outsider;
    private User admin;

    @BeforeEach
    void setUp() {
        service = new ScheduleService(eventRepository, optionRepository, targetRepository, responseRepository,
                answerRepository, userRepository, CLOCK);
        creator = user("creator", "GENERAL");
        member = user("member", "GENERAL");
        member2 = user("member2", "GENERAL");
        member3 = user("member3", "MANAGER");
        outsider = user("outsider", "GENERAL");
        admin = user("admin", "ADMIN");
    }

    // ------------------------------------------------------------------ 作成

    @Test
    void createSavesOptionsInDateOrderAndDeadlineAtEndOfDay() {
        ScheduleForm form = form("歓迎会", row("2026-12-19", "18:00", "20:00"), row("2026-12-18", "19:00", ""));
        form.setDeadline("2026-12-15");
        form.setDescription("  場所は未定  ");

        ScheduleEvent event = service.create(creator, form);

        assertThat(event.getStatus()).isEqualTo(ScheduleStatus.OPEN);
        assertThat(event.getCreatorId()).isEqualTo(creator.getId());
        assertThat(event.getDescription()).isEqualTo("場所は未定");
        assertThat(event.getDeadlineAt()).isEqualTo(LocalDateTime.of(2026, 12, 15, 23, 59, 59));
        assertThat(service.options(event.getId()))
                .extracting(ScheduleOption::getStartAt, ScheduleOption::getEndAt, ScheduleOption::getSortOrder)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(LocalDateTime.of(2026, 12, 18, 19, 0), null, 0),
                        org.assertj.core.groups.Tuple.tuple(LocalDateTime.of(2026, 12, 19, 18, 0), LocalDateTime.of(2026, 12, 19, 20, 0), 1));
    }

    @Test
    void createReportsEachInvalidFieldAndSavesNothing() {
        ScheduleForm form = form(" ", row("2026-12-18", "19:00", "18:00"), row("2026-12-18", "", ""),
                row("2026-12-19", "19:00", ""), row("2026-12-19", "19:00", ""));
        form.setDescription("あ".repeat(ScheduleService.DESCRIPTION_MAX + 1));
        form.setDeadline("2026-12-09");
        form.setTargetType("SELECTED");

        assertThatThrownBy(() -> service.create(creator, form))
                .isInstanceOfSatisfying(ScheduleValidationException.class, e -> assertThat(e.getErrors())
                        .containsOnlyKeys("title", "description", "deadline", "targets", "options[0]", "options[1]", "options[3]")
                        .satisfies(errors -> {
                            assertThat(errors.get("title").messageKey()).isEqualTo("schedule.error.titleRequired");
                            assertThat(errors.get("deadline").messageKey()).isEqualTo("schedule.error.deadlinePast");
                            assertThat(errors.get("options[0]").messageKey()).isEqualTo("schedule.error.optionEndBeforeStart");
                            assertThat(errors.get("options[1]").messageKey()).isEqualTo("schedule.error.optionIncomplete");
                            assertThat(errors.get("options[3]").messageKey()).isEqualTo("schedule.error.optionDuplicate");
                        }));
        assertThat(eventRepository.count()).isZero();
    }

    @Test
    void optionCountMustBeOneToThirty() {
        ScheduleForm empty = form("歓迎会", new ScheduleForm.OptionRow());
        assertThatThrownBy(() -> service.create(creator, empty))
                .isInstanceOfSatisfying(ScheduleValidationException.class,
                        e -> assertThat(e.getErrors()).containsOnlyKeys("options"));

        ScheduleForm tooMany = form("歓迎会");
        for (int i = 0; i < 31; i++) {
            tooMany.getOptions().add(row("2026-12-" + (11 + i % 20), String.format("%02d:00", 8 + i / 20), ""));
        }
        assertThatThrownBy(() -> service.create(creator, tooMany))
                .isInstanceOfSatisfying(ScheduleValidationException.class,
                        e -> assertThat(e.getErrors().get("options").messageKey()).isEqualTo("schedule.error.optionTooMany"));

        tooMany.getOptions().remove(30);
        assertThat(service.create(creator, tooMany).getId()).isNotNull();
    }

    @Test
    void titleLengthIsCheckedInCharacters() {
        assertThat(service.create(creator, form("宴".repeat(100), row("2026-12-18", "19:00", ""))).getTitle()).hasSize(100);
        assertThatThrownBy(() -> service.create(creator, form("宴".repeat(101), row("2026-12-18", "19:00", ""))))
                .isInstanceOfSatisfying(ScheduleValidationException.class,
                        e -> assertThat(e.getErrors().get("title").messageKey()).isEqualTo("schedule.error.titleTooLong"));
    }

    // ------------------------------------------------------------------ 権限（T4）

    @Test
    void t4OnlySelectedMembersCreatorAndAdminCanSeeTheEvent() {
        ScheduleEvent event = selectedEvent(member);

        assertThat(service.canView(event, creator)).isTrue();
        assertThat(service.canView(event, member)).isTrue();
        assertThat(service.canView(event, admin)).isTrue();
        assertThat(service.canView(event, outsider)).isFalse();
        assertThatThrownBy(() -> service.requireViewable(event.getId(), outsider))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        ScheduleService.ListView outsiderList = service.list(outsider);
        assertThat(outsiderList.mine()).isEmpty();
        assertThat(outsiderList.toAnswer()).isEmpty();
        assertThat(outsiderList.ended()).isEmpty();
        assertThat(service.list(member).toAnswer()).extracting(row -> row.event().getId()).containsExactly(event.getId());
    }

    @Test
    void missingEventIs404() {
        assertThatThrownBy(() -> service.requireViewable(999L, admin))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
    }

    @Test
    void onlyTheCreatorCanEditAndOnlyWhileOpen() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));

        assertThatThrownBy(() -> service.requireEditable(event.getId(), admin))
                .isInstanceOfSatisfying(ScheduleAccessException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("schedule.error.editForbidden"));
        assertThatThrownBy(() -> service.update(event.getId(), member, service.toForm(event)))
                .isInstanceOf(ScheduleAccessException.class);

        event.setStatus(ScheduleStatus.DECIDED);
        eventRepository.saveAndFlush(event);
        assertThatThrownBy(() -> service.requireEditable(event.getId(), creator))
                .isInstanceOfSatisfying(ScheduleAccessException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("schedule.error.readOnly"));
    }

    // ------------------------------------------------------------------ 編集

    @Test
    void t8RemovingAnAnsweredOptionNeedsConfirmationThenDeletesItsAnswers() {
        ScheduleEvent event = service.create(creator, form("歓迎会",
                row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());
        ScheduleOption removed = options.get(0);
        ScheduleOption kept = options.get(1);
        for (User user : List.of(member, member2, member3)) {
            answer(event, user, ScheduleAnswerValue.OK, ScheduleAnswerValue.MAYBE);
        }
        ScheduleForm form = service.toForm(event);
        form.getOptions().removeIf(row -> row.getId().equals(removed.getId()));

        assertThatThrownBy(() -> service.update(event.getId(), creator, form))
                .isInstanceOfSatisfying(ScheduleConfirmationRequiredException.class, e -> {
                    assertThat(e.getOptionAnswerCount()).isEqualTo(3);
                    assertThat(e.getRemovedMemberAnswerCount()).isZero();
                });
        assertThat(service.options(event.getId())).hasSize(2);

        form.setConfirmed(true);
        service.update(event.getId(), creator, form);
        entityManager.flush();
        entityManager.clear();

        assertThat(service.options(event.getId())).extracting(ScheduleOption::getId).containsExactly(kept.getId());
        assertThat(answerRepository.countByOptionId(removed.getId())).isZero();
        assertThat(service.answerCountsByOption(event.getId())).containsOnlyKeys(kept.getId()).containsEntry(kept.getId(), 3L);
        assertThat(responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(event.getId())).hasSize(3);
        // 集計も削除後の候補日時だけになる
        ScheduleService.Summary summary = service.summary(event.getId(), creator);
        assertThat(summary.tallies()).containsOnlyKeys(kept.getId());
        assertThat(summary.tallies().get(kept.getId())).isEqualTo(new ScheduleBestOption.Tally(kept.getId(), 0, 3, 0));
        assertThat(summary.respondents()).allSatisfy(r -> assertThat(r.answers()).containsOnlyKeys(kept.getId()));
    }

    @Test
    void removingAnUnansweredOptionNeedsNoConfirmation() {
        ScheduleEvent event = service.create(creator, form("歓迎会",
                row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", "")));
        ScheduleForm form = service.toForm(event);
        form.getOptions().remove(0);

        service.update(event.getId(), creator, form);

        assertThat(service.options(event.getId())).hasSize(1);
    }

    @Test
    void removingAMemberWhoAnsweredNeedsConfirmationAndKeepsTheCreatorsAnswer() {
        ScheduleEvent event = selectedEvent(member, member2);
        answer(event, member, ScheduleAnswerValue.OK);
        answer(event, member2, ScheduleAnswerValue.NO);
        answer(event, creator, ScheduleAnswerValue.OK);
        ScheduleForm form = service.toForm(event);
        form.setTargetUserIds(new ArrayList<>(List.of(member.getId())));

        assertThatThrownBy(() -> service.update(event.getId(), creator, form))
                .isInstanceOfSatisfying(ScheduleConfirmationRequiredException.class,
                        e -> assertThat(e.getRemovedMemberAnswerCount()).isEqualTo(1));

        form.setConfirmed(true);
        service.update(event.getId(), creator, form);
        entityManager.flush();
        entityManager.clear();

        assertThat(responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(event.getId()))
                .extracting(ScheduleResponse::getUserId).containsExactlyInAnyOrder(member.getId(), creator.getId());
        assertThat(targetRepository.findByEventId(event.getId())).extracting(t -> t.getUserId()).containsExactly(member.getId());
    }

    @Test
    void addingAnOptionKeepsExistingOnesAndTheirAnswers() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        answer(event, member, ScheduleAnswerValue.OK);
        ScheduleForm form = service.toForm(event);
        form.getOptions().add(row("2026-12-17", "19:00", "21:00"));

        service.update(event.getId(), creator, form);

        assertThat(service.options(event.getId())).extracting(option -> option.getStartAt().getDayOfMonth())
                .containsExactly(17, 18);
        assertThat(answerRepository.findAll()).hasSize(1);
    }

    @Test
    void anUnchangedPastDeadlineCanBeKeptButANewPastDeadlineCannot() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        event.setDeadlineAt(LocalDateTime.of(2026, 12, 1, 23, 59, 59));
        eventRepository.saveAndFlush(event);
        ScheduleForm form = service.toForm(event);
        form.setTitle("歓迎会（変更）");

        service.update(event.getId(), creator, form);

        form.setDeadline("2026-12-02");
        assertThatThrownBy(() -> service.update(event.getId(), creator, form))
                .isInstanceOfSatisfying(ScheduleValidationException.class,
                        e -> assertThat(e.getErrors()).containsOnlyKeys("deadline"));
        form.setDeadline("2026-12-20");
        assertThat(service.update(event.getId(), creator, form).getDeadlineAt())
                .isEqualTo(LocalDateTime.of(2026, 12, 20, 23, 59, 59));
    }

    // ------------------------------------------------------------------ 未回答件数

    @Test
    void pendingCountsUnansweredOpenEventsBeforeTheDeadline() {
        ScheduleEvent forAll = service.create(creator, form("全員", row("2026-12-18", "19:00", "")));
        ScheduleEvent selected = selectedEvent(member2);

        assertThat(service.pendingCount(member)).isEqualTo(1);
        assertThat(service.pendingCount(member2)).isEqualTo(2);
        assertThat(service.pendingCount(creator)).isEqualTo(1);   // 全員向けは作成者も参加対象。指定の方は対象外

        answer(forAll, member, ScheduleAnswerValue.OK);
        assertThat(service.pendingCount(member)).isZero();

        // T9 の前提：候補日時が増えると、回答済みの人も未回答に戻る
        ScheduleForm form = service.toForm(forAll);
        form.getOptions().add(row("2026-12-19", "19:00", ""));
        service.update(forAll.getId(), creator, form);
        assertThat(service.pendingCount(member)).isEqualTo(1);

        selected.setDeadlineAt(LocalDateTime.of(2026, 12, 9, 23, 59, 59));
        eventRepository.saveAndFlush(selected);
        assertThat(service.pendingCount(member2)).isEqualTo(1);
    }

    @Test
    void listSplitsEventsIntoTabsAndCountsOnlyMembers() {
        ScheduleEvent mine = selectedEvent(member, member2);
        answer(mine, member, ScheduleAnswerValue.OK);
        answer(mine, creator, ScheduleAnswerValue.OK);   // 作成者は対象外なので数えない
        ScheduleEvent decided = service.create(member, form("終わった会", row("2026-12-18", "19:00", "")));
        decided.setStatus(ScheduleStatus.DECIDED);
        eventRepository.saveAndFlush(decided);

        ScheduleService.ListView view = service.list(creator);

        assertThat(view.mine()).singleElement().satisfies(row -> {
            assertThat(row.answeredCount()).isEqualTo(1);
            assertThat(row.expectedCount()).isEqualTo(2);
            assertThat(row.needsMyAnswer()).isFalse();
        });
        assertThat(view.ended()).extracting(row -> row.event().getId()).containsExactly(decided.getId());
        assertThat(view.toAnswer()).isEmpty();
    }

    // ------------------------------------------------------------------ 回答・集計

    @Test
    void submitAnswerCreatesThenOverwritesOwnResponse() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());

        service.submitAnswer(event.getId(), member, answers(options, "OK", "NO"), "19 時以降なら");
        service.submitAnswer(event.getId(), member, answers(options, "MAYBE", "OK"), " ");
        entityManager.flush();
        entityManager.clear();

        ScheduleResponse response = service.myResponse(event.getId(), member);
        assertThat(responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(event.getId())).hasSize(1);
        assertThat(response.getComment()).isNull();
        assertThat(service.answersOf(response)).containsExactlyInAnyOrderEntriesOf(Map.of(
                options.get(0).getId(), ScheduleAnswerValue.MAYBE, options.get(1).getId(), ScheduleAnswerValue.OK));
    }

    @Test
    void everyOptionNeedsAnAnswerAndCommentIsLimited() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());
        Map<Long, String> partial = new HashMap<>();
        partial.put(options.get(0).getId(), "OK");
        partial.put(options.get(1).getId(), "YES");   // 不正な値は未選択と同じ
        partial.put(999L, "OK");                       // 他のイベントの候補日時は無視

        assertThatThrownBy(() -> service.submitAnswer(event.getId(), member, partial, "あ".repeat(201)))
                .isInstanceOfSatisfying(ScheduleValidationException.class, e -> assertThat(e.getErrors())
                        .containsOnlyKeys("answer_" + options.get(1).getId(), "comment"));
        assertThat(service.myResponse(event.getId(), member)).isNull();
        service.submitAnswer(event.getId(), member, answers(options, "OK", "NO"), "あ".repeat(200));
    }

    @Test
    void t5MembersCannotChangeOrDeleteSomeoneElsesAnswer() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());
        ScheduleResponse membersResponse = service.submitAnswer(event.getId(), member, answers(options, "OK"), "参加します");

        // 他人が回答しても、自分の回答が作られるだけで member の回答は変わらない
        service.submitAnswer(event.getId(), member2, answers(options, "NO"), null);
        assertThatThrownBy(() -> service.deleteResponse(event.getId(), membersResponse.getId(), member2))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        assertThatThrownBy(() -> service.deleteResponse(event.getId(), membersResponse.getId(), admin))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        entityManager.flush();
        entityManager.clear();

        ScheduleResponse unchanged = service.myResponse(event.getId(), member);
        assertThat(unchanged.getComment()).isEqualTo("参加します");
        assertThat(service.answersOf(unchanged)).containsEntry(options.get(0).getId(), ScheduleAnswerValue.OK);

        // 参加対象外の人は回答できない
        ScheduleEvent selected = selectedEvent(member);
        assertThatThrownBy(() -> service.submitAnswer(selected.getId(), outsider,
                answers(service.options(selected.getId()), "OK"), null))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        // ADMIN も参加対象でなければ回答できない（見ることはできる）
        assertThatThrownBy(() -> service.requireAnswerable(selected.getId(), admin))
                .isInstanceOf(ScheduleAccessException.class);
    }

    @Test
    void creatorCanDeleteAResponseWhileOpen() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        ScheduleResponse response = service.submitAnswer(event.getId(), member,
                answers(service.options(event.getId()), "OK"), null);

        service.deleteResponse(event.getId(), response.getId(), creator);
        entityManager.flush();
        entityManager.clear();

        assertThat(service.myResponse(event.getId(), member)).isNull();
        assertThat(answerRepository.findByResponseId(response.getId())).isEmpty();
        assertThatThrownBy(() -> service.deleteResponse(event.getId(), response.getId(), creator))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
    }

    @Test
    void t9AnOptionAddedAfterAnsweringShowsAsUnanswered() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        service.submitAnswer(event.getId(), member, answers(service.options(event.getId()), "OK"), null);
        ScheduleForm form = service.toForm(event);
        form.getOptions().add(row("2026-12-19", "19:00", ""));
        service.update(event.getId(), creator, form);
        entityManager.flush();
        entityManager.clear();

        ScheduleService.Summary summary = service.summary(event.getId(), member);
        ScheduleOption added = summary.options().get(1);
        ScheduleService.Respondent respondent = summary.respondents().get(0);

        assertThat(respondent.missing(added.getId())).isTrue();
        assertThat(respondent.missing(summary.options().get(0).getId())).isFalse();
        assertThat(summary.mineIncomplete()).isTrue();
        assertThat(summary.tallies().get(added.getId()).answered()).isZero();
    }

    @Test
    void t10AnswersAreRejectedAfterTheDeadlineUntilItIsExtended() {
        ScheduleForm form = form("歓迎会", row("2026-12-18", "19:00", ""));
        form.setDeadline("2026-12-10");
        ScheduleEvent event = service.create(creator, form);
        event.setDeadlineAt(LocalDateTime.of(2026, 12, 9, 23, 59, 59));   // 締切が過ぎた状態
        eventRepository.saveAndFlush(event);
        Map<Long, String> ok = answers(service.options(event.getId()), "OK");

        assertThatThrownBy(() -> service.submitAnswer(event.getId(), member, ok, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("schedule.error.deadlinePassed"));
        assertThat(service.summary(event.getId(), member).accepting()).isFalse();

        ScheduleForm extend = service.toForm(event);
        extend.setDeadline("2026-12-12");
        service.update(event.getId(), creator, extend);

        assertThat(service.submitAnswer(event.getId(), member, ok, null).getId()).isNotNull();
    }

    @Test
    void t11DecidedEventRejectsAnswersAndShowsTheDecidedOption() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());
        service.submitAnswer(event.getId(), member, answers(options, "OK", "MAYBE"), null);
        event.setStatus(ScheduleStatus.DECIDED);
        event.setDecidedOptionId(options.get(1).getId());
        eventRepository.saveAndFlush(event);

        for (User user : List.of(member, member2)) {
            assertThatThrownBy(() -> service.submitAnswer(event.getId(), user, answers(options, "NO", "NO"), null))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.getMessageKey()).isEqualTo("schedule.error.answerClosed"));
        }
        ScheduleService.Summary summary = service.summary(event.getId(), member);
        assertThat(summary.decidedOption().getId()).isEqualTo(options.get(1).getId());
        assertThat(summary.accepting()).isFalse();
        assertThat(summary.canEdit()).isFalse();
        assertThat(summary.canManageResponses()).isFalse();
        assertThat(service.answersOf(service.myResponse(event.getId(), member)))
                .containsEntry(options.get(0).getId(), ScheduleAnswerValue.OK);
    }

    @Test
    void summaryCountsMembersHighlightsBestAndListsWhoHasNotAnswered() {
        ScheduleEvent event = selectedEvent(member, member2, member3);
        ScheduleForm form = service.toForm(event);
        form.getOptions().add(row("2026-12-19", "19:00", ""));
        service.update(event.getId(), creator, form);
        List<ScheduleOption> options = service.options(event.getId());
        service.submitAnswer(event.getId(), member, answers(options, "OK", "MAYBE"), "遅れます");
        service.submitAnswer(event.getId(), creator, answers(options, "OK", "NO"), null);   // 作成者は対象外
        entityManager.flush();
        entityManager.clear();

        ScheduleService.Summary summary = service.summary(event.getId(), creator);

        assertThat(summary.answeredCount()).isEqualTo(1);
        assertThat(summary.expectedCount()).isEqualTo(3);
        assertThat(summary.notAnsweredNames()).containsExactlyInAnyOrder("member2", "member3");
        assertThat(summary.respondents()).extracting(ScheduleService.Respondent::name).containsExactly("member", "creator");
        assertThat(summary.respondents().get(1).me()).isTrue();
        assertThat(summary.bestOptionIds()).containsExactly(options.get(0).getId());
        assertThat(summary.canEdit()).isTrue();
        assertThat(summary.canManageResponses()).isTrue();
        assertThat(service.summary(event.getId(), member).canManageResponses()).isFalse();
    }

    // ------------------------------------------------------------------ 確定・終了・削除

    @Test
    void creatorOrAdminDecidesAnOptionOfTheEventOnce() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", "")));
        ScheduleEvent other = service.create(member, form("別の会", row("2026-12-20", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());
        Long otherOption = service.options(other.getId()).get(0).getId();

        assertThatThrownBy(() -> service.decide(event.getId(), options.get(0).getId(), member))
                .isInstanceOfSatisfying(ScheduleAccessException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("schedule.error.manageForbidden"));
        assertThatThrownBy(() -> service.decide(event.getId(), otherOption, creator))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("schedule.error.optionNotFound"));
        assertThatThrownBy(() -> service.decide(event.getId(), null, creator)).isInstanceOf(BusinessException.class);

        ScheduleEvent decided = service.decide(event.getId(), options.get(1).getId(), creator);
        assertThat(decided.getStatus()).isEqualTo(ScheduleStatus.DECIDED);
        assertThat(decided.getDecidedOptionId()).isEqualTo(options.get(1).getId());
        // 確定後はもう一度確定・終了できない（すべて閲覧のみ）
        assertThatThrownBy(() -> service.decide(event.getId(), options.get(0).getId(), creator))
                .isInstanceOfSatisfying(ScheduleAccessException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("schedule.error.readOnly"));
        assertThatThrownBy(() -> service.close(event.getId(), creator)).isInstanceOf(ScheduleAccessException.class);

        // ADMIN は他人のイベントも確定できる
        assertThat(service.decide(other.getId(), otherOption, admin).getStatus()).isEqualTo(ScheduleStatus.DECIDED);
    }

    @Test
    void closeEndsTheEventWithoutADecidedOption() {
        ScheduleEvent event = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        assertThatThrownBy(() -> service.close(event.getId(), member)).isInstanceOf(ScheduleAccessException.class);

        ScheduleEvent closed = service.close(event.getId(), creator);

        assertThat(closed.getStatus()).isEqualTo(ScheduleStatus.CLOSED);
        assertThat(closed.getDecidedOptionId()).isNull();
        assertThat(service.list(creator).ended()).extracting(r -> r.event().getId()).containsExactly(event.getId());
        assertThatThrownBy(() -> service.submitAnswer(event.getId(), member,
                answers(service.options(event.getId()), "OK"), null)).isInstanceOf(BusinessException.class);
    }

    @Test
    void deleteRemovesTheEventAndAllItsRowsOnly() {
        ScheduleEvent event = selectedEvent(member, member2);
        ScheduleEvent other = service.create(member, form("別の会", row("2026-12-20", "19:00", "")));
        service.submitAnswer(event.getId(), member, answers(service.options(event.getId()), "OK"), "参加");
        service.submitAnswer(other.getId(), member, answers(service.options(other.getId()), "NO"), null);
        service.decide(event.getId(), service.options(event.getId()).get(0).getId(), creator);

        assertThatThrownBy(() -> service.delete(event.getId(), member))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        service.delete(event.getId(), creator);   // 確定後でも削除できる
        entityManager.flush();
        entityManager.clear();

        assertThat(eventRepository.findById(event.getId())).isEmpty();
        assertThat(optionRepository.findByEventIdOrderBySortOrderAscIdAsc(event.getId())).isEmpty();
        assertThat(targetRepository.findByEventId(event.getId())).isEmpty();
        assertThat(responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(event.getId())).isEmpty();
        assertThat(answerRepository.findAll()).hasSize(1);   // 別のイベントの回答だけ残る
        assertThatThrownBy(() -> service.requireViewable(event.getId(), creator))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(404));

        service.delete(other.getId(), admin);   // ADMIN は他人のイベントも削除できる
        assertThat(eventRepository.count()).isZero();
    }

    @Test
    void defaultDecideOptionIsTheEarliestBestOne() {
        ScheduleEvent event = service.create(creator, form("歓迎会",
                row("2026-12-18", "19:00", ""), row("2026-12-19", "19:00", ""), row("2026-12-20", "19:00", "")));
        List<ScheduleOption> options = service.options(event.getId());
        assertThat(service.summary(event.getId(), creator).defaultDecideOptionId()).isEqualTo(options.get(0).getId());

        service.submitAnswer(event.getId(), member, answers(options, "NO", "OK", "OK"), null);

        ScheduleService.Summary summary = service.summary(event.getId(), creator);
        assertThat(summary.bestOptionIds()).containsExactlyInAnyOrder(options.get(1).getId(), options.get(2).getId());
        assertThat(summary.defaultDecideOptionId()).isEqualTo(options.get(1).getId());
        assertThat(summary.canManage()).isTrue();
        assertThat(service.summary(event.getId(), admin).canManage()).isTrue();
        assertThat(service.summary(event.getId(), member).canManage()).isFalse();
    }

    // ------------------------------------------------------------------ ゲスト

    @Test
    void guestLinkIsOffByDefaultAndTokenIsLongRandom() {
        ScheduleEvent off = service.create(creator, form("歓迎会", row("2026-12-18", "19:00", "")));
        assertThat(off.isGuestEnabled()).isFalse();
        assertThat(off.getGuestToken()).isNull();

        ScheduleForm form = form("歓迎会", row("2026-12-18", "19:00", ""));
        form.setGuestEnabled(true);
        ScheduleEvent on = service.create(creator, form);
        ScheduleEvent another = service.create(creator, form);

        // 256 ビットの乱数を Base64URL にした 43 文字。イベントごとに違う
        assertThat(on.getGuestToken()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(another.getGuestToken()).isNotEqualTo(on.getGuestToken());
        assertThat(service.requireGuestEvent(on.getGuestToken()).getId()).isEqualTo(on.getId());
    }

    @Test
    void t6DisabledOrRegeneratedLinksAreInvalidAndTheNewLinkWorks() {
        ScheduleForm form = form("歓迎会", row("2026-12-18", "19:00", ""));
        form.setGuestEnabled(true);
        ScheduleEvent event = service.create(creator, form);
        String original = event.getGuestToken();

        // 無効にすると、リンクは使えない
        ScheduleForm off = service.toForm(event);
        off.setGuestEnabled(false);
        service.update(event.getId(), creator, off);
        assertGuestLinkInvalid(original);

        // もう一度有効にすると、同じリンクが使える
        ScheduleForm on = service.toForm(event);
        on.setGuestEnabled(true);
        service.update(event.getId(), creator, on);
        assertThat(service.requireGuestEvent(original).getId()).isEqualTo(event.getId());

        // 作り直すと、古いリンクは無効、新しいリンクは使える
        assertThatThrownBy(() -> service.regenerateGuestToken(event.getId(), member)).isInstanceOf(ScheduleAccessException.class);
        String regenerated = service.regenerateGuestToken(event.getId(), creator).getGuestToken();
        assertThat(regenerated).isNotEqualTo(original);
        assertGuestLinkInvalid(original);
        assertThat(service.requireGuestEvent(regenerated).getId()).isEqualTo(event.getId());
        assertThat(service.submitGuestAnswer(regenerated, "佐藤", answers(service.options(event.getId()), "OK"), null))
                .extracting(ScheduleResponse::getGuestName).isEqualTo("佐藤");
        assertThatThrownBy(() -> service.submitGuestAnswer(original, "鈴木",
                answers(service.options(event.getId()), "OK"), null)).isInstanceOf(ScheduleAccessException.class);
        assertGuestLinkInvalid(null);
        assertGuestLinkInvalid("x".repeat(43));
    }

    @Test
    void t7SecondGuestWithTheSameNameIsRejected() {
        ScheduleEvent event = guestEvent();
        ScheduleEvent other = guestEvent();
        Map<Long, String> ok = answers(service.options(event.getId()), "OK");

        ScheduleResponse first = service.submitGuestAnswer(event.getGuestToken(), " 山田 ", ok, null);

        assertThat(first.getGuestName()).isEqualTo("山田");
        assertThat(first.getUserId()).isNull();
        assertThat(first.getGuestEditToken()).hasSize(43);
        assertThatThrownBy(() -> service.submitGuestAnswer(event.getGuestToken(), "山田", ok, null))
                .isInstanceOfSatisfying(ScheduleValidationException.class, e -> assertThat(e.getErrors().get("guestName").messageKey())
                        .isEqualTo("schedule.error.guestNameTaken"));
        // 別のイベントなら同じ名前でもよい
        service.submitGuestAnswer(other.getGuestToken(), "山田", answers(service.options(other.getId()), "NO"), null);
        assertThat(responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(event.getId())).hasSize(1);
    }

    @Test
    void guestNameIsRequiredAndLimitedAndErrorsAreReportedTogether() {
        ScheduleEvent event = guestEvent();

        assertThatThrownBy(() -> service.submitGuestAnswer(event.getGuestToken(), " ", Map.of(), "あ".repeat(201)))
                .isInstanceOfSatisfying(ScheduleValidationException.class, e -> assertThat(e.getErrors()).containsOnlyKeys(
                        "guestName", "answer_" + service.options(event.getId()).get(0).getId(), "comment"));
        assertThatThrownBy(() -> service.submitGuestAnswer(event.getGuestToken(), "名".repeat(31),
                answers(service.options(event.getId()), "OK"), null))
                .isInstanceOfSatisfying(ScheduleValidationException.class, e -> assertThat(e.getErrors().get("guestName").messageKey())
                        .isEqualTo("schedule.error.guestNameTooLong"));
        assertThat(service.submitGuestAnswer(event.getGuestToken(), "名".repeat(30),
                answers(service.options(event.getId()), "OK"), null).getId()).isNotNull();
    }

    @Test
    void guestUpdatesOnlyTheirOwnAnswerWithTheEditToken() {
        ScheduleEvent event = guestEvent();
        List<ScheduleOption> options = service.options(event.getId());
        ScheduleResponse yamada = service.submitGuestAnswer(event.getGuestToken(), "山田", answers(options, "OK"), null);
        ScheduleResponse sato = service.submitGuestAnswer(event.getGuestToken(), "佐藤", answers(options, "OK"), null);

        service.updateGuestAnswer(yamada.getGuestEditToken(), answers(options, "NO"), "やっぱり無理");
        entityManager.flush();
        entityManager.clear();

        assertThat(service.answersOf(responseRepository.findById(yamada.getId()).orElseThrow()))
                .containsEntry(options.get(0).getId(), ScheduleAnswerValue.NO);
        assertThat(service.answersOf(responseRepository.findById(sato.getId()).orElseThrow()))
                .containsEntry(options.get(0).getId(), ScheduleAnswerValue.OK);
        // 修正用トークンは、そのイベントのものだけ有効
        ScheduleEvent other = guestEvent();
        assertThat(service.guestResponseFor(event, yamada.getGuestEditToken()).getId()).isEqualTo(yamada.getId());
        assertThat(service.guestResponseFor(other, yamada.getGuestEditToken())).isNull();
        assertThat(service.guestResponseFor(event, null)).isNull();
        // ゲストの集計では自分の列だけ「自分」。確定・管理はできない
        ScheduleService.Summary summary = service.guestSummary(event, responseRepository.findById(yamada.getId()).orElseThrow());
        assertThat(summary.respondents()).extracting(ScheduleService.Respondent::me).containsExactly(true, false);
        assertThat(summary.canManage()).isFalse();
        assertThat(summary.canEdit()).isFalse();
        assertThat(summary.canAnswer()).isFalse();
    }

    @Test
    void guestsCannotAnswerClosedEventsOrUseLinksAfterGuestAccessIsTurnedOff() {
        ScheduleEvent event = guestEvent();
        List<ScheduleOption> options = service.options(event.getId());
        ScheduleResponse guest = service.submitGuestAnswer(event.getGuestToken(), "山田", answers(options, "OK"), null);

        // T11（ゲスト）：確定後は回答も修正もできない
        service.decide(event.getId(), options.get(0).getId(), creator);
        assertThatThrownBy(() -> service.submitGuestAnswer(event.getGuestToken(), "佐藤", answers(options, "OK"), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("schedule.error.answerClosed"));
        assertThatThrownBy(() -> service.updateGuestAnswer(guest.getGuestEditToken(), answers(options, "NO"), null))
                .isInstanceOf(BusinessException.class);

        // ゲスト用リンクを無効にすると、修正用リンクも使えない
        ScheduleEvent open = guestEvent();
        ScheduleResponse other = service.submitGuestAnswer(open.getGuestToken(), "鈴木",
                answers(service.options(open.getId()), "OK"), null);
        ScheduleForm off = service.toForm(open);
        off.setGuestEnabled(false);
        service.update(open.getId(), creator, off);
        assertThatThrownBy(() -> service.requireGuestResponse(other.getGuestEditToken()))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
    }

    @Test
    void guestAnswersAppearInTalliesButNotInMemberCounts() {
        ScheduleEvent event = guestEvent();
        List<ScheduleOption> options = service.options(event.getId());
        service.submitGuestAnswer(event.getGuestToken(), "山田", answers(options, "OK"), null);
        service.submitAnswer(event.getId(), member, answers(options, "MAYBE"), null);
        entityManager.flush();
        entityManager.clear();

        ScheduleService.Summary summary = service.summary(event.getId(), creator);

        assertThat(summary.tallies().get(options.get(0).getId())).isEqualTo(new ScheduleBestOption.Tally(options.get(0).getId(), 1, 1, 0));
        assertThat(summary.answeredCount()).isEqualTo(1);
        assertThat(summary.respondents()).extracting(ScheduleService.Respondent::guest).containsExactly(true, false);
    }

    private ScheduleEvent guestEvent() {
        ScheduleForm form = form("ゲスト歓迎", row("2026-12-18", "19:00", ""));
        form.setGuestEnabled(true);
        return service.create(creator, form);
    }

    private void assertGuestLinkInvalid(String token) {
        assertThatThrownBy(() -> service.requireGuestEvent(token))
                .isInstanceOfSatisfying(ScheduleAccessException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessage()).isEqualTo("schedule.guest.invalid");
                });
    }

    // ------------------------------------------------------------------ ヘルパー

    /** 候補日時の順に OK / MAYBE / NO を並べた回答 */
    private static Map<Long, String> answers(List<ScheduleOption> options, String... values) {
        Map<Long, String> answers = new HashMap<>();
        for (int i = 0; i < values.length; i++) {
            answers.put(options.get(i).getId(), values[i]);
        }
        return answers;
    }

    private ScheduleEvent selectedEvent(User... members) {
        ScheduleForm form = form("指定メンバー", row("2026-12-18", "19:00", ""));
        form.setTargetType("SELECTED");
        for (User user : members) {
            form.getTargetUserIds().add(user.getId());
        }
        ScheduleEvent event = service.create(creator, form);
        assertThat(event.getTargetType()).isEqualTo(ScheduleTargetType.SELECTED);
        return event;
    }

    /** 候補日時の順に回答する */
    private void answer(ScheduleEvent event, User user, ScheduleAnswerValue... values) {
        ScheduleResponse response = new ScheduleResponse();
        response.setEventId(event.getId());
        response.setUserId(user.getId());
        response = responseRepository.save(response);
        List<ScheduleOption> options = service.options(event.getId());
        for (int i = 0; i < values.length; i++) {
            answerRepository.save(new ScheduleAnswer(response.getId(), options.get(i).getId(), values[i]));
        }
        entityManager.flush();
    }

    private User user(String username, String role) {
        User user = new User(username, "x", username, "EMP-" + username);
        user.setRole(role);
        user.setDepartment("開発部");
        return userRepository.save(user);
    }

    private static ScheduleForm form(String title, ScheduleForm.OptionRow... rows) {
        ScheduleForm form = new ScheduleForm();
        form.setTitle(title);
        form.setOptions(new ArrayList<>(List.of(rows)));
        return form;
    }

    private static ScheduleForm.OptionRow row(String date, String start, String end) {
        return new ScheduleForm.OptionRow(null, date, start, end);
    }
}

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
import java.util.List;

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

    // ------------------------------------------------------------------ ヘルパー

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

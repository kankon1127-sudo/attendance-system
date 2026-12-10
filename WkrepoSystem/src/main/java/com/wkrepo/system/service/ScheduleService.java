package com.wkrepo.system.service;

import com.wkrepo.system.dto.ScheduleForm;
import com.wkrepo.system.entity.ScheduleAnswer;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleOption;
import com.wkrepo.system.entity.ScheduleResponse;
import com.wkrepo.system.entity.ScheduleTarget;
import com.wkrepo.system.entity.User;
import com.wkrepo.system.enums.ScheduleAnswerValue;
import com.wkrepo.system.enums.ScheduleStatus;
import com.wkrepo.system.exception.BusinessException;
import com.wkrepo.system.enums.ScheduleTargetType;
import com.wkrepo.system.exception.ScheduleAccessException;
import com.wkrepo.system.exception.ScheduleConfirmationRequiredException;
import com.wkrepo.system.exception.ScheduleValidationException;
import com.wkrepo.system.exception.ScheduleValidationException.FieldError;
import com.wkrepo.system.repository.ScheduleAnswerRepository;
import com.wkrepo.system.repository.ScheduleEventRepository;
import com.wkrepo.system.repository.ScheduleOptionRepository;
import com.wkrepo.system.repository.ScheduleResponseRepository;
import com.wkrepo.system.repository.ScheduleTargetRepository;
import com.wkrepo.system.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 日程調整（候補日時を出し、○△× で回答してもらい、日時を確定する）。勤怠のテーブルとは独立している。
 * <ul>
 *   <li>参加対象：全社員（在職中）または指定メンバー。作成者は対象外でも回答できるが、回答すべき人数には数えない</li>
 *   <li>見られる人：作成者・参加対象・ADMIN。編集できるのは作成者だけ（受付中のときのみ）</li>
 *   <li>日時は日本時間（Asia/Tokyo）で扱う。締切は締切日の 23:59:59</li>
 * </ul>
 */
@Service
public class ScheduleService {

    public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");
    public static final int TITLE_MAX = 100;
    public static final int DESCRIPTION_MAX = 1000;
    public static final int MAX_OPTIONS = 30;
    public static final int COMMENT_MAX = 200;
    private static final LocalTime DEADLINE_TIME = LocalTime.of(23, 59, 59);

    private final ScheduleEventRepository eventRepository;
    private final ScheduleOptionRepository optionRepository;
    private final ScheduleTargetRepository targetRepository;
    private final ScheduleResponseRepository responseRepository;
    private final ScheduleAnswerRepository answerRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    @Autowired
    public ScheduleService(ScheduleEventRepository eventRepository, ScheduleOptionRepository optionRepository,
                           ScheduleTargetRepository targetRepository, ScheduleResponseRepository responseRepository,
                           ScheduleAnswerRepository answerRepository, UserRepository userRepository) {
        this(eventRepository, optionRepository, targetRepository, responseRepository, answerRepository, userRepository,
                Clock.system(ZONE));
    }

    ScheduleService(ScheduleEventRepository eventRepository, ScheduleOptionRepository optionRepository,
                    ScheduleTargetRepository targetRepository, ScheduleResponseRepository responseRepository,
                    ScheduleAnswerRepository answerRepository, UserRepository userRepository, Clock clock) {
        this.eventRepository = eventRepository;
        this.optionRepository = optionRepository;
        this.targetRepository = targetRepository;
        this.responseRepository = responseRepository;
        this.answerRepository = answerRepository;
        this.userRepository = userRepository;
        this.clock = clock.withZone(ZONE);
    }

    /** 日本時間の現在日時 */
    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    // ------------------------------------------------------------------ 取得・権限

    public ScheduleEvent get(Long id) {
        return id == null ? null : eventRepository.findById(id).orElse(null);
    }

    public static boolean isAdmin(User user) {
        return user != null && "ADMIN".equals(user.getRole());
    }

    public static boolean isCreator(ScheduleEvent event, User user) {
        return user != null && Objects.equals(event.getCreatorId(), user.getId());
    }

    /** 参加対象（回答すべき人）か。全社員向けなら在職中の全員、指定なら指定メンバー */
    public boolean isMember(ScheduleEvent event, User user) {
        if (user == null || user.getId() == null || "INACTIVE".equals(user.getStatus())) {
            return false;
        }
        return event.getTargetType() == ScheduleTargetType.ALL
                || targetRepository.existsByEventIdAndUserId(event.getId(), user.getId());
    }

    public boolean canView(ScheduleEvent event, User user) {
        return isCreator(event, user) || isAdmin(user) || isMember(event, user);
    }

    /** 見られるイベントを返す。ない → 404、見られない → 403 */
    public ScheduleEvent requireViewable(Long id, User user) {
        ScheduleEvent event = get(id);
        if (event == null) {
            throw ScheduleAccessException.notFound();
        }
        if (!canView(event, user)) {
            throw ScheduleAccessException.forbidden("schedule.error.viewForbidden");
        }
        return event;
    }

    /** 編集できるイベントを返す。作成者以外（ADMIN を含む）・確定済み・終了済みは 403 */
    public ScheduleEvent requireEditable(Long id, User user) {
        ScheduleEvent event = requireViewable(id, user);
        if (!isCreator(event, user)) {
            throw ScheduleAccessException.forbidden("schedule.error.editForbidden");
        }
        if (!event.isOpen()) {
            throw ScheduleAccessException.forbidden("schedule.error.readOnly");
        }
        return event;
    }

    public boolean isPastDeadline(ScheduleEvent event) {
        return event.getDeadlineAt() != null && now().isAfter(event.getDeadlineAt());
    }

    public List<ScheduleOption> options(Long eventId) {
        return optionRepository.findByEventIdOrderBySortOrderAscIdAsc(eventId);
    }

    /** 候補日時ごとの回答人数（編集画面で「N 人回答済み」を出す） */
    public Map<Long, Long> answerCountsByOption(Long eventId) {
        List<Long> responseIds = responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(eventId).stream()
                .map(ScheduleResponse::getId).toList();
        if (responseIds.isEmpty()) {
            return Map.of();
        }
        return answerRepository.findByResponseIdIn(responseIds).stream()
                .collect(Collectors.groupingBy(ScheduleAnswer::getOptionId, Collectors.counting()));
    }

    // ------------------------------------------------------------------ 一覧

    /** 一覧の 1 行 */
    public record ListRow(ScheduleEvent event, String creatorName, int answeredCount, int expectedCount,
                          boolean member, boolean answeredByMe, boolean needsMyAnswer, boolean pastDeadline) {
    }

    /** 一覧の 3 つのタブ：自分が作成（受付中）・回答する（受付中）・終了（確定済み・終了） */
    public record ListView(List<ListRow> mine, List<ListRow> toAnswer, List<ListRow> ended) {

        public long pendingCount() {
            return mine.stream().filter(ListRow::needsMyAnswer).count()
                    + toAnswer.stream().filter(ListRow::needsMyAnswer).count();
        }
    }

    @Transactional(readOnly = true)
    public ListView list(User user) {
        List<ScheduleEvent> events = isAdmin(user)
                ? eventRepository.findAllByOrderByCreatedAtDescIdDesc()
                : eventRepository.findVisibleTo(user.getId(), ScheduleTargetType.ALL);
        List<ListRow> rows = rows(events, user);
        Comparator<ListRow> toAnswerOrder = Comparator.comparing((ListRow row) -> !row.needsMyAnswer())
                .thenComparing(row -> row.event().getDeadlineAt(), Comparator.nullsLast(Comparator.naturalOrder()));
        return new ListView(
                rows.stream().filter(row -> row.event().isOpen() && isCreator(row.event(), user)).toList(),
                rows.stream().filter(row -> row.event().isOpen() && !isCreator(row.event(), user))
                        .sorted(toAnswerOrder).toList(),
                rows.stream().filter(row -> !row.event().isOpen())
                        .sorted(Comparator.comparing((ListRow row) -> row.event().getUpdatedAt(),
                                Comparator.nullsLast(Comparator.reverseOrder())))
                        .toList());
    }

    /** メニューのバッジ：締切前の受付中イベントで、自分が参加対象なのに未回答（追加された候補日時が未回答も含む）の件数 */
    @Transactional(readOnly = true)
    public long pendingCount(User user) {
        if (user == null || user.getId() == null) {
            return 0;
        }
        List<ScheduleEvent> open = eventRepository.findVisibleTo(user.getId(), ScheduleTargetType.ALL).stream()
                .filter(ScheduleEvent::isOpen)
                .filter(event -> !isPastDeadline(event))
                .toList();
        return rows(open, user).stream().filter(ListRow::needsMyAnswer).count();
    }

    private List<ListRow> rows(List<ScheduleEvent> events, User user) {
        if (events.isEmpty()) {
            return List.of();
        }
        List<Long> eventIds = events.stream().map(ScheduleEvent::getId).toList();
        Map<Long, User> users = userRepository.findAll().stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Set<Long> activeIds = activeIds(users.values());
        Map<Long, Set<Long>> targets = targetRepository.findByEventIdIn(eventIds).stream()
                .collect(Collectors.groupingBy(ScheduleTarget::getEventId,
                        Collectors.mapping(ScheduleTarget::getUserId, Collectors.toSet())));
        Map<Long, Set<Long>> optionIds = optionRepository.findByEventIdIn(eventIds).stream()
                .collect(Collectors.groupingBy(ScheduleOption::getEventId,
                        Collectors.mapping(ScheduleOption::getId, Collectors.toSet())));
        Map<Long, List<ScheduleResponse>> responses = responseRepository.findByEventIdIn(eventIds).stream()
                .collect(Collectors.groupingBy(ScheduleResponse::getEventId));
        List<Long> myResponseIds = responses.values().stream().flatMap(List::stream)
                .filter(response -> Objects.equals(response.getUserId(), user.getId()))
                .map(ScheduleResponse::getId).toList();
        Map<Long, Set<Long>> myAnsweredOptions = myResponseIds.isEmpty() ? Map.of()
                : answerRepository.findByResponseIdIn(myResponseIds).stream()
                .collect(Collectors.groupingBy(ScheduleAnswer::getResponseId,
                        Collectors.mapping(ScheduleAnswer::getOptionId, Collectors.toSet())));

        List<ListRow> rows = new ArrayList<>();
        for (ScheduleEvent event : events) {
            Set<Long> members = memberIds(event, activeIds, targets.getOrDefault(event.getId(), Set.of()));
            List<ScheduleResponse> eventResponses = responses.getOrDefault(event.getId(), List.of());
            int answered = (int) eventResponses.stream()
                    .filter(response -> response.getUserId() != null && members.contains(response.getUserId()))
                    .count();
            ScheduleResponse mine = eventResponses.stream()
                    .filter(response -> Objects.equals(response.getUserId(), user.getId()))
                    .findFirst().orElse(null);
            boolean member = members.contains(user.getId());
            boolean pastDeadline = isPastDeadline(event);
            boolean answeredAll = mine != null && myAnsweredOptions.getOrDefault(mine.getId(), Set.of())
                    .containsAll(optionIds.getOrDefault(event.getId(), Set.of()));
            boolean needsMyAnswer = event.isOpen() && !pastDeadline && member && !answeredAll;
            User creator = users.get(event.getCreatorId());
            rows.add(new ListRow(event, creator == null ? "" : creator.getName(), answered, members.size(),
                    member, mine != null, needsMyAnswer, pastDeadline));
        }
        return rows;
    }

    private static Set<Long> activeIds(Collection<User> users) {
        return users.stream().filter(user -> !"INACTIVE".equals(user.getStatus()))
                .map(User::getId).collect(Collectors.toSet());
    }

    /** 回答すべき人（在職中に限る） */
    private static Set<Long> memberIds(ScheduleEvent event, Set<Long> activeIds, Set<Long> targetIds) {
        if (event.getTargetType() == ScheduleTargetType.ALL) {
            return activeIds;
        }
        Set<Long> members = new HashSet<>(targetIds);
        members.retainAll(activeIds);
        return members;
    }

    // ------------------------------------------------------------------ 作成・編集

    /** 参加メンバーの選択肢（在職中の全社員を部署ごとに） */
    public record MemberGroup(String department, List<User> members) {
    }

    public List<MemberGroup> memberGroups() {
        Map<String, List<User>> groups = userRepository.findAll().stream()
                .filter(user -> !"INACTIVE".equals(user.getStatus()))
                .sorted(Comparator.comparing((User user) -> user.getDepartment() == null || user.getDepartment().isBlank())
                        .thenComparing(user -> Objects.toString(user.getDepartment(), ""))
                        .thenComparing(user -> Objects.toString(user.getEmployeeId(), "")))
                .collect(Collectors.groupingBy(user -> Objects.toString(user.getDepartment(), "").strip(),
                        LinkedHashMap::new, Collectors.toList()));
        return groups.entrySet().stream().map(entry -> new MemberGroup(entry.getKey(), entry.getValue())).toList();
    }

    public ScheduleForm toForm(ScheduleEvent event) {
        ScheduleForm form = new ScheduleForm();
        form.setTitle(event.getTitle());
        form.setDescription(event.getDescription());
        form.setDeadline(event.getDeadlineAt() == null ? null : event.getDeadlineAt().toLocalDate().toString());
        form.setTargetType(event.getTargetType().name());
        form.setGuestEnabled(event.isGuestEnabled());
        form.setTargetUserIds(targetRepository.findByEventId(event.getId()).stream()
                .map(ScheduleTarget::getUserId).collect(Collectors.toCollection(ArrayList::new)));
        form.setOptions(options(event.getId()).stream()
                .map(option -> ScheduleForm.OptionRow.existing(option.getId()))
                .collect(Collectors.toCollection(ArrayList::new)));
        return form;
    }

    @Transactional
    public ScheduleEvent create(User creator, ScheduleForm form) {
        Validated input = validate(form, null, List.of());
        ScheduleEvent event = new ScheduleEvent();
        event.setCreatorId(creator.getId());
        event.setStatus(ScheduleStatus.OPEN);
        input.applyTo(event);
        event = eventRepository.save(event);
        saveTargets(event.getId(), input);
        saveOptions(event.getId(), List.of(), input.newSlots());
        return event;
    }

    /**
     * 編集。回答済みの候補日時を削除する、または参加対象から外れて回答が消える人がいる場合は、
     * 確認（form.confirmed）がなければ {@link ScheduleConfirmationRequiredException} を投げて何も変えない。
     */
    @Transactional
    public ScheduleEvent update(Long id, User user, ScheduleForm form) {
        ScheduleEvent event = requireEditable(id, user);
        List<ScheduleOption> existing = options(id);
        Validated input = validate(form, event, existing);

        Set<Long> removedOptionIds = existing.stream().map(ScheduleOption::getId)
                .filter(optionId -> !input.keptOptionIds().contains(optionId))
                .collect(Collectors.toSet());
        List<ScheduleResponse> responses = responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(id);
        Map<Long, List<ScheduleAnswer>> answersByResponse = responses.isEmpty() ? Map.of()
                : answerRepository.findByResponseIdIn(responses.stream().map(ScheduleResponse::getId).toList()).stream()
                .collect(Collectors.groupingBy(ScheduleAnswer::getResponseId));
        long optionAnswerCount = responses.stream()
                .filter(response -> answersByResponse.getOrDefault(response.getId(), List.of()).stream()
                        .anyMatch(answer -> removedOptionIds.contains(answer.getOptionId())))
                .count();

        // 指定メンバーから外れる在職中の社員の回答（作成者自身の回答は残す）
        Set<Long> activeIds = activeIds(userRepository.findAll());
        List<ScheduleResponse> removedResponses = input.targetType() == ScheduleTargetType.ALL ? List.of()
                : responses.stream()
                .filter(response -> response.getUserId() != null
                        && !response.getUserId().equals(event.getCreatorId())
                        && activeIds.contains(response.getUserId())
                        && !input.targetIds().contains(response.getUserId()))
                .toList();

        if ((optionAnswerCount > 0 || !removedResponses.isEmpty()) && !form.isConfirmed()) {
            throw new ScheduleConfirmationRequiredException(optionAnswerCount, removedResponses.size());
        }

        for (Long optionId : removedOptionIds) {
            answerRepository.deleteByOptionId(optionId);
        }
        optionRepository.deleteAllById(removedOptionIds);
        for (ScheduleResponse response : removedResponses) {
            answerRepository.deleteByResponseId(response.getId());
        }
        responseRepository.deleteAllInBatch(removedResponses);

        targetRepository.deleteByEventId(id);
        saveTargets(id, input);
        List<ScheduleOption> kept = existing.stream().filter(option -> !removedOptionIds.contains(option.getId())).toList();
        saveOptions(id, kept, input.newSlots());

        input.applyTo(event);
        return eventRepository.save(event);
    }

    private void saveTargets(Long eventId, Validated input) {
        if (input.targetType() == ScheduleTargetType.SELECTED) {
            targetRepository.saveAll(input.targetIds().stream().map(userId -> new ScheduleTarget(eventId, userId)).toList());
        }
    }

    /** 既存の候補日時と新しい候補日時を、日時の順に並べ直して保存する */
    private void saveOptions(Long eventId, List<ScheduleOption> kept, List<Slot> newSlots) {
        List<ScheduleOption> all = new ArrayList<>(kept);
        newSlots.forEach(slot -> all.add(new ScheduleOption(eventId, slot.start(), slot.end(), 0)));
        all.sort(Comparator.comparing(ScheduleOption::getStartAt)
                .thenComparing(ScheduleOption::getEndAt, Comparator.nullsFirst(Comparator.naturalOrder())));
        for (int i = 0; i < all.size(); i++) {
            all.get(i).setSortOrder(i);
        }
        optionRepository.saveAll(all);
    }

    // ------------------------------------------------------------------ 回答

    /** 回答できる人：作成者と参加対象（ADMIN も参加対象のときだけ） */
    public boolean canAnswer(ScheduleEvent event, User user) {
        return isCreator(event, user) || isMember(event, user);
    }

    /** 回答画面を開ける（回答できる人である）ことを確認する。受付中か・締切前かは {@link #ensureAcceptingAnswers} */
    public ScheduleEvent requireAnswerable(Long id, User user) {
        ScheduleEvent event = requireViewable(id, user);
        if (!canAnswer(event, user)) {
            throw ScheduleAccessException.forbidden("schedule.error.answerForbidden");
        }
        return event;
    }

    /** 確定済み・終了・締切後は回答できない（画面では集計ページにエラーを出す） */
    public void ensureAcceptingAnswers(ScheduleEvent event) {
        if (!event.isOpen()) {
            throw new BusinessException("schedule.error.answerClosed");
        }
        if (isPastDeadline(event)) {
            throw new BusinessException("schedule.error.deadlinePassed");
        }
    }

    /** 本人の回答（なければ null） */
    public ScheduleResponse myResponse(Long eventId, User user) {
        return responseRepository.findByEventIdAndUserId(eventId, user.getId()).orElse(null);
    }

    /** 回答の明細（候補日時 ID → 回答） */
    public Map<Long, ScheduleAnswerValue> answersOf(ScheduleResponse response) {
        if (response == null) {
            return Map.of();
        }
        return answerRepository.findByResponseId(response.getId()).stream()
                .collect(Collectors.toMap(ScheduleAnswer::getOptionId, ScheduleAnswer::getAnswer, (a, b) -> b));
    }

    /**
     * 本人の回答を保存する（初回は作成、2 回目以降は上書き）。対象は常にログイン中の本人の回答で、
     * 他人の回答を指定する方法はない。すべての候補日時に ○△× のどれかが必要。
     *
     * @param answers 候補日時 ID → OK / MAYBE / NO（画面の入力そのまま。不明な ID は無視）
     */
    @Transactional
    public ScheduleResponse submitAnswer(Long eventId, User user, Map<Long, String> answers, String comment) {
        ScheduleEvent event = requireAnswerable(eventId, user);
        ensureAcceptingAnswers(event);
        Map<Long, ScheduleAnswerValue> values = validateAnswers(options(eventId), answers, comment);

        ScheduleResponse response = myResponse(eventId, user);
        if (response == null) {
            response = new ScheduleResponse();
            response.setEventId(eventId);
            response.setUserId(user.getId());
        }
        return saveResponse(response, values, comment);
    }

    /** 回答の保存（社員・ゲスト共通）：明細を入れ替え、コメントと更新日時を更新する */
    private ScheduleResponse saveResponse(ScheduleResponse response, Map<Long, ScheduleAnswerValue> values, String comment) {
        response.setComment(strip(comment));
        response.setUpdatedAt(now());
        ScheduleResponse saved = responseRepository.save(response);
        answerRepository.deleteByResponseId(saved.getId());
        answerRepository.saveAll(values.entrySet().stream()
                .map(entry -> new ScheduleAnswer(saved.getId(), entry.getKey(), entry.getValue()))
                .toList());
        return saved;
    }

    private static Map<Long, ScheduleAnswerValue> validateAnswers(List<ScheduleOption> options, Map<Long, String> answers,
                                                                 String comment) {
        Map<String, FieldError> errors = new LinkedHashMap<>();
        Map<Long, ScheduleAnswerValue> values = new LinkedHashMap<>();
        for (ScheduleOption option : options) {
            ScheduleAnswerValue value = parseAnswer(answers.get(option.getId()));
            if (value == null) {
                errors.put("answer_" + option.getId(), new FieldError("schedule.error.answerRequired", new Object[0]));
            } else {
                values.put(option.getId(), value);
            }
        }
        String stripped = strip(comment);
        if (stripped != null && length(stripped) > COMMENT_MAX) {
            errors.put("comment", new FieldError("schedule.error.commentTooLong", new Object[]{COMMENT_MAX}));
        }
        if (!errors.isEmpty()) {
            throw new ScheduleValidationException(errors);
        }
        return values;
    }

    private static ScheduleAnswerValue parseAnswer(String value) {
        if (value == null) {
            return null;
        }
        try {
            return ScheduleAnswerValue.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 作成者が回答を 1 件削除する（重複して回答した人など）。受付中のときだけ */
    @Transactional
    public void deleteResponse(Long eventId, Long responseId, User user) {
        ScheduleEvent event = requireViewable(eventId, user);
        if (!isCreator(event, user)) {
            throw ScheduleAccessException.forbidden("schedule.error.responseDeleteForbidden");
        }
        if (!event.isOpen()) {
            throw ScheduleAccessException.forbidden("schedule.error.readOnly");
        }
        ScheduleResponse response = responseRepository.findById(responseId)
                .filter(found -> found.getEventId().equals(eventId))
                .orElseThrow(ScheduleAccessException::notFound);
        answerRepository.deleteByResponseId(response.getId());
        responseRepository.delete(response);
    }

    // ------------------------------------------------------------------ 確定・終了・削除

    /** 確定・終了・削除ができる人：作成者と ADMIN */
    public static boolean canManage(ScheduleEvent event, User user) {
        return isCreator(event, user) || isAdmin(user);
    }

    private ScheduleEvent requireManageable(Long id, User user) {
        ScheduleEvent event = requireViewable(id, user);
        if (!canManage(event, user)) {
            throw ScheduleAccessException.forbidden("schedule.error.manageForbidden");
        }
        return event;
    }

    /** 日時を確定する。以後は回答・編集できない（受付中のときだけ） */
    @Transactional
    public ScheduleEvent decide(Long id, Long optionId, User user) {
        ScheduleEvent event = requireManageable(id, user);
        if (!event.isOpen()) {
            throw ScheduleAccessException.forbidden("schedule.error.readOnly");
        }
        ScheduleOption option = optionId == null ? null : optionRepository.findById(optionId)
                .filter(found -> found.getEventId().equals(id)).orElse(null);
        if (option == null) {
            throw new BusinessException("schedule.error.optionNotFound");
        }
        event.setStatus(ScheduleStatus.DECIDED);
        event.setDecidedOptionId(option.getId());
        return eventRepository.save(event);
    }

    /** 日時を確定せずに終了する（受付中のときだけ） */
    @Transactional
    public ScheduleEvent close(Long id, User user) {
        ScheduleEvent event = requireManageable(id, user);
        if (!event.isOpen()) {
            throw ScheduleAccessException.forbidden("schedule.error.readOnly");
        }
        event.setStatus(ScheduleStatus.CLOSED);
        return eventRepository.save(event);
    }

    /** イベントを削除する。候補日時・指定メンバー・回答もすべて消す（確定済み・終了後でも削除できる） */
    @Transactional
    public void delete(Long id, User user) {
        ScheduleEvent event = requireManageable(id, user);
        answerRepository.deleteByEventId(id);
        responseRepository.deleteByEventId(id);
        targetRepository.deleteByEventId(id);
        optionRepository.deleteByEventId(id);
        eventRepository.delete(event);
    }

    // ------------------------------------------------------------------ 集計

    /** 集計表の 1 列（回答者 1 人） */
    public record Respondent(Long responseId, Long userId, String name, boolean guest, boolean me, String comment,
                             Map<Long, ScheduleAnswerValue> answers, LocalDateTime updatedAt) {

        /** この候補日時が未回答（後から追加された候補など） */
        public boolean missing(Long optionId) {
            return !answers.containsKey(optionId);
        }
    }

    /** 集計ページの表示内容 */
    public record Summary(ScheduleEvent event, String creatorName, List<ScheduleOption> options,
                          Map<Long, ScheduleBestOption.Tally> tallies, Set<Long> bestOptionIds,
                          List<Respondent> respondents, List<String> notAnsweredNames,
                          int answeredCount, int expectedCount, ScheduleOption decidedOption,
                          boolean pastDeadline, boolean canAnswer, boolean canEdit, boolean canManageResponses,
                          boolean canManage, Respondent mine) {

        /** 本人の回答に、まだ答えていない候補日時がある（候補が追加された） */
        public boolean mineIncomplete() {
            return mine != null && options.stream().anyMatch(option -> mine.missing(option.getId()));
        }

        /** 確定する日時の初期選択：最適な日時のうち最も早いもの（なければ最初の候補） */
        public Long defaultDecideOptionId() {
            return options.stream().map(ScheduleOption::getId).filter(bestOptionIds::contains).findFirst()
                    .orElse(options.isEmpty() ? null : options.get(0).getId());
        }

        /** 回答を受け付けている（受付中かつ締切前） */
        public boolean accepting() {
            return event.isOpen() && !pastDeadline;
        }

        /** コメントを書いた回答者（回答順） */
        public List<Respondent> commentedRespondents() {
            return respondents.stream().filter(respondent -> hasText(respondent.comment())).toList();
        }

        /** コメントのない回答者（回答順）。作成者・管理者が回答を削除するときに使う */
        public List<Respondent> uncommentedRespondents() {
            return respondents.stream().filter(respondent -> !hasText(respondent.comment())).toList();
        }

        private static boolean hasText(String text) {
            return text != null && !text.isBlank();
        }

        /** スマホ用カード：この候補日時の ○・△・× ごとの人数と回答者（回答順） */
        public List<AnswerGroup> answerGroups(Long optionId) {
            ScheduleBestOption.Tally tally = tallies.get(optionId);
            return List.of(
                    answerGroup(optionId, ScheduleAnswerValue.OK, tally == null ? 0 : tally.ok()),
                    answerGroup(optionId, ScheduleAnswerValue.MAYBE, tally == null ? 0 : tally.maybe()),
                    answerGroup(optionId, ScheduleAnswerValue.NO, tally == null ? 0 : tally.no()));
        }

        private AnswerGroup answerGroup(Long optionId, ScheduleAnswerValue value, int count) {
            return new AnswerGroup(value, count, respondents.stream()
                    .filter(respondent -> respondent.answers().get(optionId) == value).toList());
        }
    }

    /** 候補日時 1 件の ○・△・× のどれか 1 つ：人数（集計表と同じ）と、そう回答した人 */
    public record AnswerGroup(ScheduleAnswerValue value, int count, List<Respondent> respondents) {

        public String mark() {
            return switch (value) {
                case OK -> "○";
                case MAYBE -> "△";
                case NO -> "×";
            };
        }
    }

    @Transactional(readOnly = true)
    public Summary summary(Long eventId, User user) {
        return summaryOf(requireViewable(eventId, user), user, null);
    }

    /**
     * 集計の組み立て（権限確認は呼び出し側）。社員は user、ゲストは自分の回答 ID（guestResponseId）で「自分の列」を決める。
     */
    private Summary summaryOf(ScheduleEvent event, User user, Long guestResponseId) {
        Long eventId = event.getId();
        List<ScheduleOption> options = options(eventId);
        List<ScheduleResponse> responses = responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(eventId);
        List<ScheduleAnswer> answers = responses.isEmpty() ? List.of()
                : answerRepository.findByResponseIdIn(responses.stream().map(ScheduleResponse::getId).toList());
        Map<Long, Map<Long, ScheduleAnswerValue>> answersByResponse = answers.stream()
                .collect(Collectors.groupingBy(ScheduleAnswer::getResponseId,
                        Collectors.toMap(ScheduleAnswer::getOptionId, ScheduleAnswer::getAnswer, (a, b) -> b)));
        Map<Long, User> users = userRepository.findAll().stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Set<Long> members = memberIds(event, activeIds(users.values()),
                targetRepository.findByEventId(eventId).stream().map(ScheduleTarget::getUserId).collect(Collectors.toSet()));

        List<Respondent> respondents = responses.stream().map(response -> {
            User respondent = response.getUserId() == null ? null : users.get(response.getUserId());
            String name = response.isGuest() ? response.getGuestName()
                    : respondent == null ? "" : respondent.getName();
            boolean me = user != null ? Objects.equals(response.getUserId(), user.getId())
                    : guestResponseId != null && guestResponseId.equals(response.getId());
            return new Respondent(response.getId(), response.getUserId(), name, response.isGuest(), me, response.getComment(),
                    answersByResponse.getOrDefault(response.getId(), Map.of()), response.getUpdatedAt());
        }).toList();
        Set<Long> answeredUserIds = responses.stream().map(ScheduleResponse::getUserId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<String> notAnswered = members.stream().filter(id -> !answeredUserIds.contains(id))
                .map(users::get).filter(Objects::nonNull)
                .sorted(Comparator.comparing((User member) -> Objects.toString(member.getDepartment(), ""))
                        .thenComparing(member -> Objects.toString(member.getEmployeeId(), "")))
                .map(User::getName).toList();
        int answeredCount = (int) answeredUserIds.stream().filter(members::contains).count();

        Map<Long, ScheduleBestOption.Tally> tallies = ScheduleBestOption.tally(
                options.stream().map(ScheduleOption::getId).toList(), answers);
        ScheduleOption decided = event.getDecidedOptionId() == null ? null : options.stream()
                .filter(option -> option.getId().equals(event.getDecidedOptionId())).findFirst().orElse(null);
        boolean creator = isCreator(event, user);
        return new Summary(event, Optional.ofNullable(users.get(event.getCreatorId())).map(User::getName).orElse(""),
                options, tallies, ScheduleBestOption.best(tallies.values()), respondents, notAnswered,
                answeredCount, members.size(), decided, isPastDeadline(event), canAnswer(event, user),
                creator && event.isOpen(), creator && event.isOpen(), user != null && canManage(event, user),
                respondents.stream().filter(Respondent::me).findFirst().orElse(null));
    }

    // ------------------------------------------------------------------ ゲスト（アカウントのない人。リンクのトークンで 1 件だけ）

    public static final int GUEST_NAME_MAX = 30;

    /** ゲスト用リンクのイベント。トークンが違う・ゲスト用リンクが無効なら 404（「このリンクは無効です」） */
    public ScheduleEvent requireGuestEvent(String guestToken) {
        ScheduleEvent event = guestToken == null || guestToken.isBlank() ? null
                : eventRepository.findByGuestToken(guestToken).orElse(null);
        if (event == null || !event.isGuestEnabled()) {
            throw ScheduleAccessException.guestLinkInvalid();
        }
        return event;
    }

    /** ゲストの修正用リンクの回答。トークンが違う・イベントのゲスト用リンクが無効なら 404 */
    public ScheduleResponse requireGuestResponse(String editToken) {
        ScheduleResponse response = editToken == null || editToken.isBlank() ? null
                : responseRepository.findByGuestEditToken(editToken).orElse(null);
        ScheduleEvent event = response == null ? null : get(response.getEventId());
        if (event == null || !event.isGuestEnabled()) {
            throw ScheduleAccessException.guestLinkInvalid();
        }
        return response;
    }

    /** このイベントに対する、ブラウザに保存された修正用トークンの回答（違うイベントのもの・無効なものは null） */
    public ScheduleResponse guestResponseFor(ScheduleEvent event, String editToken) {
        if (editToken == null || editToken.isBlank()) {
            return null;
        }
        return responseRepository.findByGuestEditToken(editToken)
                .filter(response -> response.getEventId().equals(event.getId()))
                .orElse(null);
    }

    /** ゲスト向けの集計。名前と ○△× だけを見せる（社員のメール・社員番号などはもともと含まない） */
    @Transactional(readOnly = true)
    public Summary guestSummary(ScheduleEvent event, ScheduleResponse mine) {
        return summaryOf(event, null, mine == null ? null : mine.getId());
    }

    /**
     * ゲストの初回の回答。名前（1〜30 文字、同じイベントのゲストと重複不可）が必要。
     * 修正用のトークンを付けて保存し、修正用リンクとブラウザの Cookie に使う。
     */
    @Transactional
    public ScheduleResponse submitGuestAnswer(String guestToken, String guestName, Map<Long, String> answers, String comment) {
        ScheduleEvent event = requireGuestEvent(guestToken);
        ensureAcceptingAnswers(event);
        Map<String, FieldError> errors = new LinkedHashMap<>();
        String name = strip(guestName);
        if (name == null) {
            errors.put("guestName", new FieldError("schedule.error.guestNameRequired", new Object[0]));
        } else if (length(name) > GUEST_NAME_MAX) {
            errors.put("guestName", new FieldError("schedule.error.guestNameTooLong", new Object[]{GUEST_NAME_MAX}));
        } else if (responseRepository.existsByEventIdAndGuestName(event.getId(), name)) {
            errors.put("guestName", new FieldError("schedule.error.guestNameTaken", new Object[0]));
        }
        Map<Long, ScheduleAnswerValue> values;
        try {
            values = validateAnswers(options(event.getId()), answers, comment);
        } catch (ScheduleValidationException e) {
            errors.putAll(e.getErrors());
            values = Map.of();
        }
        if (!errors.isEmpty()) {
            throw new ScheduleValidationException(errors);
        }
        ScheduleResponse response = new ScheduleResponse();
        response.setEventId(event.getId());
        response.setGuestName(name);
        response.setGuestEditToken(ScheduleTokens.newToken());
        return saveResponse(response, values, comment);
    }

    /** ゲストの回答の修正（修正用トークンで本人の回答だけ。名前は変えられない） */
    @Transactional
    public ScheduleResponse updateGuestAnswer(String editToken, Map<Long, String> answers, String comment) {
        ScheduleResponse response = requireGuestResponse(editToken);
        ScheduleEvent event = get(response.getEventId());
        ensureAcceptingAnswers(event);
        return saveResponse(response, validateAnswers(options(event.getId()), answers, comment), comment);
    }

    /** ゲスト用リンクのトークンを作り直す（古いリンクは使えなくなる）。作成者だけ、受付中のときだけ */
    @Transactional
    public ScheduleEvent regenerateGuestToken(Long id, User user) {
        ScheduleEvent event = requireEditable(id, user);
        event.setGuestToken(ScheduleTokens.newToken());
        return eventRepository.save(event);
    }

    // ------------------------------------------------------------------ 入力チェック

    /** 候補日時（終了は null あり） */
    record Slot(LocalDateTime start, LocalDateTime end) {
    }

    /** 検証済みの入力 */
    private record Validated(String title, String description, LocalDateTime deadlineAt, ScheduleTargetType targetType,
                             Set<Long> targetIds, Set<Long> keptOptionIds, List<Slot> newSlots, boolean guestEnabled) {

        void applyTo(ScheduleEvent event) {
            event.setTitle(title);
            event.setDescription(description);
            event.setDeadlineAt(deadlineAt);
            event.setTargetType(targetType);
            event.setGuestEnabled(guestEnabled);
            // 初めて有効にしたときにトークンを作る。無効にしてもトークンは残し、再び有効にすると同じリンクが使える
            if (guestEnabled && event.getGuestToken() == null) {
                event.setGuestToken(ScheduleTokens.newToken());
            }
        }
    }

    private Validated validate(ScheduleForm form, ScheduleEvent existing, List<ScheduleOption> existingOptions) {
        Map<String, FieldError> errors = new LinkedHashMap<>();

        String title = strip(form.getTitle());
        if (title == null) {
            errors.put("title", new FieldError("schedule.error.titleRequired", new Object[0]));
        } else if (length(title) > TITLE_MAX) {
            errors.put("title", new FieldError("schedule.error.titleTooLong", new Object[]{TITLE_MAX}));
        }

        String description = strip(form.getDescription());
        if (description != null && length(description) > DESCRIPTION_MAX) {
            errors.put("description", new FieldError("schedule.error.descriptionTooLong", new Object[]{DESCRIPTION_MAX}));
        }

        LocalDateTime deadlineAt = null;
        String deadline = strip(form.getDeadline());
        if (deadline != null) {
            try {
                LocalDate date = LocalDate.parse(deadline);
                deadlineAt = date.atTime(DEADLINE_TIME);
                boolean changed = existing == null || !deadlineAt.equals(existing.getDeadlineAt());
                if (changed && date.isBefore(today())) {
                    errors.put("deadline", new FieldError("schedule.error.deadlinePast", new Object[0]));
                }
            } catch (DateTimeParseException e) {
                errors.put("deadline", new FieldError("schedule.error.deadlineInvalid", new Object[0]));
            }
        }

        ScheduleTargetType targetType = "SELECTED".equals(form.getTargetType())
                ? ScheduleTargetType.SELECTED : ScheduleTargetType.ALL;
        Set<Long> targetIds = new LinkedHashSet<>();
        if (targetType == ScheduleTargetType.SELECTED) {
            Set<Long> activeIds = activeIds(userRepository.findAll());
            form.getTargetUserIds().stream().filter(Objects::nonNull).filter(activeIds::contains).forEach(targetIds::add);
            if (targetIds.isEmpty()) {
                errors.put("targets", new FieldError("schedule.error.targetsRequired", new Object[0]));
            }
        }

        Map<Long, ScheduleOption> existingById = existingOptions.stream()
                .collect(Collectors.toMap(ScheduleOption::getId, Function.identity()));
        Set<Long> keptOptionIds = new LinkedHashSet<>();
        List<Slot> newSlots = new ArrayList<>();
        Map<Slot, Integer> seen = new HashMap<>();
        List<ScheduleForm.OptionRow> rows = form.getOptions();
        for (int i = 0; i < rows.size(); i++) {
            ScheduleForm.OptionRow row = rows.get(i);
            if (row == null || row.isBlank()) {
                continue;
            }
            Slot slot;
            if (row.getId() != null) {
                ScheduleOption option = existingById.get(row.getId());
                if (option == null || !keptOptionIds.add(option.getId())) {
                    continue; // 他のイベントの ID や同じ行の二重送信は無視する
                }
                slot = new Slot(option.getStartAt(), option.getEndAt());
            } else {
                slot = parseRow(row, i, errors);
                if (slot == null) {
                    continue;
                }
                newSlots.add(slot);
            }
            if (seen.putIfAbsent(slot, i) != null) {
                errors.put("options[" + i + "]", new FieldError("schedule.error.optionDuplicate", new Object[0]));
            }
        }
        int count = keptOptionIds.size() + newSlots.size();
        if (count == 0 && errors.keySet().stream().noneMatch(key -> key.startsWith("options["))) {
            errors.put("options", new FieldError("schedule.error.optionRequired", new Object[0]));
        } else if (count > MAX_OPTIONS) {
            errors.put("options", new FieldError("schedule.error.optionTooMany", new Object[]{MAX_OPTIONS}));
        }

        if (!errors.isEmpty()) {
            throw new ScheduleValidationException(errors);
        }
        return new Validated(title, description, deadlineAt, targetType, targetIds, keptOptionIds, newSlots,
                form.isGuestEnabled());
    }

    private static Slot parseRow(ScheduleForm.OptionRow row, int index, Map<String, FieldError> errors) {
        String key = "options[" + index + "]";
        String date = strip(row.getDate());
        String start = strip(row.getStart());
        String end = strip(row.getEnd());
        if (date == null || start == null) {
            errors.put(key, new FieldError("schedule.error.optionIncomplete", new Object[0]));
            return null;
        }
        try {
            LocalDate day = LocalDate.parse(date);
            LocalDateTime startAt = day.atTime(LocalTime.parse(start));
            LocalDateTime endAt = end == null ? null : day.atTime(LocalTime.parse(end));
            if (endAt != null && !endAt.isAfter(startAt)) {
                errors.put(key, new FieldError("schedule.error.optionEndBeforeStart", new Object[0]));
                return null;
            }
            return new Slot(startAt, endAt);
        } catch (DateTimeParseException e) {
            errors.put(key, new FieldError("schedule.error.optionInvalid", new Object[0]));
            return null;
        }
    }

    private static String strip(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    /** 文字数（サロゲートペアの絵文字なども 1 文字） */
    private static int length(String value) {
        return value.codePointCount(0, value.length());
    }
}

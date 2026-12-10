package com.wkrepo.system.repository;

import com.wkrepo.system.entity.ScheduleAnswer;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleOption;
import com.wkrepo.system.entity.ScheduleResponse;
import com.wkrepo.system.entity.ScheduleTarget;
import com.wkrepo.system.enums.ScheduleAnswerValue;
import com.wkrepo.system.enums.ScheduleTargetType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 日程調整のテーブル（メモリ上の H2）：一意制約、本人が見られるイベントの検索、イベント単位の一括削除。
 */
@DataJpaTest(properties = {"app.h2.file-setup.enabled=false", "spring.jpa.show-sql=false"})
class ScheduleRepositoryTest {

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

    @Test
    void sameUserCannotAnswerTheSameEventTwice() {
        ScheduleEvent event = event(1L, ScheduleTargetType.ALL);
        responseRepository.saveAndFlush(memberResponse(event.getId(), 10L));

        assertThatThrownBy(() -> responseRepository.saveAndFlush(memberResponse(event.getId(), 10L)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void guestNameIsUniqueWithinAnEventOnly() {
        ScheduleEvent first = event(1L, ScheduleTargetType.ALL);
        ScheduleEvent second = event(1L, ScheduleTargetType.ALL);
        responseRepository.saveAndFlush(guestResponse(first.getId(), "山田"));
        // 社員の回答（guest_name が null）が何件あっても制約にかからない
        responseRepository.saveAndFlush(memberResponse(first.getId(), 10L));
        responseRepository.saveAndFlush(memberResponse(first.getId(), 11L));
        // 別のイベントなら同じ名前でもよい
        responseRepository.saveAndFlush(guestResponse(second.getId(), "山田"));

        assertThat(responseRepository.existsByEventIdAndGuestName(first.getId(), "山田")).isTrue();
        assertThatThrownBy(() -> responseRepository.saveAndFlush(guestResponse(first.getId(), "山田")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void visibleEventsAreOwnAllMemberAndSelectedOnes() {
        ScheduleEvent forAll = event(1L, ScheduleTargetType.ALL);
        ScheduleEvent selectedWithMe = event(1L, ScheduleTargetType.SELECTED);
        ScheduleEvent selectedWithoutMe = event(1L, ScheduleTargetType.SELECTED);
        ScheduleEvent mine = event(10L, ScheduleTargetType.SELECTED);
        targetRepository.save(new ScheduleTarget(selectedWithMe.getId(), 10L));
        targetRepository.save(new ScheduleTarget(selectedWithoutMe.getId(), 11L));

        List<Long> visible = eventRepository.findVisibleTo(10L, ScheduleTargetType.ALL).stream()
                .map(ScheduleEvent::getId).toList();

        assertThat(visible).containsExactlyInAnyOrder(forAll.getId(), selectedWithMe.getId(), mine.getId());
    }

    @Test
    void deletingOptionAnswersAndEventChildrenRemovesOnlyThatEvent() {
        ScheduleEvent event = event(1L, ScheduleTargetType.SELECTED);
        ScheduleEvent other = event(1L, ScheduleTargetType.ALL);
        ScheduleOption a = optionRepository.save(new ScheduleOption(event.getId(), LocalDateTime.of(2026, 12, 18, 19, 0), null, 0));
        ScheduleOption b = optionRepository.save(new ScheduleOption(event.getId(), LocalDateTime.of(2026, 12, 19, 18, 0),
                LocalDateTime.of(2026, 12, 19, 20, 0), 1));
        ScheduleOption otherOption = optionRepository.save(new ScheduleOption(other.getId(), LocalDateTime.of(2026, 12, 18, 19, 0), null, 0));
        targetRepository.save(new ScheduleTarget(event.getId(), 10L));
        ScheduleResponse response = responseRepository.save(memberResponse(event.getId(), 10L));
        ScheduleResponse otherResponse = responseRepository.save(memberResponse(other.getId(), 10L));
        answerRepository.save(new ScheduleAnswer(response.getId(), a.getId(), ScheduleAnswerValue.OK));
        answerRepository.save(new ScheduleAnswer(response.getId(), b.getId(), ScheduleAnswerValue.NO));
        answerRepository.saveAndFlush(new ScheduleAnswer(otherResponse.getId(), otherOption.getId(), ScheduleAnswerValue.OK));

        assertThat(answerRepository.countByOptionId(a.getId())).isEqualTo(1);
        assertThat(answerRepository.deleteByOptionId(a.getId())).isEqualTo(1);
        assertThat(answerRepository.findByResponseId(response.getId()))
                .extracting(ScheduleAnswer::getOptionId).containsExactly(b.getId());

        answerRepository.deleteByEventId(event.getId());
        responseRepository.deleteByEventId(event.getId());
        targetRepository.deleteByEventId(event.getId());
        optionRepository.deleteByEventId(event.getId());

        assertThat(responseRepository.findByEventIdOrderByCreatedAtAscIdAsc(event.getId())).isEmpty();
        assertThat(targetRepository.findByEventId(event.getId())).isEmpty();
        assertThat(optionRepository.findByEventIdOrderBySortOrderAscIdAsc(event.getId())).isEmpty();
        // 別のイベントの回答は残る
        assertThat(answerRepository.findByResponseId(otherResponse.getId())).hasSize(1);
        assertThat(optionRepository.findByEventIdOrderBySortOrderAscIdAsc(other.getId())).hasSize(1);
    }

    private ScheduleEvent event(Long creatorId, ScheduleTargetType targetType) {
        ScheduleEvent event = new ScheduleEvent();
        event.setTitle("歓迎会");
        event.setCreatorId(creatorId);
        event.setTargetType(targetType);
        return eventRepository.saveAndFlush(event);
    }

    private static ScheduleResponse memberResponse(Long eventId, Long userId) {
        ScheduleResponse response = new ScheduleResponse();
        response.setEventId(eventId);
        response.setUserId(userId);
        return response;
    }

    private static ScheduleResponse guestResponse(Long eventId, String name) {
        ScheduleResponse response = new ScheduleResponse();
        response.setEventId(eventId);
        response.setGuestName(name);
        return response;
    }
}

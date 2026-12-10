package com.wkrepo.system.controller;

import com.wkrepo.system.TestData;
import com.wkrepo.system.config.Messages;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.User;
import com.wkrepo.system.service.ScheduleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ConcurrentModel;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** 日程調整の画面：一覧のタブの選び方、一括入力の解析結果 */
@ExtendWith(MockitoExtension.class)
class ScheduleControllerTest {

    @Mock
    private ScheduleService scheduleService;
    @Spy
    private Messages messages = TestData.messages();
    @InjectMocks
    private ScheduleController controller;

    private final User user = TestData.user(3L, "GENERAL", "開発部");

    @Test
    void listWithoutTabParameterOpensToAnswerWhenSomethingIsPending() {
        ScheduleEvent event = new ScheduleEvent();
        ScheduleService.ListRow pending = new ScheduleService.ListRow(event, "", 0, 1, true, false, true, false);
        when(scheduleService.list(user)).thenReturn(new ScheduleService.ListView(List.of(), List.of(pending), List.of()));
        ConcurrentModel model = new ConcurrentModel();

        assertThat(controller.list(null, session(), model)).isEqualTo("schedule-list");
        assertThat(model.getAttribute("activeTab")).isEqualTo("toAnswer");
    }

    @Test
    void unknownTabFallsBackToMineWhenNothingIsPending() {
        ScheduleService.ListRow own = new ScheduleService.ListRow(new ScheduleEvent(), "", 0, 1, false, false, false, false);
        when(scheduleService.list(user)).thenReturn(new ScheduleService.ListView(List.of(own), List.of(), List.of()));
        ConcurrentModel model = new ConcurrentModel();

        controller.list("<x>", session(), model);

        assertThat(model.getAttribute("activeTab")).isEqualTo("mine");
    }

    @Test
    @SuppressWarnings("unchecked")
    void parseReturnsRowsAndLineErrorsInScreenLanguage() {
        when(scheduleService.today()).thenReturn(LocalDate.of(2026, 12, 10));

        Map<String, Object> body = controller.parseOptions("12/19(土) 18:00~20:00\n12/18(木) 19:00~");

        assertThat((List<Map<String, String>>) body.get("options"))
                .containsExactly(Map.of("date", "2026-12-19", "start", "18:00", "end", "20:00"));
        assertThat((List<String>) body.get("errors"))
                .containsExactly("2 行目「12/18(木) 19:00~」：曜日が日付と合っていません");
    }

    private MockHttpSession session() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("user", user);
        return session;
    }
}

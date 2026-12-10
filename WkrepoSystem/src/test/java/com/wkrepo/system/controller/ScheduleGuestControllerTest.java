package com.wkrepo.system.controller;

import com.wkrepo.system.TestData;
import com.wkrepo.system.config.Messages;
import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.entity.ScheduleResponse;
import com.wkrepo.system.service.GuestRateLimiter;
import com.wkrepo.system.service.ScheduleLinks;
import com.wkrepo.system.service.ScheduleService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ConcurrentModel;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

/** ゲスト画面：同じブラウザで回答済みなら修正、?new=true なら別の人として新しく回答 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScheduleGuestControllerTest {

    @Mock
    private ScheduleService scheduleService;
    @Mock
    private GuestRateLimiter rateLimiter;
    @Mock
    private ScheduleLinks links;
    @Spy
    private Messages messages = TestData.messages();
    @InjectMocks
    private ScheduleGuestController controller;

    private final ScheduleEvent event = new ScheduleEvent();
    private final ScheduleResponse remembered = new ScheduleResponse();
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        event.setId(5L);
        event.setGuestEnabled(true);
        event.setGuestToken("guest-token");
        remembered.setId(9L);
        remembered.setEventId(5L);
        remembered.setGuestName("山田");
        remembered.setGuestEditToken("edit-token");
        request = new MockHttpServletRequest();
        request.setCookies(new Cookie(ScheduleGuestController.COOKIE_PREFIX + 5, "edit-token"));
        when(scheduleService.requireGuestEvent("guest-token")).thenReturn(event);
        when(scheduleService.guestResponseFor(event, "edit-token")).thenReturn(remembered);
        ScheduleService.Summary summary = new ScheduleService.Summary(event, "", List.of(), Map.of(), Set.of(), List.of(),
                List.of(), 0, 0, null, false, false, false, false, false, null);
        when(scheduleService.guestSummary(eq(event), any())).thenReturn(summary);
        when(scheduleService.guestSummary(eq(event), isNull())).thenReturn(summary);
    }

    @Test
    void rememberedGuestGetsTheirEditForm() {
        ConcurrentModel model = new ConcurrentModel();

        assertThat(controller.page("guest-token", false, request, model)).isEqualTo("schedule-guest");

        assertThat(model.getAttribute("mine")).isSameAs(remembered);
        assertThat(model.getAttribute("guestName")).isEqualTo("山田");
        assertThat(model.getAttribute("formAction")).isEqualTo("/schedule/guest/edit/edit-token");
    }

    @Test
    void newParameterOpensAnEmptyFormForAnotherPerson() {
        ConcurrentModel model = new ConcurrentModel();

        controller.page("guest-token", true, request, model);

        assertThat(model.getAttribute("mine")).isNull();
        assertThat(model.getAttribute("guestName")).isNull();
        assertThat(model.getAttribute("rememberedName")).isEqualTo("山田");
        assertThat(model.getAttribute("formAction")).isEqualTo("/schedule/guest/guest-token/answer");
        assertThat((Map<?, ?>) model.getAttribute("selected")).isEmpty();
    }

    @Test
    void browserWithoutCookieGetsTheNewForm() {
        MockHttpServletRequest fresh = new MockHttpServletRequest();
        ConcurrentModel model = new ConcurrentModel();

        controller.page("guest-token", false, fresh, model);

        assertThat(model.getAttribute("mine")).isNull();
        assertThat(model.getAttribute("rememberedName")).isNull();
        assertThat(model.getAttribute("formAction")).isEqualTo("/schedule/guest/guest-token/answer");
    }
}

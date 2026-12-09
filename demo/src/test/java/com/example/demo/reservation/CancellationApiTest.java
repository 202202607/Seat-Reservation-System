package com.example.demo.reservation;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.demo.ApiExceptionHandler;
import com.example.demo.ReservationHistoryController;
import com.example.demo.policy.PolicyService;
import com.example.demo.seat.SeatRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.core.MethodParameter;

class CancellationApiTest {
    private final ZoneId zone = ZoneId.of("Asia/Seoul");
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 9, 10, 0);
    private final ReservationRepository repository = mock(ReservationRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        PolicyService policies = mock(PolicyService.class);
        when(policies.checkInWindow()).thenReturn(Duration.ofMinutes(15));
        when(repository.isActiveStudent(7)).thenReturn(true);
        when(repository.findCancellationTarget(11, 7))
                .thenReturn(Optional.of(new ReservationRepository.CancellationTarget(5, 1, now.plusHours(1))));
        var service = new ReservationService(repository, mock(SeatRepository.class), policies,
                event -> {}, Clock.fixed(now.atZone(zone).toInstant(), zone));
        mvc = MockMvcBuilders.standaloneSetup(new ReservationController(service),
                        new ReservationHistoryController(service), new CancellationReasonController())
                .setControllerAdvice(new ApiExceptionHandler())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
                    }
                    @Override
                    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                                  NativeWebRequest request, WebDataBinderFactory factory) {
                        return Jwt.withTokenValue("test").subject("7").header("alg", "HS256").build();
                    }
                }).build();
    }

    @Test
    void threePathsRequireTheSameReason() throws Exception {
        var requests = List.of(patch("/api/reservations/11/cancel"), delete("/api/reservations/11"),
                delete("/api/reservations/history/11"));
        for (var request : requests) {
            mvc.perform(request).andExpect(status().isBadRequest());
            mvc.perform(request.contentType("application/json").content("{\"cancel_reason\":\"NO_SHOW\"}"))
                    .andExpect(status().isBadRequest());
        }
        verify(repository, never()).findCancellationTarget(anyLong(), anyLong());
        verify(repository, never()).cancelIfAllowed(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void reasonListWorksAndAllMethodsAcceptValidReason() throws Exception {
        mvc.perform(get("/api/cancellation-reasons")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("STUDENT_SCHEDULE_CHANGE"));
        when(repository.cancelIfAllowed(11, 7, now, now.minusMinutes(15),
                StudentCancellationReason.STUDENT_OTHER)).thenReturn(1, 1, 1, 0);
        var requests = List.of(patch("/api/reservations/11/cancel"), delete("/api/reservations/11"),
                delete("/api/reservations/history/11"), patch("/api/reservations/11/cancel"));
        for (int i = 0; i < requests.size(); i++) {
            mvc.perform(requests.get(i).contentType("application/json").content("{\"cancel_reason\":\"STUDENT_OTHER\"}"))
                    .andExpect(status().is(i < 3 ? 200 : 409));
        }
    }
}

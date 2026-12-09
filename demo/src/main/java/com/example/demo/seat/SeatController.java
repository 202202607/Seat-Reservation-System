package com.example.demo.seat;

import com.example.demo.common.CurrentUser;
import com.example.demo.policy.ReservationPolicy;
import com.example.demo.reservation.TimeSlot;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** GET /api/seats, GET /api/seats/stream (US-04). 로그인 사용자용 좌석 조회와 관리자용 좌석 현황 API. */
@RestController
@RequestMapping("/api/seats")
public class SeatController {
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final SeatService seatService;
    private final SeatStatusBroadcaster broadcaster;

    public SeatController(SeatService seatService, SeatStatusBroadcaster broadcaster) {
        this.seatService = seatService;
        this.broadcaster = broadcaster;
    }

    public record SeatView(long seat_id, int seat_number, int floor, String room_name, String display_status) {}

    /** 화면이 날짜 선택 범위·최대 이용 시간·운영 시간을 하드코딩하지 않도록 함께 내려주는 정책 값. */
    public record PolicyView(int max_reservation_hours, int max_advance_days,
                             String bookable_from, String bookable_until,
                             String open_time, String close_time, int slot_minutes, List<String> bookable_dates) {}

    public record SeatStatusResponse(String date, String start, String end, PolicyView policy, List<SeatView> seats) {}

    public record CurrentSeatStatusResponse(List<SeatView> seats) {}

    /** 관리자용 현재 좌석 현황. SecurityFilterChain에서 ROLE_ADMIN으로 제한한다. */
    @GetMapping("/current")
    public CurrentSeatStatusResponse currentSeats() {
        List<SeatView> seats = seatService.getCurrentSeatStatus().stream()
                .map(SeatController::toSeatView)
                .toList();
        return new CurrentSeatStatusResponse(seats);
    }

    @GetMapping
    public SeatStatusResponse seats(@AuthenticationPrincipal Jwt user,
                                    @RequestParam int floor,
                                    @RequestParam String date,
                                    @RequestParam String start,
                                    @RequestParam String end) {
        TimeSlot slot = TimeSlot.parse(date, start, end);
        SeatService.SeatStatusResult result = seatService.getSeatStatus(CurrentUser.id(user), floor, slot);

        ReservationPolicy p = result.policy();
        PolicyView policy = new PolicyView(p.maxReservationHours(), p.maxAdvanceDays(),
                result.today().toString(), p.lastBookableDate(result.today()).toString(),
                p.openTime().format(HH_MM), p.closeTime().format(HH_MM), p.slotMinutes(), result.bookableDates());
        List<SeatView> seats = result.seats().stream()
                .map(SeatController::toSeatView)
                .toList();
        return new SeatStatusResponse(slot.date().toString(), slot.start().format(HH_MM),
                slot.end().format(HH_MM), policy, seats);
    }

    private static SeatView toSeatView(SeatService.SeatWithStatus row) {
        Seat seat = row.seat();
        return new SeatView(seat.seatId(), seat.seatNumber(), seat.floor(),
                seat.roomName(), row.status().name());
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return broadcaster.subscribe();
    }
}

package com.example.demo.statistics;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminSeatStatisticsController {
    private final SeatStatisticsService statistics;

    AdminSeatStatisticsController(SeatStatisticsService statistics) {
        this.statistics = statistics;
    }

    @GetMapping("/api/admin/statistics/seats")
    public SeatStatisticsService.Report seats(@RequestParam("from") String from, @RequestParam("to") String to) {
        return statistics.query(from, to);
    }
}

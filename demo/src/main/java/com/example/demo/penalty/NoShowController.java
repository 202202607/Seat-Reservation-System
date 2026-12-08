package com.example.demo.penalty;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/students")
public class NoShowController {
    private final NoShowService service;
    public NoShowController(NoShowService service) { this.service = service; }
    @DeleteMapping("/{id}/no-shows")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@PathVariable("id") long id) { service.resetCount(id); }
}

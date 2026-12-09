package com.example.demo;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/accounts")
public class AccountLockController {
    private final AccountLockService service;
    public AccountLockController(AccountLockService service) { this.service = service; }
    @GetMapping("/locked")
    public List<AccountLockService.LockedAccount> locked() { return service.lockedAccounts(); }
    @PatchMapping("/{id}/unlock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlock(@PathVariable("id") long id) { service.unlock(id); }
}

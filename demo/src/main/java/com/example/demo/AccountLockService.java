package com.example.demo;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountLockService {
    private final MemberRepository members;
    public AccountLockService(MemberRepository members) { this.members = members; }
    public record LockedAccount(long id, String login_id, String name, String role, int failed_count) {}
    @Transactional(readOnly = true)
    public List<LockedAccount> lockedAccounts() {
        return members.findByLoginLockedTrueOrderByStudentidAsc().stream().map(m ->
                new LockedAccount(m.getId(), m.getStudentid(), m.getName(), m.getRole(), m.getLoginFailedCount())).toList();
    }
    @Transactional
    public void unlock(long id) {
        members.findForUnlock(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "계정을 찾을 수 없습니다.")).unlockLogin();
    }
}

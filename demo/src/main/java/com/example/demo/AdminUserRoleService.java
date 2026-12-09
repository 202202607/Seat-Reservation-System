package com.example.demo;

import com.example.demo.AdminUserRoleRepository.User;
import com.example.demo.common.BusinessException;
import com.example.demo.common.CurrentUser;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AdminUserRoleService {
    private final AdminUserRoleRepository roles;
    private final AuthService auth;

    AdminUserRoleService(AdminUserRoleRepository roles, AuthService auth) {
        this.roles = roles;
        this.auth = auth;
    }

    public record UserView(long id, String studentid, String name, String role, String status, boolean login_locked) {
        static UserView of(User user) {
            return new UserView(user.id(), user.studentid(), user.name(), user.role(), user.status(), user.login_locked());
        }
    }

    public record Result(UserView user, boolean changed) {}

    public List<UserView> list() {
        return roles.list().stream().map(UserView::of).toList();
    }

    @Transactional
    public Result change(Jwt caller, long id, boolean grant) {
        long actor = CurrentUser.id(caller);
        roles.lockRoleChanges();
        // Recheck after acquiring the guard. A concurrent revocation may have happened since JWT authentication.
        User administrator = roles.findForChange(actor).orElse(null);
        if (administrator == null || !administrator.available() || !Member.ROLE_ADMIN.equals(administrator.role())
                || !auth.isActive(caller)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "활성 관리자 계정만 권한을 변경할 수 있습니다.");
        }
        User target = actor == id ? administrator : roles.findForChange(id)
                .orElseThrow(() -> BusinessException.notFound("대상 계정을 찾을 수 없습니다."));
        if (!Member.ROLE_STUDENT.equals(target.role()) && !Member.ROLE_ADMIN.equals(target.role())) {
            throw BusinessException.conflict("현재 계정 역할을 변경할 수 없습니다.");
        }

        String nextRole = grant ? Member.ROLE_ADMIN : Member.ROLE_STUDENT;
        if (nextRole.equals(target.role())) return new Result(UserView.of(target), false);

        if (grant && !target.available()) {
            throw BusinessException.conflict("이메일 인증을 완료하고 잠기지 않은 학생 계정에만 관리자 권한을 부여할 수 있습니다.");
        }
        if (!grant) {
            if (target.available() && roles.countAvailableAdmins() <= 1) {
                throw BusinessException.conflict("마지막으로 로그인 가능한 관리자의 권한은 회수할 수 없습니다.");
            }
            if (actor == id) throw BusinessException.conflict("자신의 관리자 권한은 직접 회수할 수 없습니다.");
        }

        roles.updateRole(id, nextRole);
        return new Result(new UserView(id, target.studentid(), target.name(), nextRole,
                target.status(), target.login_locked()), true);
    }
}

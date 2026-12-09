package com.example.demo;

import com.example.demo.common.BusinessException;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserRoleController {
    private final AdminUserRoleService service;

    AdminUserRoleController(AdminUserRoleService service) {
        this.service = service;
    }

    public record GrantRequest(String role) {}

    @GetMapping
    public List<AdminUserRoleService.UserView> list() {
        return service.list();
    }

    @PostMapping("/{id}/roles")
    public AdminUserRoleService.Result grant(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") long id,
                                            @RequestBody GrantRequest request) {
        if (!Member.ROLE_ADMIN.equals(request.role())) {
            throw BusinessException.badRequest("부여할 권한은 ROLE_ADMIN이어야 합니다.");
        }
        return service.change(jwt, id, true);
    }

    @DeleteMapping("/{id}/roles/admin")
    public AdminUserRoleService.Result revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") long id) {
        return service.change(jwt, id, false);
    }
}

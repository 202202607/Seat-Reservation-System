package com.example.demo;

import java.util.Optional;
import java.util.List;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

/** 회원 저장·조회 (설계서 p.4 UserRepository). */
interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByStudentid(String studentid);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.studentid = :loginId")
    Optional<Member> findForLogin(@Param("loginId") String loginId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> findForUnlock(@Param("id") long id);
    List<Member> findByLoginLockedTrueOrderByStudentidAsc();
    boolean existsByEmail(String email);
    boolean existsByStudentid(String studentid);
    Optional<Member> findByVerificationToken(String token);

    Optional<Member> findByEmail(String email);
}

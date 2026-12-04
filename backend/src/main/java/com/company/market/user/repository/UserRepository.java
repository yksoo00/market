package com.company.market.user.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.company.market.user.domain.User;
import com.company.market.user.domain.UserKind;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, String> {

	Optional<User> findByLoginId(String loginId);

	/** 로그인 아이디 여럿의 사용자를 한 번에 (사용자를 가리키는 값이 로그인 아이디가 되었다, 2026-12-02) */
	List<User> findAllByLoginIdIn(Collection<String> loginIds);

	boolean existsByLoginId(String loginId);

	/** 별칭 사용이 켜진 개인 계정에서 별칭 중복을 검사한다. */
	@Query("select count(u) > 0 from User u where u.userNickname = :nickname and u.kind = :kind")
	boolean existsByNicknameAndKind(@Param("nickname") String nickname, @Param("kind") UserKind kind);

	/** 별명 수정 때 중복 검사 — 본인 행은 뺀다 (현재 별명을 그대로 저장해도 중복이 아니다) */
	@Query("select count(u) > 0 from User u where u.userNickname = :nickname and u.kind = :kind and u.id <> :id")
	boolean existsByNicknameAndKindAndIdNot(@Param("nickname") String nickname, @Param("kind") UserKind kind, @Param("id") String id);

	@Query("select u from User u where lower(u.email) = lower(:email)")
	Optional<User> findByEmailIgnoreCaseActive(@Param("email") String email);

	Optional<User> findByBusRegId(String busRegId);

	boolean existsByBusRegId(String busRegId);

}

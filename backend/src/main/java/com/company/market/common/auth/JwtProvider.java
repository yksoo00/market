package com.company.market.common.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.company.market.common.config.AppProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * access 토큰 (JWT HS256, 15분, stateless). 페이로드는 user_id·로그인 세션 번호(sid)·만료만 — 개인정보 없음 (security.md "인증").
 * 라이브러리는 이미 있는 spring-security-oauth2-jose(nimbus) 를 쓴다.
 */
@Component
public class JwtProvider {

	private final JwtEncoder encoder;

	private final JwtDecoder decoder;

	private final Duration accessTtl;

	public JwtProvider(AppProperties props) {
		byte[] secret = props.jwt().secret().getBytes(StandardCharsets.UTF_8);
		if (secret.length < 32) {
			throw new IllegalArgumentException("JWT_SECRET 은 32바이트 이상이어야 함 (HS256)");
		}
		SecretKey key = new SecretKeySpec(secret, "HmacSHA256");
		this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		this.accessTtl = Duration.ofMinutes(props.jwt().accessTtlMinutes());
	}

	public Duration accessTtl() {
		return accessTtl;
	}

	/** 새 임의 세션 번호로 발급 */
	public String createAccessToken(String userId) {
		return createAccessToken(userId, UUID.randomUUID());
	}

	public String createAccessToken(String userId, UUID sessionId) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(userId.toString())
			.issuedAt(now)
			.expiresAt(now.plus(accessTtl))
			.id(UUID.randomUUID().toString())
			.claim("sid", sessionId.toString())
			.build();
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
	}

	private static final java.util.regex.Pattern UID_SUBJECT = java.util.regex.Pattern.compile("^[A-Z]{2}\\d{9}$");

	/** sessionId 는 옛 토큰이면 null */
	public record AccessToken(AuthenticatedUser user, UUID sessionId) {
	}

	/** 서명·만료가 맞지 않으면 empty. 이유는 구분하지 않는다 (호출자는 전부 401) */
	public Optional<AccessToken> parse(String token) {
		try {
			Jwt jwt = decoder.decode(token);
			// 옛 토큰의 role 클레임은 읽지 않고 무시한다 (역할 제거 후에도 발급된 access 15분 동안 유효)
			// 사용자 식별자 형식(UP+yyMMdd+3자리, 테스트는 UT+9자리)이 아니면 거절 — uid 를 uuid 로 쓰던 때 발급된 옛 토큰도 여기서 걸러 다시 로그인하게 한다
			if (jwt.getSubject() == null || !UID_SUBJECT.matcher(jwt.getSubject()).matches()) {
				return Optional.empty();
			}
			// sid 가 없는 토큰은 블랙리스트 도입 전에 발급된 것 — 16분 안에 모두 만료된다. 형식이 틀리면 UUID 변환 예외로 거절
			String sid = jwt.getClaimAsString("sid");
			return Optional.of(new AccessToken(new AuthenticatedUser(jwt.getSubject()), sid == null ? null : UUID.fromString(sid)));
		}
		catch (JwtException | IllegalArgumentException e) {
			return Optional.empty();
		}
	}

}

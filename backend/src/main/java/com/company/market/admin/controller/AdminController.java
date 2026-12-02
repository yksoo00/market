package com.company.market.admin.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 API. 이 경로(/api/v1/admin/**) 아래는 AdminInterceptor 가 관리자만 통과시킨다 — 여기서 따로 검사하지 않는다.
 * check 는 관리자 화면이 me.admin 만 믿지 않고 서버에 다시 묻는 용도다 (계획 2026-12-02-admin-base)
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

	@GetMapping("/check")
	public ResponseEntity<Void> check() {
		return ResponseEntity.noContent().build();
	}

}

package com.company.market.common.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 관리자 관문(AdminInterceptor)을 /api/v1/admin/** 에만 건다 */
@Configuration
@RequiredArgsConstructor
class AdminWebConfig implements WebMvcConfigurer {

	private final AdminChecker adminChecker;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new AdminInterceptor(adminChecker)).addPathPatterns("/api/v1/admin/**");
	}

}

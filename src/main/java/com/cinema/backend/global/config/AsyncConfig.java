/***
 * 비동기 실행(@Async) 기능을 켜는 Configuration 클래스
 * 작성이력
 * -2026-12-11: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

@Configuration
@EnableAsync
public class AsyncConfig {


}

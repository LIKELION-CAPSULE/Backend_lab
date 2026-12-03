package com.capsule.session.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 연결 설정. 자동 종료 배치 간격(auto-close-interval)은 @Scheduled가 직접 읽는다.
 *
 * @param autoCloseAfter heartbeat가 이보다 오래 없으면 자동 종료 (명세 21)
 */
@ConfigurationProperties("capsule.session")
public record SessionProperties(Duration autoCloseAfter) {}

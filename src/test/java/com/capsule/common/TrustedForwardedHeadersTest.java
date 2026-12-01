package com.capsule.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.TestcontainersConfiguration;
import com.capsule.common.web.TrustedForwardedHeaders;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.filter.ForwardedHeaderFilter;

/** 개발 서버(framework)에서 프록시 헤더 필터는 Forwarded를 안 믿는 것 하나만 (Boot 기본 필터가 따로 뜨면 그쪽이 Forwarded를 믿는다) */
// 프록시 뒤에서 토큰 없이 실험실을 켜면 시작에 실패한다(LabSecurityConfig): 개발 서버처럼 끈다
@SpringBootTest(properties = {"server.forward-headers-strategy=framework", "capsule.llm.lab.enabled=false"})
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class TrustedForwardedHeadersTest {

    @Autowired
    List<FilterRegistrationBean<?>> filters;

    @Test
    void onlyTheFilterThatIgnoresForwardedIsRegistered() {
        assertThat(filters.stream()
                        .map(FilterRegistrationBean::getFilter)
                        .filter(f -> f instanceof ForwardedHeaderFilter)
                        .toList())
                .singleElement()
                .isInstanceOf(TrustedForwardedHeaders.WithoutForwarded.class);
    }
}

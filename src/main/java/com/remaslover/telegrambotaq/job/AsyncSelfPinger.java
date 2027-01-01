package com.remaslover.telegrambotaq.job;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
public class AsyncSelfPinger {

    @Value("${RENDER_APP_URL}")
    private String appUrl;
    private final RestTemplate restTemplate;
    private final AtomicInteger pingCount = new AtomicInteger(0);

    public AsyncSelfPinger() {
        this.restTemplate = new RestTemplate();
        SimpleClientHttpRequestFactory simpleClientHttpRequestFactory = new SimpleClientHttpRequestFactory();
        simpleClientHttpRequestFactory.setConnectTimeout(3000);
        simpleClientHttpRequestFactory.setReadTimeout(3000);
        restTemplate.setRequestFactory(simpleClientHttpRequestFactory);
    }

    @PostConstruct
    public void init() {
        log.info("🚀 AsyncSelfPinger инициализирован. Будем пинговать: {}", appUrl);
        pingSelf();
    }

    @Scheduled(fixedRate = 5 * 60 * 1000)
    @Async
    public void pingSelf() {
        int attempt = pingCount.incrementAndGet();
        try {
            long startTime = System.currentTimeMillis();

            ResponseEntity<Map<String, Object>> responseEntity = restTemplate.exchange(
                    appUrl + "/ping",
                    HttpMethod.GET,
                    null,
                    new ParameterizedTypeReference<Map<String, Object>>() {}
            );
            Map<String, Object> response = responseEntity.getBody();
            long duration = System.currentTimeMillis() - startTime;

            if (response != null && "OK".equals(response.get("status"))) {
                log.debug("✅ Пинг #{} успешен ({} мс)", attempt, duration);
            } else {
                log.warn("⚠️ Пинг #{}: неожиданный ответ: {}", attempt, response);
            }
        } catch (Exception e) {
            log.info("🔴 Пинг #{} не удался: {}", attempt, e.getMessage());
        }
    }
}

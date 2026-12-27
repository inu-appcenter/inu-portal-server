package kr.inuappcenterportal.inuportal.domain.weather.service;

import kr.inuappcenterportal.inuportal.global.service.RedisService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class WeatherServiceProxyTest {

    private WeatherService createService(WebClient webClient, RedisService redisService) {
        WeatherService service = new WeatherService(webClient, redisService, mock(Environment.class));
        ReflectionTestUtils.setField(service, "weatherKey", "dummy-key");
        return service;
    }

    @Test
    @DisplayName("resolveBaseUrl은 weather.api.base-url이 비어 있으면 bus.api.base-url로 폴백하고 끝 슬래시를 제거한다")
    void resolvesBaseUrlWithBusFallback() {
        WeatherService service = createService(mock(WebClient.class), mock(RedisService.class));

        ReflectionTestUtils.setField(service, "weatherApiBaseUrl", "");
        ReflectionTestUtils.setField(service, "busApiBaseUrl", "https://bus-proxy.stargaja.com/");
        assertThat(service.resolveBaseUrl()).isEqualTo("https://bus-proxy.stargaja.com");

        ReflectionTestUtils.setField(service, "weatherApiBaseUrl", "https://weather-proxy.example.com/");
        assertThat(service.resolveBaseUrl()).isEqualTo("https://weather-proxy.example.com");

        ReflectionTestUtils.setField(service, "weatherApiBaseUrl", "   ");
        ReflectionTestUtils.setField(service, "busApiBaseUrl", "   ");
        assertThat(service.resolveBaseUrl()).isEqualTo("https://apis.data.go.kr");
    }

    @Test
    @DisplayName("resolveProxySecret은 weather.api.proxy-secret이 비어 있으면 bus.api.proxy-secret으로 폴백한다")
    void resolvesProxySecretWithBusFallback() {
        WeatherService service = createService(mock(WebClient.class), mock(RedisService.class));

        ReflectionTestUtils.setField(service, "weatherApiProxySecret", "");
        ReflectionTestUtils.setField(service, "busApiProxySecret", "bus-secret");
        assertThat(service.resolveProxySecret()).isEqualTo("bus-secret");

        ReflectionTestUtils.setField(service, "weatherApiProxySecret", "weather-secret");
        assertThat(service.resolveProxySecret()).isEqualTo("weather-secret");
    }

    @Test
    @DisplayName("프록시 시크릿이 설정되면 요청 헤더에 X-Proxy-Secret이 포함된다")
    void attachesProxySecretHeaderWhenConfigured() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        ExchangeFunction exchangeFunction = request -> {
            captured.set(request);
            String xml = "<response><body><items><item><sunrise>0740</sunrise><sunset>1720</sunset></item></items></body></response>";
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", MediaType.APPLICATION_XML_VALUE)
                    .body(xml)
                    .build());
        };
        WebClient webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();
        RedisService redisService = mock(RedisService.class);
        WeatherService service = createService(webClient, redisService);
        ReflectionTestUtils.setField(service, "weatherApiBaseUrl", "");
        ReflectionTestUtils.setField(service, "busApiBaseUrl", "https://bus-proxy.stargaja.com");
        ReflectionTestUtils.setField(service, "weatherApiProxySecret", "");
        ReflectionTestUtils.setField(service, "busApiProxySecret", "test-secret");

        service.getDayData();

        assertThat(captured.get()).isNotNull();
        assertThat(captured.get().url().getHost()).isEqualTo("bus-proxy.stargaja.com");
        assertThat(captured.get().url().getPath()).isEqualTo("/B090041/openapi/service/RiseSetInfoService/getAreaRiseSetInfo");
        assertThat(captured.get().headers().getFirst("X-Proxy-Secret")).isEqualTo("test-secret");
    }

    @Test
    @DisplayName("송도 미세먼지 측정소 데이터가 없으면 NPE 없이 종료한다")
    void handlesNullSongdoDustGracefully() {
        ExchangeFunction exchangeFunction = request -> {
            String json = "{\"response\":{\"body\":{\"items\":[{\"stationName\":\"부평\"}]}}}";
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body(json)
                    .build());
        };
        WebClient webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();
        RedisService redisService = mock(RedisService.class);
        WeatherService service = createService(webClient, redisService);

        assertThatCode(service::getDust).doesNotThrowAnyException();
        verifyNoInteractions(redisService);
    }
}

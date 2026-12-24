package kr.inuappcenterportal.inuportal.domain.bus.service;

import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class BusApiServiceErrorXmlTest {

    private BusApiService createService(String apiKey) {
        BusApiService service = new BusApiService(mock(WebClient.class));
        ReflectionTestUtils.setField(service, "busApiKey", apiKey);
        return service;
    }

    @Test
    @DisplayName("API 키가 비어 있으면 빈 목록이 아니라 null(장애)을 반환한다")
    void returnsNullWhenApiKeyIsBlank() {
        BusApiService service = createService("");
        List<BusArrivalItemDto> result = service.fetchBusArrivals("164000395", Map.of());
        assertThat(result).isNull();
    }

    @Test
    @DisplayName("HTTP 200 cmmMsgHeader 에러 XML은 null로 판별한다")
    void returnsNullForCmmMsgHeaderErrorXml() throws Exception {
        BusApiService service = createService("dummy-key");
        String xml = "<OpenAPI_ServiceResponse><cmmMsgHeader><returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg></cmmMsgHeader></OpenAPI_ServiceResponse>";

        List<BusArrivalItemDto> result = service.parseArrivalXml(xml, Map.of());
        assertThat(result).isNull();
    }

    @Test
    @DisplayName("정상 코드가 아닌 headerCd XML은 null로 판별한다")
    void returnsNullForNonZeroHeaderCdXml() throws Exception {
        BusApiService service = createService("dummy-key");
        String xml = "<ServiceResult><msgHeader><headerCd>99</headerCd></msgHeader><msgBody/></ServiceResult>";

        List<BusArrivalItemDto> result = service.parseArrivalXml(xml, Map.of());
        assertThat(result).isNull();
    }

    @Test
    @DisplayName("정상 headerCd(0)에 itemList가 없으면 정상 빈 목록을 반환한다")
    void returnsEmptyListForValidEmptyXml() throws Exception {
        BusApiService service = createService("dummy-key");
        String xml = "<ServiceResult><msgHeader><headerCd>0</headerCd></msgHeader><msgBody/></ServiceResult>";

        List<BusArrivalItemDto> result = service.parseArrivalXml(xml, Map.of());
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("DB routeNoMap이 있으면 XML ROUTENO 대신 매핑된 노선 번호를 사용한다")
    void prefersRouteNoMapWithoutExternalCall() throws Exception {
        BusApiService service = createService("dummy-key");
        String xml = """
                <ServiceResult>
                  <msgHeader><headerCd>0</headerCd></msgHeader>
                  <msgBody>
                    <itemList>
                      <BSTOPID>164000395</BSTOPID>
                      <ROUTEID>165000012</ROUTEID>
                      <ROUTENO>8</ROUTENO>
                      <ARRIVALESTIMATETIME>180</ARRIVALESTIMATETIME>
                    </itemList>
                  </msgBody>
                </ServiceResult>
                """;

        List<BusArrivalItemDto> result = service.parseArrivalXml(xml, Map.of("165000012", "순환46"));
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getRouteNo()).isEqualTo("순환46");
    }
}

package kr.inuappcenterportal.inuportal.domain.bus.service;

import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteInfoItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteStopDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusStopSearchDto;
import kr.inuappcenterportal.inuportal.domain.bus.util.GeoCoordinateConverter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

@Service
@Slf4j
public class BusApiService {

    private static final String DEFAULT_BASE_URL = "https://apis.data.go.kr";
    private static final boolean IS_API_ENABLED = true;

    private static final String ARRIVAL_API_PATH = "/6280000/busArrivalService/getAllRouteBusArrivalList";
    private static final String ROUTE_SECTION_API_PATH = "/6280000/busRouteService/getBusRouteSectionList";
    private static final String ROUTE_INFO_API_PATH = "/6280000/busRouteService/getBusRouteId";
    private static final String STOP_SEARCH_API_PATH = "/6280000/busStationService/getBusStationNmList";
    private static final String STOP_ID_SEARCH_API_PATH = "/6280000/busStationService/getBusStationIdList";
    private static final String STATION_VIA_ROUTE_API_PATH = "/6280000/busStationService/getBusStationViaRouteList";

    private static final Map<String, String> ALLOC_GAP_CACHE = new ConcurrentHashMap<>();

    private final WebClient webClient;

    @Value("${weatherKey:${busApiKey:}}")
    private String busApiKey;

    @Value("${bus.api.base-url:https://apis.data.go.kr}")
    private String busApiBaseUrl = DEFAULT_BASE_URL;

    @Value("${bus.api.proxy-secret:}")
    private String busApiProxySecret = "";

    public BusApiService(@Qualifier("busWebClient") WebClient webClient) {
        this.webClient = webClient;
    }

    String resolveBaseUrl() {
        if (busApiBaseUrl == null || busApiBaseUrl.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        String trimmed = busApiBaseUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private String buildApiUrl(String path, String query) {
        return resolveBaseUrl() + path + "?" + query;
    }

    public List<BusStopSearchDto> searchBusStops(String keyword) {
        if (!IS_API_ENABLED || busApiKey == null || busApiKey.isBlank() || keyword == null || keyword.isBlank()) {
            return List.of();
        }

        String trimmed = keyword.trim();
        List<BusStopSearchDto> results = new ArrayList<>();
        boolean isNumeric = trimmed.matches("^[0-9]+$");

        try {
            // 1. 숫자인 경우 정류소 ID/번호 조회 (getBusStationIdList)
            if (isNumeric) {
                try {
                    String idUrl = buildApiUrl(STOP_ID_SEARCH_API_PATH,
                            String.format("serviceKey=%s&bstopId=%s&pageNo=1&numOfRows=30", busApiKey, trimmed));
                    String xmlResp = executeGetXml(idUrl);
                    if (xmlResp != null && !xmlResp.isBlank()) {
                        results.addAll(parseBusStopXml(xmlResp));
                    }
                } catch (Exception ex) {
                    log.debug("정류소 ID 검색 실패, 명칭 검색으로 진행: {}", ex.getMessage());
                }
            }

            // 2. 정류소명 검색 (getBusStationNmList)
            String encodedKeyword = URLEncoder.encode(trimmed, StandardCharsets.UTF_8);
            String nameUrl = buildApiUrl(STOP_SEARCH_API_PATH,
                    String.format("serviceKey=%s&bstopNm=%s&pageNo=1&numOfRows=50", busApiKey, encodedKeyword));

            String xmlResponse = executeGetXml(nameUrl);
            if (xmlResponse != null && !xmlResponse.isBlank()) {
                if (xmlResponse.contains("<cmmMsgHeader>") || xmlResponse.contains("<returnAuthMsg>")) {
                    log.warn("공공데이터포털 API 에러 응답 수신 (keyword: {}): {}", keyword, xmlResponse.replaceAll("\\s+", " "));
                }
                results.addAll(parseBusStopXml(xmlResponse));
            }

            return results.stream()
                    .filter(distinctByKey(BusStopSearchDto::getBstopId))
                    .toList();

        } catch (Exception e) {
            log.error("정류소 검색 API 호출 실패 (keyword: {})", keyword, e);
            return results.stream()
                    .filter(distinctByKey(BusStopSearchDto::getBstopId))
                    .toList();
        }
    }

    public List<BusArrivalItemDto> fetchBusArrivals(String bstopId) {
        return fetchBusArrivals(bstopId, Map.of());
    }

    public List<BusArrivalItemDto> fetchBusArrivals(String bstopId, Map<String, String> routeNoMap) {
        if (bstopId == null || bstopId.isBlank()) {
            return List.of();
        }
        if (!IS_API_ENABLED || busApiKey == null || busApiKey.isBlank()) {
            log.warn("버스 공공데이터 API 비활성화 또는 API 키 누락 - bstopId: {}", bstopId);
            return null;
        }

        try {
            String trimmedStopId = bstopId.trim();
            String encodedKey = URLEncoder.encode(busApiKey, StandardCharsets.UTF_8);
            String encodedBstopId = URLEncoder.encode(trimmedStopId, StandardCharsets.UTF_8);
            String url = buildApiUrl(ARRIVAL_API_PATH,
                    String.format("serviceKey=%s&bstopId=%s&pageNo=1&numOfRows=30", encodedKey, encodedBstopId));

            String xmlResponse = executeGetXml(url);

            // API 호출 실패(429, 타임아웃, 네트워크 오류 등) 시 null을 반환하여 장애 상태를 구분
            if (xmlResponse == null || xmlResponse.isBlank()) {
                log.warn("공공데이터 버스 도착정보 API 응답 부재(장애/타임아웃/429) - bstopId: {}", bstopId);
                return null;
            }

            List<BusArrivalItemDto> parsed = parseArrivalXml(xmlResponse, routeNoMap != null ? routeNoMap : Map.of());
            if (parsed == null) {
                log.warn("공공데이터 버스 도착정보 API 에러 XML 수신 - bstopId: {}", bstopId);
                return null;
            }

            return parsed.stream()
                    .filter(item -> trimmedStopId.equals(item.getBstopId()))
                    .toList();
        } catch (Exception e) {
            log.error("버스 도착 정보 API 호출 실패 (bstopId: {})", bstopId, e);
            return null;
        }
    }

    private String executeGetXml(String url) {
        try {
            WebClient.RequestHeadersSpec<?> req = webClient.get().uri(URI.create(url));
            if (busApiProxySecret != null && !busApiProxySecret.isBlank()) {
                req = req.header("X-Proxy-Secret", busApiProxySecret);
            }
            String response = req.retrieve()
                    .bodyToMono(String.class)
                    .block();

            if (response != null && !response.isBlank()) {
                return response;
            }
            return null;
        } catch (WebClientResponseException e) {
            String safeUrl = maskServiceKey(url);
            if (e.getStatusCode().value() == 429) {
                log.warn("공공데이터 API 429 Rate Limit 감지. 즉시 실패 반환합니다 (url: {})", safeUrl);
                return null;
            }
            log.warn("API 요청 HTTP 오류 (status: {}, url: {})", e.getStatusCode(), safeUrl);
            return null;
        } catch (Exception e) {
            log.warn("API 요청 중 오류 발생 (url: {}): {}", maskServiceKey(url), e.getMessage());
            return null;
        }
    }

    private String maskServiceKey(String url) {
        if (url == null) return "";
        return url.replaceAll("(?i)(serviceKey=)[^&]*", "$1***");
    }

    public List<BusRouteInfoItemDto> fetchRoutesViaStation(String bstopId) {
        if (!IS_API_ENABLED || busApiKey == null || busApiKey.isBlank() || bstopId == null || bstopId.isBlank()) {
            return List.of();
        }

        try {
            String url = buildApiUrl(STATION_VIA_ROUTE_API_PATH,
                    String.format("serviceKey=%s&bstopId=%s&pageNo=1&numOfRows=100", busApiKey, bstopId.trim()));

            String xmlResponse = executeGetXml(url);
            if (xmlResponse == null || xmlResponse.isBlank()) {
                return List.of();
            }

            List<BusRouteInfoItemDto> routes = new ArrayList<>();
            Document doc = parseXml(xmlResponse);

            NodeList items = doc.getElementsByTagName("itemList");
            if (items.getLength() == 0) {
                items = doc.getElementsByTagName("item");
            }

            for (int i = 0; i < items.getLength(); i++) {
                Element item = (Element) items.item(i);
                String routeId = getTagValue("ROUTEID", item);
                if (routeId.isBlank()) routeId = getTagValue("routeId", item);

                String routeNo = getTagValue("ROUTENO", item);
                if (routeNo.isBlank()) routeNo = getTagValue("routeNo", item);

                if (!routeId.isBlank()) {
                    routes.add(BusRouteInfoItemDto.builder()
                            .routeId(routeId)
                            .routeNo(routeNo)
                            .build());
                }
            }
            return routes;
        } catch (Exception e) {
            log.error("정류소 경유 노선 API 호출 실패 (bstopId: {})", bstopId, e);
            return List.of();
        }
    }

    public String fetchAllocGap(String routeId) {
        if (!IS_API_ENABLED || busApiKey == null || busApiKey.isBlank() || routeId == null || routeId.isBlank()) {
            return null;
        }

        String cached = ALLOC_GAP_CACHE.get(routeId);
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }

        try {
            String url = buildApiUrl(ROUTE_INFO_API_PATH,
                    String.format("serviceKey=%s&routeId=%s&pageNo=1&numOfRows=10", busApiKey, routeId.trim()));

            String xmlResponse = executeGetXml(url);
            if (xmlResponse == null || xmlResponse.isBlank()) {
                return null;
            }

            Document doc = parseXml(xmlResponse);
            NodeList items = doc.getElementsByTagName("itemList");
            if (items.getLength() == 0) {
                items = doc.getElementsByTagName("item");
            }

            if (items.getLength() > 0) {
                Element item = (Element) items.item(0);
                String minGap = getTagValue("MIN_ALLOCGAP", item);
                if (minGap.isBlank()) minGap = getTagValue("MIN_ALLOC_GAP", item);

                String maxGap = getTagValue("MAX_ALLOCGAP", item);
                if (maxGap.isBlank()) maxGap = getTagValue("MAX_ALLOC_GAP", item);

                String fbus = getTagValue("FBUS_DEPHMS", item);
                String lbus = getTagValue("LBUS_DEPHMS", item);

                String timeNotice = null;
                if (!fbus.isBlank() && fbus.length() >= 4 && !lbus.isBlank() && lbus.length() >= 4) {
                    timeNotice = String.format("운행시간 | %s:%s ~ %s:%s",
                            fbus.substring(0, 2), fbus.substring(2, 4),
                            lbus.substring(0, 2), lbus.substring(2, 4));
                }

                String allocNotice = null;
                if (!minGap.isBlank() && !maxGap.isBlank()) {
                    if (minGap.equals(maxGap)) {
                        allocNotice = String.format("배차간격 | %s분", minGap);
                    } else {
                        allocNotice = String.format("배차간격 | %s ~ %s분", minGap, maxGap);
                    }
                }

                String result = null;
                if (timeNotice != null && allocNotice != null) {
                    result = timeNotice + "\n" + allocNotice;
                } else if (timeNotice != null) {
                    result = timeNotice;
                } else if (allocNotice != null) {
                    result = allocNotice;
                }

                if (result != null) {
                    ALLOC_GAP_CACHE.put(routeId, result);
                }
                return result;
            }
        } catch (Exception e) {
            log.warn("버스 노선 배차간격/운행시간 API 호출 실패 (routeId: {}): {}", routeId, e.getMessage());
        }
        return null;
    }

    public List<BusRouteStopDto> fetchRouteStops(String routeId) {
        if (!IS_API_ENABLED || busApiKey == null || busApiKey.isBlank()) {
            return List.of();
        }

        try {
            String url = buildApiUrl(ROUTE_SECTION_API_PATH,
                    String.format("serviceKey=%s&routeId=%s&pageNo=1&numOfRows=200", busApiKey, routeId));

            String xmlResponse = executeGetXml(url);
            if (xmlResponse == null || xmlResponse.isBlank()) {
                return List.of();
            }

            return parseRouteStopXml(xmlResponse);
        } catch (Exception e) {
            log.error("버스 노선 정류장 목록 API 호출 실패 (routeId: {})", routeId, e);
            return List.of();
        }
    }

    List<BusArrivalItemDto> parseArrivalXml(String xmlData, Map<String, String> routeNoMap) throws Exception {
        long observedAt = System.currentTimeMillis();
        List<BusArrivalItemDto> result = new ArrayList<>();
        Document doc = parseXml(xmlData);

        if (isErrorResponseXml(doc)) {
            return null;
        }

        NodeList items = doc.getElementsByTagName("itemList");
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);

            String routeId = getTagValue("ROUTEID", item);
            String routeNo = getTagValue("ROUTENO", item);
            String mappedRouteNo = routeNoMap.get(routeId);
            if (mappedRouteNo != null && !mappedRouteNo.isBlank()) {
                routeNo = mappedRouteNo;
            }

            result.add(BusArrivalItemDto.builder()
                    .observedAt(observedAt)
                    .arrivalEstimateTime(getTagValue("ARRIVALESTIMATETIME", item))
                    .bstopId(getTagValue("BSTOPID", item))
                    .busId(getTagValue("BUSID", item))
                    .busNumPlate(getTagValue("BUS_NUM_PLATE", item))
                    .congestion(getTagValue("CONGESTION", item))
                    .dircd(getTagValue("DIRCD", item))
                    .lastBusYn(getTagValue("LASTBUSYN", item))
                    .latestStopId(getTagValue("LATEST_STOP_ID", item))
                    .latestStopName(getTagValue("LATEST_STOP_NAME", item))
                    .lowTpCd(getTagValue("LOW_TP_CD", item))
                    .remaindSeat(getTagValue("REMAIND_SEAT", item))
                    .restStopCount(getTagValue("REST_STOP_COUNT", item))
                    .routeId(routeId)
                    .routeNo(routeNo)
                    .build());
        }
        return result;
    }

    private List<BusRouteStopDto> parseRouteStopXml(String xmlData) throws Exception {
        List<BusRouteStopDto> result = new ArrayList<>();
        Document doc = parseXml(xmlData);

        NodeList items = doc.getElementsByTagName("itemList");
        if (items.getLength() == 0) {
            items = doc.getElementsByTagName("item");
        }

        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);

            String seqStr = getTagValue("BSTOPSEQ", item);
            if (seqStr.isBlank()) seqStr = getTagValue("PATHSEQ", item);
            if (seqStr.isBlank()) seqStr = getTagValue("SEQ", item);

            String latStr = getTagValue("LAT", item);
            if (latStr.isBlank()) latStr = getTagValue("POSY", item);
            if (latStr.isBlank()) latStr = getTagValue("Y", item);

            String lngStr = getTagValue("LNG", item);
            if (lngStr.isBlank()) lngStr = getTagValue("POSX", item);
            if (lngStr.isBlank()) lngStr = getTagValue("X", item);

            Integer seq = seqStr.isBlank() ? i + 1 : Integer.parseInt(seqStr);
            Double rawLat = latStr.isBlank() ? null : Double.parseDouble(latStr);
            Double rawLng = lngStr.isBlank() ? null : Double.parseDouble(lngStr);

            Double lat = rawLat;
            Double lng = rawLng;
            if (rawLat != null && rawLng != null) {
                double[] converted = GeoCoordinateConverter.tmToWgs84(rawLng, rawLat);
                lat = converted[0];
                lng = converted[1];
            }

            String bstopId = getTagValue("BSTOPID", item);
            if (bstopId.isBlank()) bstopId = getTagValue("bstopId", item);

            String bstopNm = getTagValue("BSTOPNM", item);
            if (bstopNm.isBlank()) bstopNm = getTagValue("bstopNm", item);

            result.add(BusRouteStopDto.builder()
                    .seq(seq)
                    .bstopId(bstopId)
                    .bstopName(bstopNm)
                    .latitude(lat)
                    .longitude(lng)
                    .build());
        }
        return result;
    }

    private List<BusStopSearchDto> parseBusStopXml(String xmlData) throws Exception {
        List<BusStopSearchDto> result = new ArrayList<>();
        Document doc = parseXml(xmlData);

        NodeList items = doc.getElementsByTagName("itemList");
        if (items.getLength() == 0) {
            items = doc.getElementsByTagName("item");
        }

        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);

            String bstopId = getTagValue("BSTOPID", item);
            if (bstopId.isBlank()) bstopId = getTagValue("bstopId", item);

            String bstopNm = getTagValue("BSTOPNM", item);
            if (bstopNm.isBlank()) bstopNm = getTagValue("bstopNm", item);

            String bstopNo = getTagValue("SHORT_BSTOPID", item);
            if (bstopNo.isBlank()) bstopNo = getTagValue("BSTOPNO", item);
            if (bstopNo.isBlank()) bstopNo = getTagValue("bstopNo", item);

            String adminNm = getTagValue("ADMINNM", item);
            if (adminNm.isBlank()) adminNm = getTagValue("adminNm", item);

            String latStr = getTagValue("LAT", item);
            if (latStr.isBlank()) latStr = getTagValue("POSY", item);
            if (latStr.isBlank()) latStr = getTagValue("GPS_LATI", item);
            if (latStr.isBlank()) latStr = getTagValue("lat", item);

            String lngStr = getTagValue("LNG", item);
            if (lngStr.isBlank()) lngStr = getTagValue("POSX", item);
            if (lngStr.isBlank()) lngStr = getTagValue("GPS_LONG", item);
            if (lngStr.isBlank()) lngStr = getTagValue("lng", item);

            Double rawLat = latStr.isBlank() ? null : Double.parseDouble(latStr);
            Double rawLng = lngStr.isBlank() ? null : Double.parseDouble(lngStr);

            Double lat = rawLat;
            Double lng = rawLng;
            if (rawLat != null && rawLng != null) {
                double[] converted = GeoCoordinateConverter.tmToWgs84(rawLng, rawLat);
                lat = converted[0];
                lng = converted[1];
            }

            if (!bstopId.isBlank() && !bstopNm.isBlank()) {
                result.add(BusStopSearchDto.builder()
                        .bstopId(bstopId)
                        .bstopName(bstopNm)
                        .bstopNo(bstopNo)
                        .adminNm(adminNm)
                        .latitude(lat)
                        .longitude(lng)
                        .build());
            }
        }
        return result;
    }

    private Document parseXml(String xmlData) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(new InputSource(new StringReader(xmlData)));
    }

    private boolean isErrorResponseXml(Document doc) {
        if (doc.getElementsByTagName("cmmMsgHeader").getLength() > 0
                || doc.getElementsByTagName("returnAuthMsg").getLength() > 0) {
            return true;
        }

        NodeList headerCdNodes = doc.getElementsByTagName("headerCd");
        if (headerCdNodes.getLength() > 0 && headerCdNodes.item(0) != null) {
            String headerCd = headerCdNodes.item(0).getTextContent().trim();
            if (!headerCd.isEmpty() && !"0".equals(headerCd) && !"00".equals(headerCd)) {
                return true;
            }
        }

        NodeList resultCodeNodes = doc.getElementsByTagName("resultCode");
        if (resultCodeNodes.getLength() > 0 && resultCodeNodes.item(0) != null) {
            String resultCode = resultCodeNodes.item(0).getTextContent().trim();
            if (!resultCode.isEmpty() && !"0".equals(resultCode) && !"00".equals(resultCode)) {
                return true;
            }
        }

        return false;
    }

    private String getTagValue(String tag, Element element) {
        NodeList nodeList = element.getElementsByTagName(tag);
        if (nodeList.getLength() > 0 && nodeList.item(0) != null) {
            return nodeList.item(0).getTextContent().trim();
        }
        return "";
    }

    private static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Set<Object> seen = ConcurrentHashMap.newKeySet();
        return t -> seen.add(keyExtractor.apply(t));
    }
}

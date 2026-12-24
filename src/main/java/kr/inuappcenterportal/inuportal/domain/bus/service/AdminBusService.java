package kr.inuappcenterportal.inuportal.domain.bus.service;

import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteInfoItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteSectionResponseDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteStopDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusStopAliasDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusStopSearchDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusTargetRuleDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.RouteSectionCreateRequest;
import kr.inuappcenterportal.inuportal.domain.bus.dto.RouteSectionUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.bus.dto.TargetStopRequestDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusRouteSection;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusRouteStop;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusServiceConfig;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusStopAlias;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusTargetRule;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusTargetStop;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusRouteSectionRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusServiceConfigRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusStopAliasRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusTargetRuleRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusTargetStopRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 어드민 버스 노선·정류장·별칭·수집 대상·서비스 ON/OFF 관리 전용 서비스.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class AdminBusService {

    private final BusApiService busApiService;
    private final BusArrivalHistoryRepository busArrivalHistoryRepository;
    private final BusRouteSectionRepository busRouteSectionRepository;
    private final BusTargetStopRepository busTargetStopRepository;
    private final BusTargetRuleRepository busTargetRuleRepository;
    private final BusStopAliasRepository busStopAliasRepository;
    private final BusServiceConfigRepository busServiceConfigRepository;
    private final Clock clock;

    @Transactional
    public boolean updateBusServiceStatus(boolean enabled) {
        BusServiceConfig config = busServiceConfigRepository
                .findByConfigKey(BusQueryService.SERVICE_STATUS_CONFIG_KEY)
                .orElseGet(() -> BusServiceConfig.builder()
                        .configKey(BusQueryService.SERVICE_STATUS_CONFIG_KEY)
                        .configValue(String.valueOf(enabled))
                        .description("실시간 버스 도착 정보 수집 및 서비스 동작 여부")
                        .build());

        config.updateValue(String.valueOf(enabled));
        busServiceConfigRepository.save(config);
        return enabled;
    }

    public List<BusStopSearchDto> searchBusStops(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }

        String trimmed = keyword.trim();
        List<BusStopSearchDto> results = new ArrayList<>(busApiService.searchBusStops(trimmed));

        List<BusStopAlias> aliases = busStopAliasRepository.findAll();
        for (BusStopAlias a : aliases) {
            boolean matches = (a.getBstopId() != null && a.getBstopId().contains(trimmed))
                    || (a.getBstopName() != null && a.getBstopName().contains(trimmed))
                    || (a.getStopAlias() != null && a.getStopAlias().contains(trimmed));

            if (matches) {
                boolean alreadyExists = results.stream().anyMatch(r -> r.getBstopId().equals(a.getBstopId()));
                if (!alreadyExists) {
                    results.add(0, BusStopSearchDto.builder()
                            .bstopId(a.getBstopId())
                            .bstopName(a.getBstopName())
                            .stopAlias(a.getStopAlias())
                            .build());
                }
            }
        }

        return results.stream()
                .filter(distinctByKey(BusStopSearchDto::getBstopId))
                .map(s -> {
                    String alias = busStopAliasRepository.findByBstopId(s.getBstopId())
                            .map(BusStopAlias::getStopAlias)
                            .orElse(s.getStopAlias());
                    return BusStopSearchDto.builder()
                            .bstopId(s.getBstopId())
                            .bstopName(s.getBstopName())
                            .bstopNo(s.getBstopNo())
                            .adminNm(s.getAdminNm())
                            .latitude(s.getLatitude())
                            .longitude(s.getLongitude())
                            .stopAlias(alias)
                            .build();
                })
                .collect(Collectors.toList());
    }

    @Transactional
    public BusStopAliasDto saveStopAlias(BusStopAliasDto dto) {
        BusStopAlias alias = busStopAliasRepository.findByBstopId(dto.getBstopId())
                .map(existing -> {
                    existing.update(dto.getBstopName(), dto.getStopAlias(), dto.getStopNotice(), dto.getMemo());
                    return existing;
                })
                .orElseGet(() -> BusStopAlias.builder()
                        .bstopId(dto.getBstopId())
                        .bstopName(dto.getBstopName())
                        .stopAlias(dto.getStopAlias())
                        .stopNotice(dto.getStopNotice())
                        .memo(dto.getMemo())
                        .build());

        BusStopAlias saved = busStopAliasRepository.save(alias);
        busTargetStopRepository.findByBstopId(dto.getBstopId())
                .ifPresent(targetStop -> targetStop.updateStopAlias(dto.getStopAlias()));

        return BusStopAliasDto.builder()
                .id(saved.getId())
                .bstopId(saved.getBstopId())
                .bstopName(saved.getBstopName())
                .stopAlias(saved.getStopAlias())
                .stopNotice(saved.getStopNotice())
                .memo(saved.getMemo())
                .build();
    }

    @Transactional
    public void deleteStopAlias(Long id) {
        busStopAliasRepository.deleteById(id);
    }

    @Transactional
    public List<BusTargetRule> getTargetRules() {
        List<BusTargetRule> rules = busTargetRuleRepository.findAll();
        if (rules.isEmpty()) {
            List<BusTargetRule> defaults = List.of(
                    BusTargetRule.builder()
                            .category("go-school").tabName("인입런")
                            .startBstopId("164000395").startStopName("인천대입구역 2번출구").startStopAlias("인입")
                            .endBstopId("164000375, 164000499, 164000386, 164000763")
                            .endBstopName("인천대 자연과학대학, 인천대 공과대학, 인천대 정문(앞), 인천대 송도캠퍼스(기숙사)")
                            .endStopAlias("자연대, 공대, 정문, 기숙사")
                            .targetKeywords("자연대,공대,정문,기숙사,송도캠퍼스,인천대").build(),
                    BusTargetRule.builder()
                            .category("go-school").tabName("인입런")
                            .startBstopId("164000648").startStopName("인천대입구역.롯데몰").startStopAlias("인입")
                            .endBstopId("164000375, 164000499, 164000386, 164000751")
                            .endBstopName("인천대 자연과학대학, 인천대 공과대학, 인천대 정문(앞), 인천대 송도캠퍼스(기숙사)")
                            .endStopAlias("자연대, 공대, 정문, 기숙사")
                            .targetKeywords("자연대,공대,정문,기숙사,송도캠퍼스,인천대").build(),
                    BusTargetRule.builder()
                            .category("go-school").tabName("인입런")
                            .startBstopId("164000396").startStopName("인천대입구역 1번출구").startStopAlias("인입")
                            .endBstopId("164000375, 164000499, 164000386, 164000751")
                            .endBstopName("인천대 자연과학대학, 인천대 공과대학, 인천대 정문(앞), 인천대 송도캠퍼스(기숙사)")
                            .endStopAlias("자연대, 공대, 정문, 기숙사")
                            .targetKeywords("자연대,공대,정문,기숙사,송도캠퍼스,인천대").build(),
                    BusTargetRule.builder()
                            .category("go-school").tabName("지정단런")
                            .startBstopId("164000403").startStopName("지식정보단지역 3번출구").startStopAlias("지정단")
                            .endBstopId("164000376, 164000375")
                            .endBstopName("인천대 공과대학, 인천대 자연과학대학")
                            .endStopAlias("공대, 자연대")
                            .targetKeywords("공대,자연대,인천대").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("인천대 정문")
                            .startBstopId("164000385").startStopName("인천대 정문(길 건너)").startStopAlias("정문")
                            .endBstopId("164000396").endBstopName("인천대입구역 1번출구").endStopAlias("인입")
                            .targetKeywords("인입,인천대입구역").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("인천대 정문")
                            .startBstopId("164000386").startStopName("인천대 정문(앞)").startStopAlias("정문")
                            .endBstopId("164000395").endBstopName("인천대입구역 2번출구").endStopAlias("인입")
                            .targetKeywords("인입,인천대입구역").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("공대/자연대")
                            .startBstopId("164000378").startStopName("인천대 자연과학대학").startStopAlias("자연대")
                            .endBstopId("164000396, 164000404, 164000380")
                            .endBstopName("인천대입구역 1번출구, 지식정보단지역 2번출구, 지식정보단지역")
                            .endStopAlias("인입, 지정단, 지정단")
                            .targetKeywords("인입,지정단,지식정보단지,인천대입구역").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("공대/자연대")
                            .startBstopId("164000377").startStopName("인천대 공과대학").startStopAlias("공대")
                            .endBstopId("164000396, 164000404, 164000380")
                            .endBstopName("인천대입구역 1번출구, 지식정보단지역 2번출구, 지식정보단지역")
                            .endStopAlias("인입, 지정단, 지정단")
                            .targetKeywords("인입,지정단,지식정보단지,인천대입구역").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("기숙사 앞")
                            .startBstopId("164000751").startStopName("인천대 송도캠퍼스(기숙사)").startStopAlias("기숙사")
                            .endBstopId("164000396, 164000395")
                            .endBstopName("인천대입구역 1번출구, 인천대입구역 2번출구")
                            .endStopAlias("인입, 인입")
                            .targetKeywords("인입,인천대입구역").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("1301번")
                            .startBstopId("164000378").startStopName("인천대 자연과학대학").startStopAlias("자연대")
                            .endBstopId("164000349").endBstopName("송도풍림아이원1단지(금호아파트)").endStopAlias("금호아파트")
                            .targetKeywords("금호,풍림,홍대").build(),
                    BusTargetRule.builder()
                            .category("go-home").tabName("1301번")
                            .startBstopId("164000377").startStopName("인천대 공과대학").startStopAlias("공대")
                            .endBstopId("164000034").endBstopName("송도풍림아이원2단지").endStopAlias("풍림2단지")
                            .targetKeywords("금호,풍림,홍대").build()
            );

            busTargetRuleRepository.saveAll(defaults);
            rules = busTargetRuleRepository.findAll();
        }
        return rules;
    }

    @Transactional
    public BusTargetRule saveTargetRule(BusTargetRuleDto dto) {
        BusTargetRule rule;
        if (dto.getId() != null) {
            rule = busTargetRuleRepository.findById(dto.getId())
                    .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 룰입니다. ID=" + dto.getId()));
            rule.update(
                    dto.getCategory(),
                    dto.getTabName(),
                    dto.getStartBstopId(),
                    dto.getStartStopName(),
                    dto.getStartStopAlias(),
                    dto.getEndBstopId(),
                    dto.getEndBstopName(),
                    dto.getEndStopAlias(),
                    dto.getTargetKeywords()
            );
        } else {
            rule = BusTargetRule.builder()
                    .category(dto.getCategory())
                    .tabName(dto.getTabName())
                    .startBstopId(dto.getStartBstopId())
                    .startStopName(dto.getStartStopName())
                    .startStopAlias(dto.getStartStopAlias())
                    .endBstopId(dto.getEndBstopId())
                    .endBstopName(dto.getEndBstopName())
                    .endStopAlias(dto.getEndStopAlias())
                    .targetKeywords(dto.getTargetKeywords())
                    .build();
            rule = busTargetRuleRepository.save(rule);
        }

        syncRuleStopAndAliases(dto);
        return rule;
    }

    @Transactional
    public BusTargetRule updateTargetRule(Long id, BusTargetRuleDto dto) {
        BusTargetRule rule = busTargetRuleRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 규칙 ID입니다: " + id));

        rule.update(
                dto.getCategory(),
                dto.getTabName(),
                dto.getStartBstopId(),
                dto.getStartStopName(),
                dto.getStartStopAlias(),
                dto.getEndBstopId(),
                dto.getEndBstopName(),
                dto.getEndStopAlias(),
                dto.getTargetKeywords()
        );

        syncRuleStopAndAliases(dto);
        return rule;
    }

    @Transactional
    public void deleteTargetRule(Long id) {
        busTargetRuleRepository.deleteById(id);
    }

    @Transactional
    public BusTargetRule addTargetRule(BusTargetRuleDto dto) {
        return saveTargetRule(dto);
    }

    @Transactional
    public List<BusRouteSectionResponseDto> autoSyncRoutes() {
        List<BusTargetRule> rules = getTargetRules();
        List<BusRouteSectionResponseDto> syncedResults = new ArrayList<>();

        Map<String, String[]> noticeBackup = new HashMap<>();
        for (BusRouteSection sec : busRouteSectionRepository.findAll()) {
            String key = sec.getCategory() + ":" + sec.getTabName() + ":" + sec.getRouteNo() + ":"
                    + (sec.getStartBstopId() != null ? sec.getStartBstopId() : "");
            noticeBackup.put(key, new String[]{sec.getBusNotice(), sec.getRouteNotice()});
        }

        busRouteSectionRepository.deleteAll();

        for (BusTargetRule rule : rules) {
            String category = rule.getCategory();
            String tabName = rule.getTabName();
            String startBstopId = rule.getStartBstopId();
            String startStopName = rule.getStartStopName();
            String endBstopId = rule.getEndBstopId();
            String endStopName = rule.getEndBstopName();

            if (!busTargetStopRepository.existsByBstopId(startBstopId)) {
                addTargetStop(TargetStopRequestDto.builder()
                        .bstopId(startBstopId)
                        .bstopName(startStopName)
                        .category(tabName)
                        .build());
            }

            Map<String, String> candidateRoutes = new HashMap<>();
            List<BusRouteInfoItemDto> viaRoutes = busApiService.fetchRoutesViaStation(startBstopId);
            for (BusRouteInfoItemDto vr : viaRoutes) {
                if (vr.getRouteId() != null && !vr.getRouteId().isBlank()) {
                    candidateRoutes.put(vr.getRouteId(), vr.getRouteNo());
                }
            }

            List<BusArrivalItemDto> arrivals = busApiService.fetchBusArrivals(startBstopId);
            if (arrivals != null) {
                for (BusArrivalItemDto arrival : arrivals) {
                    if (arrival.getRouteId() != null && !arrival.getRouteId().isBlank()) {
                        candidateRoutes.putIfAbsent(arrival.getRouteId(), arrival.getRouteNo());
                    }
                }
            }

            for (Map.Entry<String, String> entry : candidateRoutes.entrySet()) {
                String routeId = entry.getKey();
                String routeNo = entry.getValue();

                if (routeId == null || routeId.isBlank() || routeNo == null) {
                    continue;
                }

                try {
                    Thread.sleep(400);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }

                List<BusRouteStopDto> allStops = busApiService.fetchRouteStops(routeId);
                if (allStops.isEmpty()) {
                    continue;
                }

                List<Integer> startCandidates = findStartCandidates(allStops, startBstopId, startStopName);
                if (startCandidates.isEmpty()) {
                    continue;
                }

                Map<Integer, String> endCandidates = findEndCandidates(allStops, endBstopId, endStopName);

                int bestStartIdx = -1;
                int bestEndIdx = -1;
                int maxDistance = -1;
                String matchedEndStopName = endStopName;

                for (int sIdx : startCandidates) {
                    for (Map.Entry<Integer, String> eEntry : endCandidates.entrySet()) {
                        int eIdx = eEntry.getKey();
                        if (eIdx > sIdx) {
                            int dist = eIdx - sIdx;
                            if (dist <= 25 && dist > maxDistance) {
                                maxDistance = dist;
                                bestStartIdx = sIdx;
                                bestEndIdx = eIdx;
                                matchedEndStopName = eEntry.getValue();
                            }
                        }
                    }
                }

                if (bestEndIdx != -1 && bestEndIdx > bestStartIdx) {
                    String sectionName = String.format("%s - %s번", tabName, routeNo);
                    List<BusRouteStopDto> slicedDto = allStops.subList(bestStartIdx, bestEndIdx + 1);

                    String key = category + ":" + tabName + ":" + routeNo + ":" + (startBstopId != null ? startBstopId : "");
                    String[] backedNotices = noticeBackup.get(key);
                    String busNotice = backedNotices != null ? backedNotices[0] : null;
                    String routeNotice = backedNotices != null ? backedNotices[1] : null;

                    if (busNotice == null || busNotice.isBlank()) {
                        String allocGap = busApiService.fetchAllocGap(routeId);
                        if (allocGap != null) {
                            busNotice = allocGap;
                        }
                    }

                    if (routeNotice == null || routeNotice.isBlank()) {
                        routeNotice = defaultRouteNotice(category, routeNo);
                    }

                    BusRouteSection section = BusRouteSection.builder()
                            .sectionName(sectionName)
                            .category(category)
                            .tabName(tabName)
                            .routeNo(routeNo)
                            .routeId(routeId)
                            .startBstopId(startBstopId)
                            .startBstopName(startStopName)
                            .endBstopId(endBstopId)
                            .endBstopName(matchedEndStopName)
                            .busNotice(busNotice)
                            .routeNotice(routeNotice)
                            .build();

                    List<BusRouteStop> routeStops = new ArrayList<>();
                    int seq = 1;
                    for (BusRouteStopDto stopDto : slicedDto) {
                        routeStops.add(BusRouteStop.builder()
                                .seq(seq++)
                                .bstopId(stopDto.getBstopId())
                                .bstopName(stopDto.getBstopName())
                                .latitude(stopDto.getLatitude())
                                .longitude(stopDto.getLongitude())
                                .build());
                    }

                    section.updateStops(routeStops);
                    BusRouteSection saved = busRouteSectionRepository.save(section);
                    syncedResults.add(BusRouteSectionResponseDto.from(saved));
                }
            }
        }

        return syncedResults;
    }

    @Transactional
    public BusRouteSectionResponseDto updateRouteSection(Long id, RouteSectionUpdateRequest request) {
        BusRouteSection section = busRouteSectionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 노선 구간 ID입니다: " + id));

        section.updateSectionInfo(
                request.getSectionName(),
                request.getCategory(),
                request.getTabName(),
                request.getBusNotice(),
                request.getRouteNotice()
        );

        return BusRouteSectionResponseDto.from(section);
    }

    @Transactional
    public void deleteRouteSection(Long id) {
        busRouteSectionRepository.deleteById(id);
    }

    @Transactional
    public BusRouteSectionResponseDto createOrUpdateRouteSection(RouteSectionCreateRequest request) {
        Optional<BusRouteSection> existingOpt = busRouteSectionRepository
                .findByRouteNoAndCategoryAndTabName(request.getRouteNo(), request.getCategory(), request.getTabName());

        BusRouteSection section = existingOpt.orElseGet(() -> BusRouteSection.builder()
                .sectionName(request.getSectionName())
                .category(request.getCategory())
                .tabName(request.getTabName())
                .routeNo(request.getRouteNo())
                .startBstopName(request.getStartStop())
                .endBstopName(request.getEndStop())
                .busNotice(request.getBusNotice())
                .routeNotice(request.getRouteNotice())
                .build());

        if (section.getRouteId() != null && !section.getRouteId().isBlank()) {
            List<BusRouteStopDto> allStops = busApiService.fetchRouteStops(section.getRouteId());
            List<BusRouteStop> slicedStops = sliceStopsByStartAndEnd(allStops, request.getStartStop(), request.getEndStop());
            section.updateStops(slicedStops);
        }

        BusRouteSection saved = busRouteSectionRepository.save(section);
        return BusRouteSectionResponseDto.from(saved);
    }

    @Transactional
    public int cleanupOldArrivalHistory(int weeks) {
        LocalDateTime cutoffDate = LocalDateTime.now(clock).minusWeeks(weeks > 0 ? weeks : 4);
        return busArrivalHistoryRepository.deleteByCreateDateBefore(cutoffDate);
    }

    @Transactional
    public BusTargetStop addTargetStop(TargetStopRequestDto request) {
        BusTargetStop targetStop = busTargetStopRepository.findByBstopId(request.getBstopId())
                .orElseGet(() -> BusTargetStop.builder()
                        .bstopId(request.getBstopId())
                        .bstopName(request.getBstopName())
                        .stopAlias(request.getStopAlias())
                        .category(request.getCategory())
                        .isActive(true)
                        .build());
        return busTargetStopRepository.save(targetStop);
    }

    public List<BusTargetStop> getTargetStops() {
        return busTargetStopRepository.findByIsActiveTrue();
    }

    private void syncRuleStopAndAliases(BusTargetRuleDto dto) {
        if (dto.getStartBstopId() != null && !busTargetStopRepository.existsByBstopId(dto.getStartBstopId())) {
            addTargetStop(TargetStopRequestDto.builder()
                    .bstopId(dto.getStartBstopId())
                    .bstopName(dto.getStartStopName())
                    .stopAlias(dto.getStartStopAlias())
                    .category(dto.getTabName())
                    .build());
        }
        if (dto.getStartBstopId() != null && dto.getStartStopAlias() != null && !dto.getStartStopAlias().isBlank()) {
            saveStopAlias(BusStopAliasDto.builder()
                    .bstopId(dto.getStartBstopId())
                    .bstopName(dto.getStartStopName())
                    .stopAlias(dto.getStartStopAlias())
                    .memo(dto.getTabName() + " 출발 정류장")
                    .build());
        }
        if (dto.getEndBstopId() != null && dto.getEndStopAlias() != null && !dto.getEndStopAlias().isBlank()) {
            saveStopAlias(BusStopAliasDto.builder()
                    .bstopId(dto.getEndBstopId())
                    .bstopName(dto.getEndBstopName())
                    .stopAlias(dto.getEndStopAlias())
                    .memo(dto.getTabName() + " 도착 정류장")
                    .build());
        }
    }

    private List<Integer> findStartCandidates(List<BusRouteStopDto> allStops, String startBstopId, String startStopName) {
        List<Integer> startCandidates = new ArrayList<>();
        for (int i = 0; i < allStops.size(); i++) {
            BusRouteStopDto s = allStops.get(i);
            if (startBstopId != null && !startBstopId.isBlank() && startBstopId.equals(s.getBstopId())) {
                startCandidates.add(i);
            }
        }
        if (startCandidates.isEmpty() && (startBstopId == null || startBstopId.isBlank())
                && startStopName != null && !startStopName.isBlank()) {
            for (int i = 0; i < allStops.size(); i++) {
                BusRouteStopDto s = allStops.get(i);
                if (s.getBstopName() != null && s.getBstopName().contains(startStopName)) {
                    startCandidates.add(i);
                }
            }
        }
        return startCandidates;
    }

    private Map<Integer, String> findEndCandidates(List<BusRouteStopDto> allStops, String endBstopId, String endStopName) {
        Map<Integer, String> endCandidates = new HashMap<>();
        if (endBstopId != null && !endBstopId.isBlank()) {
            List<String> targetIds = Arrays.stream(endBstopId.split(","))
                    .map(String::trim)
                    .filter(id -> !id.isBlank())
                    .collect(Collectors.toList());

            for (int i = 0; i < allStops.size(); i++) {
                BusRouteStopDto s = allStops.get(i);
                if (s.getBstopId() != null && targetIds.contains(s.getBstopId())) {
                    endCandidates.put(i, s.getBstopName());
                }
            }
        } else if (endStopName != null && !endStopName.isBlank()) {
            List<String> targetNames = Arrays.stream(endStopName.split(","))
                    .map(String::trim)
                    .filter(n -> !n.isBlank())
                    .collect(Collectors.toList());

            for (int i = 0; i < allStops.size(); i++) {
                BusRouteStopDto s = allStops.get(i);
                if (s.getBstopName() != null) {
                    for (String tn : targetNames) {
                        if (s.getBstopName().contains(tn)) {
                            endCandidates.put(i, s.getBstopName());
                            break;
                        }
                    }
                }
            }
        }
        return endCandidates;
    }

    private String defaultRouteNotice(String category, String routeNo) {
        if (!"go-home".equals(category)) {
            return null;
        }
        return switch (routeNo) {
            case "8" -> "공대 → 자연대 → 정문 → 인입";
            case "6-1" -> "공대 → 자연대 → 지정단 2번출구";
            case "6" -> "많이 돌아가는 노선이니 주의하세요!";
            case "1301" -> "공대/자연대 → 인천논현 → 부천시청 → 홍대입구";
            default -> null;
        };
    }

    private List<BusRouteStop> sliceStopsByStartAndEnd(List<BusRouteStopDto> allStops, String startStop, String endStop) {
        if (allStops == null || allStops.isEmpty()) {
            return List.of();
        }

        List<Integer> startCandidates = new ArrayList<>();
        if (startStop != null && !startStop.isBlank()) {
            for (int i = 0; i < allStops.size(); i++) {
                BusRouteStopDto stop = allStops.get(i);
                if (stop.getBstopId() != null && stop.getBstopId().equals(startStop)) {
                    startCandidates.add(i);
                }
            }
            if (startCandidates.isEmpty()) {
                for (int i = 0; i < allStops.size(); i++) {
                    BusRouteStopDto stop = allStops.get(i);
                    if (stop.getBstopName() != null && stop.getBstopName().contains(startStop)) {
                        startCandidates.add(i);
                    }
                }
            }
        } else {
            startCandidates.add(0);
        }

        List<Integer> endCandidates = new ArrayList<>();
        if (endStop != null && !endStop.isBlank()) {
            for (int i = 0; i < allStops.size(); i++) {
                BusRouteStopDto stop = allStops.get(i);
                if (stop.getBstopId() != null && stop.getBstopId().equals(endStop)) {
                    endCandidates.add(i);
                }
            }
            if (endCandidates.isEmpty()) {
                for (int i = 0; i < allStops.size(); i++) {
                    BusRouteStopDto stop = allStops.get(i);
                    if (stop.getBstopName() != null && stop.getBstopName().contains(endStop)) {
                        endCandidates.add(i);
                    }
                }
            }
        } else {
            endCandidates.add(allStops.size() - 1);
        }

        int bestStart = 0;
        int bestEnd = allStops.size() - 1;
        int maxDistance = -1;

        for (int sIdx : startCandidates) {
            for (int eIdx : endCandidates) {
                if (eIdx > sIdx) {
                    int dist = eIdx - sIdx;
                    if (dist > maxDistance) {
                        maxDistance = dist;
                        bestStart = sIdx;
                        bestEnd = eIdx;
                    }
                }
            }
        }

        List<BusRouteStop> sliced = new ArrayList<>();
        int seq = 1;
        for (int i = bestStart; i <= bestEnd && i < allStops.size(); i++) {
            BusRouteStopDto dto = allStops.get(i);
            sliced.add(BusRouteStop.builder()
                    .seq(seq++)
                    .bstopId(dto.getBstopId())
                    .bstopName(dto.getBstopName())
                    .latitude(dto.getLatitude())
                    .longitude(dto.getLongitude())
                    .build());
        }
        return sliced;
    }

    private static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Set<Object> seen = ConcurrentHashMap.newKeySet();
        return t -> seen.add(keyExtractor.apply(t));
    }
}

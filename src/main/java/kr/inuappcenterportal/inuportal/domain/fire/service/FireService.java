package kr.inuappcenterportal.inuportal.domain.fire.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.fire.dto.FireListResponseDto;
import kr.inuappcenterportal.inuportal.domain.fire.dto.FirePageResponseDto;
import kr.inuappcenterportal.inuportal.domain.fire.dto.FireRatingDto;
import kr.inuappcenterportal.inuportal.domain.fire.dto.FireResponseDto;
import kr.inuappcenterportal.inuportal.domain.fire.model.Fire;
import kr.inuappcenterportal.inuportal.domain.fire.repository.FireRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Objects;


@Service
@RequiredArgsConstructor
@Slf4j
public class FireService {
    private final WebClient webClient;
    private final FireRepository fireRepository;

    @Value("${aiGenerateUrl}")
    private String generateUrl;

    @Value("${aiRatingUrl}")
    private String ratingUrl;

    @Transactional
    public FireResponseDto drawImage(Member member, String prompt) throws JsonProcessingException {
        HashMap<String,Object > body = new HashMap<>();
        body.put("u_id",member.getId());
        body.put("prompt",prompt);
        ObjectMapper objectMapper = new ObjectMapper();
        String requestBody = objectMapper.writeValueAsString(body);
        log.info("횃불이 ai 이미지 생성 요청 파라미터 :{}",prompt);
        FireResponseDto fireResponseDto =webClient.post()
                .uri(generateUrl)
                .headers(httpHeaders -> httpHeaders.set("Content-Type","application/json"))
                .bodyValue(requestBody)
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, clientResponse -> Mono.just(new MyException(MyErrorCode.AI_IMAGE_GENERATING)))
                .bodyToMono(FireResponseDto.class)
                .block();
        Fire fire = Fire.builder().requestId(fireResponseDto.getRequest_id()).prompt(prompt).memberId(member.getId()).build();
        fireRepository.save(fire);
        fireResponseDto.setTimePlus2();
        return fireResponseDto;
    }



    @Transactional(readOnly = true)
    public FirePageResponseDto getFireImageList(Member member, int page){
        Pageable pageable = PageRequest.of(page>0?--page:page,4);
        Page<Fire> fires = fireRepository.findByMemberIdOrderByIdDesc(member.getId(),pageable);
        List<FireListResponseDto> fireListResponseDto = fires.getContent().stream().map(FireListResponseDto::of).toList();
        return FirePageResponseDto.of(fires.getTotalPages(), fires.getTotalElements(), fireListResponseDto);
    }

    @Transactional
    public void rating(Member member, FireRatingDto fireRatingDto) throws JsonProcessingException {
        Fire fire = fireRepository.findByRequestId(fireRatingDto.getReq_id()).orElseThrow(()->new MyException(MyErrorCode.IMAGE_NOT_FOUND));
        if (member == null || !Objects.equals(fire.getMemberId(), member.getId())) {
            throw new MyException(MyErrorCode.HAS_NOT_FIRE_AUTHORIZATION);
        }
        if (Boolean.TRUE.equals(fire.getIsRated())) {
            throw new MyException(MyErrorCode.RATED_IMAGE);
        }
        fire.rate();
        fireRatingDto.setU_id(member.getId());
        ObjectMapper objectMapper = new ObjectMapper();
        String body = objectMapper.writeValueAsString(fireRatingDto);
        webClient.post()
                .uri(ratingUrl)
                .headers(httpHeaders -> httpHeaders.set("Content-Type","application/json"))
                .bodyValue(body)
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, clientResponse -> Mono.just(new MyException(MyErrorCode.BAD_REQUEST_FIRE_AI)))
                .bodyToMono(String.class)
                .block();
    }



}

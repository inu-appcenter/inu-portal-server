package kr.inuappcenterportal.inuportal.domain.member.dto;

import lombok.Builder;

/**
 * 동명이인 구분이 가능한 실명/닉네임 친구 검색 후보 DTO.
 */
@Builder
public record FriendSearchCandidateResponseDto(
        Long memberId,
        String realName,
        String nickname,
        String studentId,
        String department,
        Long fireId,
        String friendStatus,
        Long friendId
) {
}

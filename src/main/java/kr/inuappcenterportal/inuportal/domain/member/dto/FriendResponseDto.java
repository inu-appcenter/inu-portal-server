package kr.inuappcenterportal.inuportal.domain.member.dto;

import lombok.Builder;

/**
 * @param friendId friend 엔티티의 ID
 * @param department 친구의 학과명 (한국어)
 * @param realName 친구의 실명 (미등록 시 표시 이름 폴백)
 */
public record FriendResponseDto(Long friendId, Long friendMemberId, String nickname, String realName, String studentId, Long fireId,
                                String friendAlias, String department) {
    @Builder
    public FriendResponseDto {
    }

    public FriendResponseDto(Long friendId, Long friendMemberId, String nickname, String studentId, Long fireId,
                             String friendAlias, String department) {
        this(friendId, friendMemberId, nickname, nickname, studentId, fireId, friendAlias, department);
    }
}

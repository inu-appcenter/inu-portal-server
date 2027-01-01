package kr.inuappcenterportal.inuportal.domain.member.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

@Schema(description = "주변 친구 조회 응답 DTO")
public record NearbyFriendResponseDto(
        @Schema(description = "회원 고유 ID", example = "42")
        Long memberId,

        @Schema(description = "표시 이름 (실명 우선, 없으면 닉네임)", example = "홍길동")
        String nickname,

        @Schema(description = "실명 (미등록 시 표시 이름 폴백)", example = "홍길동")
        String realName,

        @Schema(description = "마스킹된 학번", example = "2022***43")
        String studentId,

        @Schema(description = "학과명", example = "컴퓨터공학부")
        String department,

        @Schema(description = "횃불이 이미지 번호", example = "3")
        Long fireId,

        @Schema(description = "거리(미터)", example = "87")
        Long distanceMeters
) {
    @Builder
    public NearbyFriendResponseDto {
    }

    public NearbyFriendResponseDto(Long memberId, String nickname, String studentId, Long fireId, Long distanceMeters) {
        this(memberId, nickname, nickname, studentId, null, fireId, distanceMeters);
    }
}

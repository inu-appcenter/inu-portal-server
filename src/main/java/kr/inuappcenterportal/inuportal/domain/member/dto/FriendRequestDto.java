package kr.inuappcenterportal.inuportal.domain.member.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class FriendRequestDto {
    // 채팅방 내 익명/실명 불일치 및 동명이인 방지를 위한 선택 필드
    private Long chatRoomMemberId;

    // 동명이인 오배송 방지를 위한 신규 선택 필드
    private Long targetMemberId;

    // 구버전 클라이언트 호환용 닉네임 필드
    private String nickname;
}

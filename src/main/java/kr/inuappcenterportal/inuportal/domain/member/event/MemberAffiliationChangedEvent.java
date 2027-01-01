package kr.inuappcenterportal.inuportal.domain.member.event;

/**
 * 회원의 가입/온보딩/학과변경/신입생전환이 커밋된 뒤
 * 소속 기반 공식 채팅방 자동참여(및 학과 변경 시 이전 소속 방 자동 퇴장)를 처리하기 위한 이벤트.
 */
public record MemberAffiliationChangedEvent(Long memberId, boolean leaveMismatchedDepartmentRooms) {
}

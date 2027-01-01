package kr.inuappcenterportal.inuportal.domain.chat.listener;

import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.domain.member.event.MemberWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatWithdrawalEventListener {

    private final ChatRoomService chatRoomService;

    @EventListener
    public void onMemberWithdrawn(MemberWithdrawnEvent event) {
        log.info("[회원탈퇴] 채팅 참여 정보 정리 시작 memberId={}", event.memberId());
        chatRoomService.leaveAllJoinedRoomsForWithdrawal(event.memberId());
    }
}

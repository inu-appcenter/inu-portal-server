package kr.inuappcenterportal.inuportal.domain.chat.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
public class ChatRoomMemberResponseDto {
    private String nickname;
    private Long chatRoomMemberId;
    private String studentId;
    private Long fireId;
    private boolean isMe;
    private boolean isOwner;
    private boolean isAdmin;
    private String friendAlias;

    @Builder
    public ChatRoomMemberResponseDto(String nickname, Long chatRoomMemberId, String studentId, Long fireId, boolean isMe, boolean isOwner, boolean isAdmin, String friendAlias) {
        this.nickname = nickname;
        this.chatRoomMemberId = chatRoomMemberId;
        this.studentId = studentId;
        this.fireId = fireId;
        this.isMe = isMe;
        this.isOwner = isOwner;
        this.isAdmin = isAdmin;
        this.friendAlias = friendAlias;
    }
}

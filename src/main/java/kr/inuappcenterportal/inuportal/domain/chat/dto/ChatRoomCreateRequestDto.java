package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ChatRoomCreateRequestDto {
    public static final int DEFAULT_MAX_CAPACITY = 500;

    @NotBlank(message = "채팅방 제목은 필수입니다.")
    private String title;

    private Integer maxCapacity;

    // 구버전 클라이언트 호환용 선택 필드 (identityMode가 없을 때 사용)
    private Boolean isAnonymous;

    // 신규 클라이언트용 표시 정체성 모드 (ANONYMOUS, NICKNAME, REAL_NAME)
    private ChatIdentityMode identityMode;

    @NotNull(message = "채팅방 유형은 필수입니다.")
    private ChatRoomType type;

    private String description;

    private String thumbnailUrl;

    public int getResolvedMaxCapacity() {
        if (this.maxCapacity != null && this.maxCapacity >= 2) {
            return this.maxCapacity;
        }
        return DEFAULT_MAX_CAPACITY;
    }

    public ChatIdentityMode resolveIdentityMode() {
        if (this.type == ChatRoomType.PERSONAL) {
            return ChatIdentityMode.REAL_NAME;
        }
        if (this.identityMode != null) {
            return this.identityMode;
        }
        if (this.isAnonymous != null) {
            return this.isAnonymous ? ChatIdentityMode.ANONYMOUS : ChatIdentityMode.NICKNAME;
        }
        throw new MyException(MyErrorCode.INVALID_INPUT);
    }
}

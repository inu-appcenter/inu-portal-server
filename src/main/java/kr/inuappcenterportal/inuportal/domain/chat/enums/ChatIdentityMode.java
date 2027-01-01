package kr.inuappcenterportal.inuportal.domain.chat.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ChatIdentityMode {
    ANONYMOUS("익명"),
    NICKNAME("닉네임"),
    REAL_NAME("실명");

    private final String description;

    public boolean isAnonymous() {
        return this == ANONYMOUS;
    }
}

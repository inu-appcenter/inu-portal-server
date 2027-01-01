package kr.inuappcenterportal.inuportal.domain.chat.enums;

public enum ChatNotificationMode {
    NORMAL,
    SILENT,
    OFF;

    public static ChatNotificationMode resolveEffective(
            ChatNotificationMode globalMode,
            ChatNotificationMode roomMode
    ) {
        ChatNotificationMode g = globalMode != null ? globalMode : NORMAL;
        ChatNotificationMode r = roomMode != null ? roomMode : NORMAL;
        if (g == OFF || r == OFF) {
            return OFF;
        }
        if (g == SILENT || r == SILENT) {
            return SILENT;
        }
        return NORMAL;
    }
}

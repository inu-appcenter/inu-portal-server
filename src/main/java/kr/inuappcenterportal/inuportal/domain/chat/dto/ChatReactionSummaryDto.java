package kr.inuappcenterportal.inuportal.domain.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatReactionSummaryDto {
    private String emoji;
    private long count;
    private boolean reactedByMe;
}

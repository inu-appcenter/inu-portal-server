package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DataProposalRejectRequestDto {

    @Size(max = 500, message = "거절 사유는 500자 이하로 입력해주세요.")
    private String reviewNote;
}

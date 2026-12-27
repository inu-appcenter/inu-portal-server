package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Map;

@Getter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DataProposalApproveRequestDto {

    private Map<String, Object> overrideValue;

    @Size(max = 500, message = "검토 메모는 500자 이하로 입력해주세요.")
    private String reviewNote;
}

package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DataVerifyTriggerRequestDto {

    private String targetKey;
    private String domain;
    private Boolean force;
}

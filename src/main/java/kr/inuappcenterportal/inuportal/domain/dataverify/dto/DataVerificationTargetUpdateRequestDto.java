package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class DataVerificationTargetUpdateRequestDto {

    private String strategy;

    @Min(0)
    private Long rotationCursor;

    @Min(1)
    @Max(100)
    private Integer batchSize;

    private String sourceSpecsJson;

    @Min(1)
    @Max(20)
    private Integer maxPages;

    @Min(1)
    @Max(365)
    private Integer intervalDays;

    private Boolean enabled;

    private Boolean deepVerifyEnabled;

    @Min(1)
    @Max(5)
    private Integer deepVerifyMaxItems;
}

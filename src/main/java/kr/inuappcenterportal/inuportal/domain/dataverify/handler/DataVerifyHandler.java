package kr.inuappcenterportal.inuportal.domain.dataverify.handler;

import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;

import java.util.List;
import java.util.Map;

/**
 * 도메인별 검증 스키마·지침·현재 스냅샷·승인 반영 로직을 캡슐화하는 확장 인터페이스.
 * 새 도메인(졸업요건, 동아리 등) 추가 시 inu-agent-core 수정 없이 이 인터페이스 구현체만 등록한다.
 */
public interface DataVerifyHandler {

    String domain();

    Map<String, Object> itemSchema();

    String instructions();

    List<Map<String, Object>> loadCurrentItems();

    void applyProposal(Member admin, DataProposal proposal, Map<String, Object> overrideValue);
}

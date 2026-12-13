package kr.inuappcenterportal.inuportal.domain.agent.recipe;

/** 에이전트가 만든 예약 작업(레시피)을 담는 AgentReminder 종류. 실행은 에이전트 서버가 맡는다. */
public final class AgentRecipe {
    public static final String TARGET_TOOL = "AGENT_RECIPE";
    public static final int MAX_PER_MEMBER = 5; // 회원당 에이전트 작업 수(에이전트 서버 MAX_JOBS_PER_MEMBER와 같게)

    // 목록 응답의 lastStatus 값
    public static final String STATUS_SENT = "SENT";        // 알림 보냄
    public static final String STATUS_EMPTY = "EMPTY";      // 새 항목 없음(보내지 않음)
    public static final String STATUS_ERROR = "ERROR";      // 이번 실행 실패(다음 실행에 다시 시도)
    public static final String STATUS_STOPPED = "STOPPED";  // 연속 실패로 멈춤

    private AgentRecipe() {}

    public static boolean is(String targetTool) {
        return targetTool != null && TARGET_TOOL.equalsIgnoreCase(targetTool.trim());
    }
}

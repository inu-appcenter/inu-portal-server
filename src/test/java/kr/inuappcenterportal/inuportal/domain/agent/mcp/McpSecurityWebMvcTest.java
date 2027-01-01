package kr.inuappcenterportal.inuportal.domain.agent.mcp;

import kr.inuappcenterportal.inuportal.domain.agent.tool.AgentToolRegistry;
import kr.inuappcenterportal.inuportal.global.config.CustomResourceResolver;
import kr.inuappcenterportal.inuportal.global.config.SecurityConfig;
import kr.inuappcenterportal.inuportal.global.config.TokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(McpController.class)
@MockBean(JpaMetamodelMappingContext.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "agent.server.internal-secret=test-mcp-secret")
class McpSecurityWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CustomResourceResolver customResourceResolver;

    @MockBean
    private TokenProvider tokenProvider;

    @MockBean
    private AgentToolRegistry agentToolRegistry;

    private void givenToken(String token, String role) {
        given(tokenProvider.resolveToken(any())).willReturn(token);
        given(tokenProvider.validateToken(token)).willReturn(true);
        given(tokenProvider.getAuthentication(token)).willReturn(
                new UsernamePasswordAuthenticationToken("user", "", List.of(new SimpleGrantedAuthority(role))));
    }

    @Test
    @DisplayName("GET /mcp 인증 정보 없으면 401")
    void getMcp_anonymousUnauthorized() throws Exception {
        mockMvc.perform(get("/mcp"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/mcp 인증 정보 없으면 401")
    void postApiMcp_anonymousUnauthorized() throws Exception {
        mockMvc.perform(post("/api/mcp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("잘못된 X-Internal-Secret은 401")
    void mcp_wrongInternalSecretUnauthorized() throws Exception {
        mockMvc.perform(get("/mcp").header("X-Internal-Secret", "wrong-secret"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("유효한 X-Internal-Secret은 200")
    void mcp_validInternalSecretAllowed() throws Exception {
        given(agentToolRegistry.getAllTools()).willReturn(List.of());

        mockMvc.perform(get("/mcp").header("X-Internal-Secret", "test-mcp-secret"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("유효한 Auth JWT(ROLE_USER)는 200")
    void mcp_validJwtAllowed() throws Exception {
        givenToken("user-token", "ROLE_USER");
        given(agentToolRegistry.getAllTools()).willReturn(List.of());

        mockMvc.perform(get("/mcp").header("Auth", "user-token"))
                .andExpect(status().isOk());
    }
}

package com.sourcelock.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sourcelock.backend.client.AiServiceClient;
import com.sourcelock.backend.client.AiServiceClient.AskResult;
import com.sourcelock.backend.client.AiServiceClient.IngestResult;
import com.sourcelock.backend.client.AiServiceClient.SourceItem;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class DocumentAndAskTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AiServiceClient aiServiceClient;

    @Test
    void adminCanUploadPdfDocxAndTxtWithAllowedGroups() throws Exception {
        String adminToken = login("admin", "test-admin-password");
        when(aiServiceClient.ingest(anyString(), any(), anyList()))
                .thenAnswer(inv -> new IngestResult(inv.getArgument(0), 2, inv.getArgument(2)));

        for (String name : List.of("q1.pdf", "handbook.docx", "notes.txt")) {
            MockMultipartFile file = new MockMultipartFile(
                    "file", name, MediaType.APPLICATION_OCTET_STREAM_VALUE, "sample content".getBytes(StandardCharsets.UTF_8));

            mockMvc.perform(multipart("/documents/upload")
                            .file(file)
                            .param("groups", "Finance", "employee")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.document").value(name))
                    .andExpect(jsonPath("$.groups[0]").value("finance"))
                    .andExpect(jsonPath("$.groups[1]").value("employee"));
        }
    }

    @Test
    void nonAdminCannotUploadDocuments() throws Exception {
        String employeeToken = login("employee", "test-employee-password");
        String financeToken = login("finance", "test-finance-password");
        MockMultipartFile file = new MockMultipartFile(
                "file", "secret.txt", MediaType.TEXT_PLAIN_VALUE, "secret".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/documents/upload")
                        .file(file)
                        .param("groups", "finance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(multipart("/documents/upload")
                        .file(file)
                        .param("groups", "finance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken))
                .andExpect(status().isForbidden());

        verifyNoInteractions(aiServiceClient);
    }

    @Test
    void uploadRejectsUnsupportedFileExtensionAndEmptyGroups() throws Exception {
        String adminToken = login("admin", "test-admin-password");

        MockMultipartFile badFile = new MockMultipartFile(
                "file", "malware.exe", MediaType.APPLICATION_OCTET_STREAM_VALUE, "MZ".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/documents/upload")
                        .file(badFile)
                        .param("groups", "finance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        MockMultipartFile txtFile = new MockMultipartFile(
                "file", "notes.txt", MediaType.TEXT_PLAIN_VALUE, "hello".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/documents/upload")
                        .file(txtFile)
                        .param("groups", "   ")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(aiServiceClient);
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "notes.txt", MediaType.TEXT_PLAIN_VALUE, "hello".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/documents/upload").file(file).param("groups", "employee"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\": \"What is the budget?\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @SuppressWarnings("unchecked")
    void employeeCannotRetrieveFinanceDocumentsEvenIfSpoofingGroupsInBody() throws Exception {
        String employeeToken = login("employee", "test-employee-password");
        String financeToken = login("finance", "test-finance-password");

        when(aiServiceClient.ask(anyString(), anyList(), anyString())).thenAnswer(inv -> {
            List<String> groups = inv.getArgument(1);
            if (groups.contains("finance")) {
                return new AskResult(
                        "Q4 bonus pool is 100k [q4-finance.pdf, page 1].",
                        List.of(new SourceItem("q4-finance.pdf", "page 1")));
            }
            return new AskResult("I don't know: no accessible documents.", List.of());
        });

        // Employee attempts to spoof "groups": ["finance"] in the request body
        mockMvc.perform(post("/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question": "What is the Q4 bonus pool?", "groups": ["finance"], "mode": "semantic"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("I don't know: no accessible documents."))
                .andExpect(jsonPath("$.sources.length()").value(0));

        ArgumentCaptor<List<String>> groupsCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> modeCaptor = ArgumentCaptor.forClass(String.class);
        verify(aiServiceClient).ask(anyString(), groupsCaptor.capture(), modeCaptor.capture());
        assertThat(groupsCaptor.getValue()).containsExactly("employee");
        assertThat(modeCaptor.getValue()).isEqualTo("semantic");

        // Finance user can retrieve the finance document
        mockMvc.perform(post("/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"question": "What is the Q4 bonus pool?"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Q4 bonus pool is 100k [q4-finance.pdf, page 1]."))
                .andExpect(jsonPath("$.sources[0].document").value("q4-finance.pdf"));
    }

    private String login(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(new LoginPayload(username, password));
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private record LoginPayload(String username, String password) {
    }
}

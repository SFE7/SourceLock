package com.sourcelock.backend;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sourcelock.backend.client.AiServiceClient;
import com.sourcelock.backend.client.AiServiceClient.AskResult;
import com.sourcelock.backend.client.AiServiceClient.SourceItem;
import com.sourcelock.backend.repository.ConversationRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class ConversationAndFeedbackTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ConversationRepository conversationRepository;

    @MockitoBean
    private AiServiceClient aiServiceClient;

    @BeforeEach
    void setUp() {
        conversationRepository.deleteAll();
    }

    @Test
    void askSavesConversationAnswerAndSourcesAndSupportsFollowUps() throws Exception {
        String employeeToken = login("employee", "test-employee-password");

        when(aiServiceClient.ask(anyString(), anyList(), anyString())).thenReturn(
                new AskResult("Office opens at 9am [handbook.txt, chunk 1].",
                        List.of(new SourceItem("handbook.txt", "chunk 1"))),
                new AskResult("It closes at 6pm [handbook.txt, chunk 2].",
                        List.of(new SourceItem("handbook.txt", "chunk 2"))));

        MvcResult first = mockMvc.perform(post("/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\": \"When does the office open?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").isNumber())
                .andExpect(jsonPath("$.messageId").isNumber())
                .andExpect(jsonPath("$.answer").value("Office opens at 9am [handbook.txt, chunk 1]."))
                .andExpect(jsonPath("$.sources[0].document").value("handbook.txt"))
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(first.getResponse().getContentAsString());
        long conversationId = firstJson.get("conversationId").asLong();

        mockMvc.perform(post("/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\": \"When does it close?\", \"conversationId\": " + conversationId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value(conversationId));

        mockMvc.perform(get("/conversations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(conversationId))
                .andExpect(jsonPath("$[0].title").value("When does the office open?"))
                .andExpect(jsonPath("$[0].messageCount").value(2));

        mockMvc.perform(get("/conversations/" + conversationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].question").value("When does the office open?"))
                .andExpect(jsonPath("$.messages[0].sources[0].location").value("chunk 1"))
                .andExpect(jsonPath("$.messages[1].question").value("When does it close?"))
                .andExpect(jsonPath("$.messages[1].sources[0].location").value("chunk 2"));
    }

    @Test
    void ownerCanRateThumbsUpAndDownWithOptionalComment() throws Exception {
        String financeToken = login("finance", "test-finance-password");
        when(aiServiceClient.ask(anyString(), anyList(), anyString())).thenReturn(
                new AskResult("Q4 budget is 500k.", List.of(new SourceItem("budget.pdf", "page 2"))));

        MvcResult result = mockMvc.perform(post("/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\": \"What is the Q4 budget?\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        long conversationId = json.get("conversationId").asLong();
        long messageId = json.get("messageId").asLong();

        // Thumbs up without comment
        mockMvc.perform(post("/messages/" + messageId + "/feedback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\": \"UP\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value("UP"))
                .andExpect(jsonPath("$.comment").doesNotExist())
                .andExpect(jsonPath("$.ratedAt").isNotEmpty());

        // Update to thumbs down with comment
        mockMvc.perform(post("/messages/" + messageId + "/feedback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\": \"DOWN\", \"comment\": \"Missing breakdown by dept\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value("DOWN"))
                .andExpect(jsonPath("$.comment").value("Missing breakdown by dept"));

        // Verify persisted on conversation detail
        mockMvc.perform(get("/conversations/" + conversationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].rating").value("DOWN"))
                .andExpect(jsonPath("$.messages[0].feedbackComment").value("Missing breakdown by dept"));
    }

    @Test
    void usersCannotSeeAppendToOrRateOtherUsersConversations() throws Exception {
        String financeToken = login("finance", "test-finance-password");
        String employeeToken = login("employee", "test-employee-password");
        String adminToken = login("admin", "test-admin-password");

        when(aiServiceClient.ask(anyString(), anyList(), anyString())).thenReturn(
                new AskResult("Confidential Q4 forecast.", List.of(new SourceItem("q4.pdf", "page 1"))));

        MvcResult result = mockMvc.perform(post("/ask")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + financeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\": \"Show Q4 forecast\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        long financeConvId = json.get("conversationId").asLong();
        long financeMsgId = json.get("messageId").asLong();

        for (String otherToken : List.of(employeeToken, adminToken)) {
            mockMvc.perform(get("/conversations")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));

            mockMvc.perform(get("/conversations/" + financeConvId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/ask")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"question\": \"Follow up?\", \"conversationId\": " + financeConvId + "}"))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/messages/" + financeMsgId + "/feedback")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"rating\": \"DOWN\", \"comment\": \"snooping\"}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void feedbackRequiresRatingAndAuthentication() throws Exception {
        String employeeToken = login("employee", "test-employee-password");

        mockMvc.perform(get("/conversations"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/messages/1/feedback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\": \"UP\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/messages/1/feedback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\": \"no rating\"}"))
                .andExpect(status().isBadRequest());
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

package com.sourcelock.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sourcelock.backend.client.AiServiceClient;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiServiceClientTest {

    @Test
    void askSendsSharedSecretAndGroupsToFastApi() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiServiceClient client = new AiServiceClient(builder, "http://ai-service.test", "super-secret");

        server.expect(requestTo("http://ai-service.test/ask"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(AiServiceClient.INTERNAL_SECRET_HEADER, "super-secret"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.question").value("budget?"))
                .andExpect(jsonPath("$.groups[0]").value("employee"))
                .andRespond(withSuccess(
                        """
                        {"answer":"No access","sources":[]}
                        """,
                        MediaType.APPLICATION_JSON));

        var result = client.ask("budget?", List.of("employee"));
        assertThat(result.answer()).isEqualTo("No access");
        assertThat(result.sources()).isEmpty();
        server.verify();
    }

    @Test
    void ingestSendsSharedSecretBase64ContentAndGroupsToFastApi() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiServiceClient client = new AiServiceClient(builder, "http://ai-service.test", "super-secret");

        byte[] contentBytes = "finance report".getBytes(StandardCharsets.UTF_8);
        String expectedBase64 = Base64.getEncoder().encodeToString(contentBytes);

        server.expect(requestTo("http://ai-service.test/ingest"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(AiServiceClient.INTERNAL_SECRET_HEADER, "super-secret"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.filename").value("report.txt"))
                .andExpect(jsonPath("$.content_base64").value(expectedBase64))
                .andExpect(jsonPath("$.groups[0]").value("finance"))
                .andRespond(withSuccess(
                        """
                        {"document":"report.txt","chunks_stored":1,"groups":["finance"]}
                        """,
                        MediaType.APPLICATION_JSON));

        var result = client.ingest("report.txt", contentBytes, List.of("finance"));
        assertThat(result.document()).isEqualTo("report.txt");
        assertThat(result.chunks_stored()).isEqualTo(1);
        assertThat(result.groups()).containsExactly("finance");
        server.verify();
    }
}

package com.sourcelock.backend.client;

import java.util.Base64;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class AiServiceClient {

    public static final String INTERNAL_SECRET_HEADER = "X-Internal-Secret";

    private final RestClient restClient;
    private final String internalSecret;

    public AiServiceClient(
            RestClient.Builder restClientBuilder,
            @Value("${app.ai-service.url}") String baseUrl,
            @Value("${app.ai-service.secret}") String internalSecret) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
        this.internalSecret = internalSecret;
    }

    public AskResult ask(String question, List<String> groups) {
        return ask(question, groups, "hybrid");
    }

    public AskResult ask(String question, List<String> groups, String mode) {
        return restClient.post()
                .uri("/ask")
                .header(INTERNAL_SECRET_HEADER, internalSecret)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AskPayload(question, groups, mode))
                .retrieve()
                .body(AskResult.class);
    }

    public IngestResult ingest(String filename, byte[] fileBytes, List<String> groups) {
        String encoded = Base64.getEncoder().encodeToString(fileBytes);
        return restClient.post()
                .uri("/ingest")
                .header(INTERNAL_SECRET_HEADER, internalSecret)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new IngestPayload(filename, encoded, groups))
                .retrieve()
                .body(IngestResult.class);
    }

    public record AskPayload(String question, List<String> groups, String mode) {
    }

    public record IngestPayload(String filename, String content_base64, List<String> groups) {
    }

    public record SourceItem(String document, String location) {
    }

    public record AskResult(String answer, List<SourceItem> sources) {
    }

    public record IngestResult(String document, int chunks_stored, List<String> groups) {
    }
}

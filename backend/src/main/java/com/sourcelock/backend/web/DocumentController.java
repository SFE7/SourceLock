package com.sourcelock.backend.web;

import com.sourcelock.backend.client.AiServiceClient;
import com.sourcelock.backend.client.AiServiceClient.IngestResult;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/documents")
public class DocumentController {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "docx", "txt");

    private final AiServiceClient aiServiceClient;

    public DocumentController(AiServiceClient aiServiceClient) {
        this.aiServiceClient = aiServiceClient;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public IngestResult upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam("groups") List<String> groups) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File must not be empty");
        }

        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filename is required");
        }
        String safeName = Path.of(originalName).getFileName().toString();
        int dotIndex = safeName.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == safeName.length() - 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF, DOCX and TXT files are allowed");
        }
        String ext = safeName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF, DOCX and TXT files are allowed");
        }

        List<String> normalizedGroups = groups.stream()
                .filter(g -> g != null && !g.isBlank())
                .map(g -> g.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        if (normalizedGroups.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one allowed group is required");
        }

        return aiServiceClient.ingest(safeName, file.getBytes(), normalizedGroups);
    }
}

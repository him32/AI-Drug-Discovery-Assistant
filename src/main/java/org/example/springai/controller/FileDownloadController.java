package org.example.springai.controller;

import org.example.springai.component.SessionStore;
import org.example.springai.services.DownloadService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/files")
public class FileDownloadController {

    private final SessionStore sessionStore;
    private final DownloadService downloadService;

    public FileDownloadController(SessionStore sessionStore, DownloadService downloadService) {
        this.sessionStore = sessionStore;
        this.downloadService = downloadService;
    }

    @GetMapping("/download")
    public ResponseEntity<FileSystemResource> downloadFile(
            @RequestParam String sessionId,
            @RequestParam String type) {

        Map<String, Object> session = sessionStore.getSession(sessionId);
        // Determine which path to get based on the 'type' param
        String key = type.equalsIgnoreCase("receptor") ? "receptorPath" : "ligandPath";
        String filePath = (String) session.get(key);

        if (filePath == null) {
            return ResponseEntity.notFound().build();
        }

        return downloadService.downloadFile(filePath);
    }
}

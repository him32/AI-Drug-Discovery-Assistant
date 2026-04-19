package org.example.springai.services;

import org.springframework.core.io.FileSystemResource;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.nio.file.Path;

@Service
public class DownloadService {

    public ResponseEntity<FileSystemResource> downloadFile(String filePath){
        try {
            FileSystemResource resource=new FileSystemResource(filePath);
            HttpHeaders headers=new HttpHeaders();
            headers.add(HttpHeaders.CONTENT_DISPOSITION,"attachment;filename= "+resource.getFilename());
            return ResponseEntity.status(HttpStatus.OK)
                    .headers(headers)
                    .contentLength(resource.contentLength())
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(resource);

        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }
}

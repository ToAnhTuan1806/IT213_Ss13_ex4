package com.example.ex4.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO chứa tham số đầu vào cho tool archiveOldLogsTool.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArchiveRequest {
    private String logDirectoryPath;
    private String archiveZipName;
}

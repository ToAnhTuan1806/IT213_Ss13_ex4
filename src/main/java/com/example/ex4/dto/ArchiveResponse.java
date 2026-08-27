package com.example.ex4.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO chứa kết quả trả về từ tool archiveOldLogsTool.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArchiveResponse {
    private String archiveFilePath;
    private int filesArchivedCount;
    private long freedSpaceBytes;
    private String status;
    private String message;
}

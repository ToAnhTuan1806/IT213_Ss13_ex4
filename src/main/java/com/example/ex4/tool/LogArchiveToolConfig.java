package com.example.ex4.tool;

import com.example.ex4.dto.ArchiveRequest;
import com.example.ex4.dto.ArchiveResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Cấu hình Custom Tool archiveOldLogsTool:
 * Nén các file .log trong thư mục chỉ định thành 1 file .zip lưu tại C:/data/logistics/archives/
 * và xóa file log gốc để giải phóng dung lượng ổ đĩa.
 */
@Configuration
public class LogArchiveToolConfig {

    private static final Logger log = LoggerFactory.getLogger(LogArchiveToolConfig.class);
    private static final String ARCHIVE_DESTINATION_DIR = "C:/data/logistics/archives";

    @Bean(name = "archiveOldLogsTool")
    public Function<ArchiveRequest, ArchiveResponse> archiveOldLogsTool() {
        return request -> {
            log.info("--> [archiveOldLogsTool] Nhận yêu cầu nén log: logDir={}, archiveZipName={}",
                    request.getLogDirectoryPath(), request.getArchiveZipName());

            if (request.getLogDirectoryPath() == null || request.getLogDirectoryPath().isBlank()) {
                log.error("[archiveOldLogsTool] Lỗi: logDirectoryPath không được để trống!");
                return ArchiveResponse.builder()
                        .status("FAILED")
                        .message("logDirectoryPath không được để trống!")
                        .build();
            }

            if (request.getArchiveZipName() == null || request.getArchiveZipName().isBlank()) {
                log.error("[archiveOldLogsTool] Lỗi: archiveZipName không được để trống!");
                return ArchiveResponse.builder()
                        .status("FAILED")
                        .message("archiveZipName không được để trống!")
                        .build();
            }

            Path sourceDirPath = Paths.get(request.getLogDirectoryPath()).normalize();

            if (!Files.exists(sourceDirPath)) {
                log.error("[archiveOldLogsTool] Lỗi: Thư mục nguồn không tồn tại: {}", sourceDirPath.toAbsolutePath());
                return ArchiveResponse.builder()
                        .status("FAILED")
                        .message("Thư mục nguồn không tồn tại: " + sourceDirPath.toAbsolutePath())
                        .build();
            }

            if (!Files.isDirectory(sourceDirPath)) {
                log.error("[archiveOldLogsTool] Lỗi: Đường dẫn nguồn không phải là thư mục: {}", sourceDirPath.toAbsolutePath());
                return ArchiveResponse.builder()
                        .status("FAILED")
                        .message("Đường dẫn nguồn không phải là thư mục hợp lệ: " + sourceDirPath.toAbsolutePath())
                        .build();
            }

            String zipFileName = request.getArchiveZipName().trim();
            if (!zipFileName.toLowerCase().endsWith(".zip")) {
                zipFileName += ".zip";
            }

            Path archiveDirPath = Paths.get(ARCHIVE_DESTINATION_DIR);
            Path targetZipPath = archiveDirPath.resolve(zipFileName);

            try {
                if (!Files.exists(archiveDirPath)) {
                    Files.createDirectories(archiveDirPath);
                    log.info("[archiveOldLogsTool] Đã tạo thư mục lưu trữ đích: {}", archiveDirPath.toAbsolutePath());
                }

                List<Path> logFiles;
                try (Stream<Path> stream = Files.list(sourceDirPath)) {
                    logFiles = stream
                            .filter(Files::isRegularFile)
                            .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".log"))
                            .collect(Collectors.toList());
                }

                if (logFiles.isEmpty()) {
                    log.warn("[archiveOldLogsTool] Không tìm thấy file .log nào trong thư mục: {}", sourceDirPath.toAbsolutePath());
                    return ArchiveResponse.builder()
                            .archiveFilePath(targetZipPath.toAbsolutePath().toString())
                            .filesArchivedCount(0)
                            .freedSpaceBytes(0L)
                            .status("NO_LOGS_FOUND")
                            .message("Không tìm thấy file .log nào trong thư mục để nén: " + sourceDirPath.toAbsolutePath())
                            .build();
                }

                log.info("[archiveOldLogsTool] Đã tìm thấy {} file .log. Bắt đầu nén vào: {}",
                        logFiles.size(), targetZipPath.toAbsolutePath());

                long totalFreedBytes = 0;

                try (FileOutputStream fos = new FileOutputStream(targetZipPath.toFile());
                     BufferedOutputStream bos = new BufferedOutputStream(fos);
                     ZipOutputStream zos = new ZipOutputStream(bos)) {

                    byte[] buffer = new byte[8192];
                    for (Path logFile : logFiles) {
                        File file = logFile.toFile();
                        long fileSize = file.length();
                        totalFreedBytes += fileSize;

                        ZipEntry zipEntry = new ZipEntry(file.getName());
                        zos.putNextEntry(zipEntry);

                        try (FileInputStream fis = new FileInputStream(file)) {
                            int bytesRead;
                            while ((bytesRead = fis.read(buffer)) != -1) {
                                zos.write(buffer, 0, bytesRead);
                            }
                        }
                        zos.closeEntry();
                        log.info("[archiveOldLogsTool] Đã thêm file vào zip: {} ({} bytes)", file.getName(), fileSize);
                    }
                    zos.finish();
                }

                int deletedCount = 0;
                for (Path logFile : logFiles) {
                    try {
                        Files.delete(logFile);
                        deletedCount++;
                        log.info("[archiveOldLogsTool] Đã xóa file log gốc sau khi nén: {}", logFile.toAbsolutePath());
                    } catch (IOException e) {
                        log.warn("[archiveOldLogsTool] Không thể xóa file log gốc: {} - Lỗi: {}",
                                logFile.toAbsolutePath(), e.getMessage());
                    }
                }

                log.info("[archiveOldLogsTool] Hoàn thành nén: {} files, giải phóng {} bytes. File lưu tại: {}",
                        deletedCount, totalFreedBytes, targetZipPath.toAbsolutePath());

                return ArchiveResponse.builder()
                        .archiveFilePath(targetZipPath.toAbsolutePath().toString())
                        .filesArchivedCount(deletedCount)
                        .freedSpaceBytes(totalFreedBytes)
                        .status("SUCCESS")
                        .message(String.format("Nén thành công %d file log, giải phóng %,d bytes. File lưu tại: %s",
                                deletedCount, totalFreedBytes, targetZipPath.toAbsolutePath()))
                        .build();

            } catch (IOException e) {
                log.error("[archiveOldLogsTool] Lỗi IO trong quá trình nén hoặc xóa file: {}", e.getMessage(), e);
                return ArchiveResponse.builder()
                        .archiveFilePath(targetZipPath.toAbsolutePath().toString())
                        .status("FAILED")
                        .message("Lỗi I/O: " + e.getMessage())
                        .build();
            } catch (Exception e) {
                log.error("[archiveOldLogsTool] Lỗi ngoại lệ: {}", e.getMessage(), e);
                return ArchiveResponse.builder()
                        .status("FAILED")
                        .message("Lỗi không xác định: " + e.getMessage())
                        .build();
            }
        };
    }
}

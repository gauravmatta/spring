package com.springimplant.dtos;

import java.time.Instant;

public record StoredFileInfo(String filename, FileType type, long size, Instant uploadedAt) {
}

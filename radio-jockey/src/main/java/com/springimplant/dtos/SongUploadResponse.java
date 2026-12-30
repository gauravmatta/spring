package com.springimplant.dtos;

public record SongUploadResponse(
        String originalFilename,
        String storedFilename,
        long size,
        String contentType) {
}

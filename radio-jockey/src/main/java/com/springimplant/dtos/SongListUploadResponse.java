package com.springimplant.dtos;

import java.util.List;

public record SongListUploadResponse(
        String originalFilename,
        String storedFilename,
        List<SongEntry> songs,
        List<String> invalidEntries) {
}

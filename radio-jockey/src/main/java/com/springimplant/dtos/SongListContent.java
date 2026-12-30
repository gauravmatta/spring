package com.springimplant.dtos;

import java.util.List;

public record SongListContent(String filename, List<SongEntry> songs, List<String> invalidEntries) {
}

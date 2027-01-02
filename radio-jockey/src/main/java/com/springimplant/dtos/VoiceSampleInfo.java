package com.springimplant.dtos;

import java.time.Instant;

public record VoiceSampleInfo(String filename, long size, Instant uploadedAt) {
}
